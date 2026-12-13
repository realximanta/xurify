using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Net.Http.Headers;
namespace Xurify.Core;
public record OAuthConfig(string ClientId,string ClientSecret);
public record SavedGrant(string RefreshToken,Account Account);
public static class Pkce
{
    public static string Encode(byte[] bytes)=>Convert.ToBase64String(bytes).TrimEnd('=').Replace('+','-').Replace('/','_');
    public static string Random()=>Encode(RandomNumberGenerator.GetBytes(32));
    public static string Challenge(string verifier)=>Encode(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)));
    public static bool ValidState(string expected,string? actual)=>actual is not null && CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(expected),Encoding.UTF8.GetBytes(actual));
}
public interface IDriveAuthorization {Task<string> TokenAsync(string account,CancellationToken ct,bool refresh=false);}
public sealed class OAuth : IDisposable, IDriveAuthorization
{
    public const string Scope="https://www.googleapis.com/auth/drive.readonly";
    readonly OAuthConfig config; readonly string grantPath; readonly SemaphoreSlim gate=new(1,1);
    readonly HttpClient http;readonly Action<string> openBrowser;
    string? access; DateTimeOffset expiry; SavedGrant? grant;
    public Account? Current=>grant?.Account;
    public OAuth(OAuthConfig config,string data,HttpMessageHandler? handler=null,Action<string>? openBrowser=null)
    {
        this.config=config;this.openBrowser=openBrowser??(url=>{Process.Start(new ProcessStartInfo(url){UseShellExecute=true});});http=new HttpClient(handler??new HttpClientHandler{AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(40)}; grantPath=Path.Combine(data,"grant.dpapi"); Directory.CreateDirectory(data);
        if(File.Exists(grantPath)) try { grant=JsonSerializer.Deserialize<SavedGrant>(ProtectedData.Unprotect(File.ReadAllBytes(grantPath),null,DataProtectionScope.CurrentUser)); } catch(CryptographicException){} catch(JsonException){}
    }
    static string Query(IEnumerable<KeyValuePair<string,string>> pairs)=>string.Join("&",pairs.Select(x=>Uri.EscapeDataString(x.Key)+"="+Uri.EscapeDataString(x.Value)));
    public async Task<Account> ConnectAsync(CancellationToken ct)
    {
        if(string.IsNullOrWhiteSpace(config.ClientId)||config.ClientId.StartsWith("synthetic",StringComparison.Ordinal)) throw new InvalidOperationException("This build has no live OAuth configuration.");
        await gate.WaitAsync(ct);
        try {
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(ct); timeout.CancelAfter(TimeSpan.FromMinutes(3)); var token=timeout.Token;
            var verifier=Pkce.Random(); var state=Pkce.Random();
            using var listener=new TcpListener(IPAddress.Loopback,0); listener.Start();
            var redirect="http://127.0.0.1:"+((IPEndPoint)listener.LocalEndpoint).Port+"/callback";
            var url="https://accounts.google.com/o/oauth2/v2/auth?"+Query(new Dictionary<string,string>{
                ["client_id"]=config.ClientId,["redirect_uri"]=redirect,["response_type"]="code",["scope"]=Scope,["access_type"]="offline",["prompt"]="consent select_account",["state"]=state,["code_challenge"]=Pkce.Challenge(verifier),["code_challenge_method"]="S256"});
            openBrowser(url);
            using var connection=await listener.AcceptTcpClientAsync(token);
            using var stream=connection.GetStream();
            var bytes=new List<byte>(); byte[] one=new byte[1];
            while(bytes.Count<16384 && await stream.ReadAsync(one.AsMemory(),token)==1) {
                bytes.Add(one[0]); int n=bytes.Count; if(n>=4&&bytes[n-4]==13&&bytes[n-3]==10&&bytes[n-2]==13&&bytes[n-1]==10) break;
            }
            try {
            var request=Encoding.ASCII.GetString(bytes.ToArray()).Split("\r\n")[0].Split(' ');
            if(request.Length!=3||request[0]!="GET"||!request[1].StartsWith("/callback?",StringComparison.Ordinal)) throw new InvalidDataException("Invalid OAuth callback.");
            var values=new Dictionary<string,string>();
            foreach(var pair in request[1]["/callback?".Length..].Split('&')){
                var part=pair.Split('=',2); if(part.Length==2&&!values.TryAdd(Uri.UnescapeDataString(part[0]),Uri.UnescapeDataString(part[1]))) throw new InvalidDataException("Duplicate callback parameter.");
            }
            bool valid=Pkce.ValidState(state,values.GetValueOrDefault("state"))&&!values.ContainsKey("error")&&values.TryGetValue("code",out var code)&&!string.IsNullOrWhiteSpace(code);
                if(!valid)throw new InvalidOperationException("Authorization rejected.");
                var result=await Exchange(new(){["code"]=values["code"],["code_verifier"]=verifier,["redirect_uri"]=redirect,["grant_type"]="authorization_code"},token);
                var account=await Identify(result.Access,token);
                if(string.IsNullOrEmpty(result.Refresh))throw new InvalidOperationException("Google did not return an offline grant.");
                var next=new SavedGrant(result.Refresh,account);
                Save(next); grant=next; access=result.Access; expiry=DateTimeOffset.UtcNow.AddSeconds(result.Seconds-60);
                await Reply(stream,true);
                return account;
            }catch{await Reply(stream,false);throw;}
        } finally { gate.Release(); }
    }
    static async Task Reply(NetworkStream stream,bool success){
        // Fixed content only; no callback parameters, identity or credentials in the browser response.
        string title=success?"You're connected.":"Connection not completed.";
        string detail=success?"Your Google account has been verified and saved securely. Return to Xurify to choose your music folder.":"Authorization was cancelled or could not be completed. Return to Xurify and try again.";
        string bars=string.Concat(new[]{20,38,58,78,58,38,20}.Select(h=>$"<i style='height:{h}px'></i>"));
        string html=$"<!doctype html><html lang='en'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Xurify authorization</title><style>body{{margin:0;background:#080808;color:#f4f4f4;font:16px system-ui;display:grid;place-items:center;min-height:100vh}}main{{max-width:480px;padding:40px}}.mark{{display:flex;align-items:center;gap:6px;height:90px}}i{{width:7px;border-radius:4px;background:#a3e635}}h1{{font-size:38px}}p{{color:#bdbdbd;line-height:1.6}}small{{color:#a3e635;letter-spacing:3px}}</style><main><div class='mark'>{bars}</div><small>XURIFY / GOOGLE DRIVE</small><h1>{title}</h1><p>{detail}</p><p>You may close this tab.</p></main></html>";
        using var deadline=new CancellationTokenSource(TimeSpan.FromSeconds(3));
        try{await stream.WriteAsync(Encoding.UTF8.GetBytes("HTTP/1.1 "+(success?"200 OK":"400 Bad Request")+"\\r\\nContent-Type: text/html; charset=utf-8\\r\\nCache-Control: no-store\\r\\nReferrer-Policy: no-referrer\\r\\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\\r\\nConnection: close\\r\\nContent-Length: "+Encoding.UTF8.GetByteCount(html)+"\\r\\n\\r\\n"+html),deadline.Token);}catch(IOException){}catch(OperationCanceledException){}
    }
    void Save(SavedGrant value)
    {
        var temp=grantPath+".new"; try { File.WriteAllBytes(temp,ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(value),null,DataProtectionScope.CurrentUser)); File.Move(temp,grantPath,true); } finally { File.Delete(temp); }
    }
    async Task<(string Access,string? Refresh,int Seconds)> Exchange(Dictionary<string,string> body,CancellationToken ct)
    {
        body["client_id"]=config.ClientId; body["client_secret"]=config.ClientSecret;
        using var response=await http.PostAsync("https://oauth2.googleapis.com/token",new FormUrlEncodedContent(body),ct);
        if(!response.IsSuccessStatusCode)throw new InvalidOperationException("Google authorization unavailable; reconnect if necessary.");
        using var json=JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(ct));
        var x=json.RootElement;
        if(x.TryGetProperty("scope",out var scope)&&!scope.GetString()!.Split(' ').Contains(Scope))throw new InvalidOperationException("Read-only Drive permission missing.");
        return (x.GetProperty("access_token").GetString()!,x.TryGetProperty("refresh_token",out var refresh)?refresh.GetString():null,x.GetProperty("expires_in").GetInt32());
    }
    async Task<Account> Identify(string token,CancellationToken ct)
    {
        using var req=new HttpRequestMessage(HttpMethod.Get,"https://www.googleapis.com/drive/v3/about?fields=user(permissionId,emailAddress)");
        req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",token);
        using var response=await http.SendAsync(req,ct); if(!response.IsSuccessStatusCode)throw new InvalidOperationException("Cannot verify Google account.");
        using var doc=JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(ct));
        var user=doc.RootElement.GetProperty("user"); var id=user.GetProperty("permissionId").GetString(); var email=user.GetProperty("emailAddress").GetString();
        if(string.IsNullOrWhiteSpace(id)||string.IsNullOrWhiteSpace(email))throw new InvalidOperationException("Missing account identity.");
        return new Account(Identity.Hash(id),email);
    }
    public async Task<string> TokenAsync(string account,CancellationToken ct,bool refresh=false)
    {
        await gate.WaitAsync(ct);
        try {
            if(grant is null||grant.Account.Key!=account)throw new InvalidOperationException("Account is not active.");
            if(!refresh&&access is not null&&expiry>DateTimeOffset.UtcNow)return access;
            var result=await Exchange(new(){["refresh_token"]=grant.RefreshToken,["grant_type"]="refresh_token"},ct);
            if((await Identify(result.Access,ct)).Key!=account)throw new InvalidOperationException("Account identity changed.");
            if(result.Refresh is not null){var next=grant with{RefreshToken=result.Refresh};Save(next);grant=next;}
            access=result.Access;expiry=DateTimeOffset.UtcNow.AddSeconds(result.Seconds-60);return access;
        } finally {gate.Release();}
    }
    public async Task DisconnectAsync(CancellationToken ct){await gate.WaitAsync(ct);try{File.Delete(grantPath);grant=null;access=null;}finally{gate.Release();}}
    public void Dispose(){http.Dispose();gate.Dispose();}
}
