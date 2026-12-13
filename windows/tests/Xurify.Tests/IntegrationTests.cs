using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;
using NAudio.Wave;
using Xurify.Core;
using Xunit;
namespace Xurify.Tests;
public sealed class IntegrationTests:IDisposable
{
    readonly string dir=Path.Combine(Path.GetTempPath(),"Xurify-integration-"+Guid.NewGuid().ToString("N"));
    public IntegrationTests()=>Directory.CreateDirectory(dir);
    sealed class Handler(Func<HttpRequestMessage,CancellationToken,Task<HttpResponseMessage>> respond):HttpMessageHandler
    {protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken cancellationToken)=>respond(request,cancellationToken);}
    sealed class Tokens:IDriveAuthorization
    {
        public int Refreshes; public Task<string> TokenAsync(string account,CancellationToken ct,bool refresh=false){Assert.Equal("account",account);ct.ThrowIfCancellationRequested();if(refresh)Refreshes++;return Task.FromResult(Refreshes==0?"initial":"refreshed");}
    }
    static HttpResponseMessage Json(string value)=>new(HttpStatusCode.OK){Content=new StringContent(value,System.Text.Encoding.UTF8,"application/json")};
    [Fact] public async Task FolderRecursionPaginationUnicodeAndDuplicateIds(){
        var tokens=new Tokens();var visited=new List<string>();
        using var drive=new Drive(tokens,new Handler((req,ct)=>{
            Assert.Equal("www.googleapis.com",req.RequestUri!.Host);Assert.Equal("Bearer",req.Headers.Authorization!.Scheme);var query=Uri.UnescapeDataString(req.RequestUri.Query);visited.Add(query);
            string track(string id,string name)=>JsonSerializer.Serialize(new{id,name,mimeType="audio/mpeg",size="100",version="1",capabilities=new{canDownload=true}});
            string folder(string id)=>JsonSerializer.Serialize(new{id,name="একেই",mimeType="application/vnd.google-apps.folder"});
            if(query.Contains("'root'")&&query.Contains("pageToken=p2"))return Task.FromResult(Json("{\"files\":["+folder("b")+","+track("same","দ্বিতীয়.mp3")+"]}"));
            if(query.Contains("'root'"))return Task.FromResult(Json("{\"nextPageToken\":\"p2\",\"files\":["+folder("a")+","+track("same","মূল.mp3")+"]}"));
            if(query.Contains("'a'"))return Task.FromResult(Json("{\"files\":["+track("childA","অসমীয়া.mp3")+"]}"));
            if(query.Contains("'b'"))return Task.FromResult(Json("{\"files\":["+track("childB","हिन्दी.mp3")+"]}"));
            throw new InvalidOperationException();
        }));
        var tracks=await drive.Scan("account",new("root","মূল"),default);Assert.Equal(3,tracks.Count);Assert.Equal(4,visited.Count);Assert.Equal(2,tracks.Count(t=>t.Album=="একেই"));Assert.Equal(2,tracks.Where(t=>t.Album=="একেই").Select(t=>t.FolderId).Distinct().Count());Assert.Contains(tracks,t=>t.Id=="same"&&t.Album=="মূল");
    }
    [Fact] public async Task AuthenticatedRange401RefreshAndRevisionChange(){
        var tokens=new Tokens();bool changed=false;int reads=0;
        var track=new Track("file","tone.wav","folder","Music","1",100,"audio/wav");
        using var drive=new Drive(tokens,new Handler((req,ct)=>{
            if(req.RequestUri!.Query.Contains("fields="))return Task.FromResult(Json(changed?"{\"version\":\"2\",\"size\":\"100\",\"trashed\":false}":"{\"version\":\"1\",\"size\":\"100\",\"trashed\":false}"));
            Assert.Equal("alt=media",req.RequestUri.Query.TrimStart('?'));reads++;
            if(reads==1){Assert.Equal("initial",req.Headers.Authorization!.Parameter);return Task.FromResult(new HttpResponseMessage(HttpStatusCode.Unauthorized));}
            Assert.Equal("refreshed",req.Headers.Authorization!.Parameter);var range=Assert.Single(req.Headers.Range!.Ranges);
            var response=new HttpResponseMessage(HttpStatusCode.PartialContent){Content=new ByteArrayContent(Enumerable.Range((int)range.From!.Value,(int)(range.To!.Value-range.From.Value+1)).Select(x=>(byte)x).ToArray())};
            response.Content.Headers.ContentRange=new ContentRangeHeaderValue(range.From.Value,range.To.Value,100);return Task.FromResult(response);
        }));
        Assert.Equal(new byte[]{20,21,22},await drive.VerifiedRange("account",track,20,3,default));Assert.Equal(1,tokens.Refreshes);changed=true;
        await Assert.ThrowsAsync<IOException>(()=>drive.VerifiedRange("account",track,23,3,default));
    }
    [Theory]
    [InlineData(true,false)]
    [InlineData(false,false)]
    [InlineData(true,true)]
    public async Task LoopbackAuthorizationPageMatchesCommittedGrant(bool validState,bool tokenFailure){
        using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(20));
        using var browser=new HttpClient(new HttpClientHandler{UseProxy=false,AllowAutoRedirect=false});
        Task<HttpResponseMessage>? callback=null;string? challenge=null;int exchanges=0;
        string grantPath=Path.Combine(dir,"grant.dpapi");
        var old=new SavedGrant("old-fixture-refresh",new Account(Identity.Hash("old-permission"),"old@example.invalid"));
        File.WriteAllBytes(grantPath,ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(old),null,DataProtectionScope.CurrentUser));
        var original=File.ReadAllBytes(grantPath);
        using var auth=new OAuth(new("loopback-fixture","fixture-secret"),dir,new Handler(async (req,ct)=>{
            if(req.RequestUri!.Host=="oauth2.googleapis.com"){
                exchanges++;var form=await req.Content!.ReadAsStringAsync(ct);
                var pairs=form.Split('&').Select(x=>x.Split('=',2)).ToDictionary(x=>x[0],x=>Uri.UnescapeDataString(x[1]));
                Assert.Equal(challenge,Pkce.Challenge(pairs["code_verifier"]));Assert.Equal("fixture-code",pairs["code"]);
                if(tokenFailure)return new HttpResponseMessage(HttpStatusCode.BadRequest);
                return Json("{\"access_token\":\"new-fixture-access\",\"refresh_token\":\"new-fixture-refresh\",\"expires_in\":3600,\"scope\":\"https://www.googleapis.com/auth/drive.readonly\"}");
            }
            Assert.Equal("new-fixture-access",req.Headers.Authorization!.Parameter);
            Assert.Equal(original,File.ReadAllBytes(grantPath)); // not committed until identity succeeds
            return Json("{\"user\":{\"permissionId\":\"new-permission\",\"emailAddress\":\"new@example.invalid\"}}");
        }),url=>{
            var uri=new Uri(url);var query=uri.Query.TrimStart('?').Split('&').Select(x=>x.Split('=',2)).ToDictionary(x=>x[0],x=>Uri.UnescapeDataString(x[1]));
            Assert.Equal("S256",query["code_challenge_method"]);Assert.Equal(OAuth.Scope,query["scope"]);challenge=query["code_challenge"];
            callback=browser.GetAsync(query["redirect_uri"]+"?code=fixture-code&state="+Uri.EscapeDataString(validState?query["state"]:"wrong"),timeout.Token);
        });
        bool success=validState&&!tokenFailure;
        if(success){var account=await auth.ConnectAsync(timeout.Token);Assert.Equal(Identity.Hash("new-permission"),account.Key);}
        else await Assert.ThrowsAsync<InvalidOperationException>(()=>auth.ConnectAsync(timeout.Token));
        using var reply=await callback!;var html=await reply.Content.ReadAsStringAsync(timeout.Token);
        Assert.Equal(success?HttpStatusCode.OK:HttpStatusCode.BadRequest,reply.StatusCode);
        Assert.Contains(success?"You're connected.":"Connection not completed.",html);Assert.DoesNotContain("fixture-code",html);Assert.DoesNotContain("fixture-secret",html);Assert.DoesNotContain("new-fixture-access",html);Assert.DoesNotContain("new-fixture-refresh",html);
        Assert.Equal(validState?1:0,exchanges);
        if(success){var saved=JsonSerializer.Deserialize<SavedGrant>(ProtectedData.Unprotect(File.ReadAllBytes(grantPath),null,DataProtectionScope.CurrentUser))!;Assert.Equal(auth.Current,saved.Account);Assert.Equal("new-fixture-refresh",saved.RefreshToken);await Assert.ThrowsAsync<InvalidOperationException>(()=>auth.TokenAsync(old.Account.Key,timeout.Token));}
        else{Assert.Equal(old.Account,auth.Current);Assert.Equal(original,File.ReadAllBytes(grantPath));}
    }
    [Fact] public async Task DpapiRefreshBindsVerifiedAccount(){
        var grant=new SavedGrant("synthetic-refresh",new Account(Identity.Hash("permission"),"synthetic@example.invalid"));
        File.WriteAllBytes(Path.Combine(dir,"grant.dpapi"),ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(grant),null,DataProtectionScope.CurrentUser));int exchanges=0;
        using var auth=new OAuth(new("synthetic-test",""),dir,new Handler((req,ct)=>{
            if(req.RequestUri!.Host=="oauth2.googleapis.com"){exchanges++;return Task.FromResult(Json("{\"access_token\":\"synthetic-token\",\"expires_in\":3600,\"scope\":\"https://www.googleapis.com/auth/drive.readonly\"}"));}
            Assert.Equal("synthetic-token",req.Headers.Authorization!.Parameter);return Task.FromResult(Json("{\"user\":{\"permissionId\":\"permission\",\"emailAddress\":\"synthetic@example.invalid\"}}"));
        }));
        Assert.Equal("synthetic-token",await auth.TokenAsync(grant.Account.Key,default));Assert.Equal("synthetic-token",await auth.TokenAsync(grant.Account.Key,default));Assert.Equal(1,exchanges);await Assert.ThrowsAsync<InvalidOperationException>(()=>auth.TokenAsync("wrong",default));
        await auth.TokenAsync(grant.Account.Key,default,true);Assert.Equal(2,exchanges);await auth.DisconnectAsync(default);Assert.False(File.Exists(Path.Combine(dir,"grant.dpapi")));
    }
    [Fact] public async Task InterruptedOrCorruptInstallerNeverPublished(){
        var tag="windows-v1.0.0";var setup=ReleaseSecurity.Setup(tag);var bytes=new byte[]{1,2,3,4};var manifest=new ReleaseManifest(tag,"x64",setup,bytes.Length,Convert.ToHexString(SHA256.HashData(bytes)),2);var release=new WindowsRelease(tag,new Version(1,0,0),setup,bytes.Length,"");
        using var client=new ReleaseClient(new Handler((req,ct)=>Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK){Content=new ByteArrayContent([1,2,3])})));
        var path=Path.Combine(dir,setup);await Assert.ThrowsAsync<InvalidDataException>(()=>client.Download(release,manifest,path,new Progress<double>(),default));Assert.False(File.Exists(path));
        using var cancelled=new CancellationTokenSource();cancelled.Cancel();await Assert.ThrowsAnyAsync<OperationCanceledException>(()=>client.Download(release,manifest,path,new Progress<double>(),cancelled.Token));Assert.False(File.Exists(path));
    }
    [Fact] public void ReleaseFiltering(){
        object R(string tag,bool draft=false,bool pre=false,bool missing=false){var name=ReleaseSecurity.VersionOf(tag) is null?"invalid":ReleaseSecurity.Setup(tag);var assets=new[]{name,name+".sha256","Xurify-Windows-"+tag.Replace("windows-","")+"-manifest.json","Xurify-Windows-"+tag.Replace("windows-","")+"-manifest.sig"}.Take(missing?1:4).Select(x=>new{name=x,state="uploaded",size=123,browser_download_url=ReleaseSecurity.Repo+tag+"/"+x});return new{tag_name=tag,draft,prerelease=pre,assets};}
        using var doc=JsonDocument.Parse(JsonSerializer.Serialize(new[]{R("windows-v1.2.0"),R("windows-v1.10.0"),R("v1.0.1"),R("installer-v1.0.0"),R("windows-v2.0.0",draft:true),R("windows-v3.0.0",pre:true),R("windows-v4.0.0",missing:true)}));
        Assert.Equal(new[]{"windows-v1.10.0","windows-v1.2.0"},ReleaseSecurity.Parse(doc.RootElement).Select(x=>x.Tag));
    }
    record CodecResult(string Format,bool FileDecode,bool RangeDecode,string? FileError,string? RangeError,long RangeBytes);
    [Fact] public void SyntheticCodecCompatibility(){
        var fixtures=Environment.GetEnvironmentVariable("XURIFY_AUDIO_FIXTURES")??throw new InvalidOperationException("Run scripts/test-fixtures.ps1 before codec tests.");
        var report=Environment.GetEnvironmentVariable("XURIFY_CODEC_REPORT")??throw new InvalidOperationException("Missing report path.");
        var results=new List<CodecResult>();
        foreach(var format in new[]{"wav","mp3","m4a","aac","flac","ogg"}){
            string path=Path.Combine(fixtures,"tone."+format);var data=File.ReadAllBytes(path);bool local=false,remote=false;string? le=null,re=null;long bytes=0;
            void Decode(WaveStream decoder){using(decoder){Assert.True(decoder.TotalTime.TotalMilliseconds>1000);var buffer=new byte[4096];Assert.True(decoder.Read(buffer,0,buffer.Length)>0);decoder.CurrentTime=TimeSpan.FromSeconds(1);Assert.True(decoder.Read(buffer,0,buffer.Length)>0);}}
            try{Decode(format=="wav"?new WaveFileReader(path):new MediaFoundationReader(path));local=true;}catch(Exception e){le=e.GetType().Name+" / "+e.HResult.ToString("X8");}
            try{using var input=new RangeStream(data.Length,(offset,count,ct)=>{bytes+=count;return Task.FromResult(data.AsSpan((int)offset,count).ToArray());},default,65536);Decode(format=="wav"?new WaveFileReader(input):new StreamMediaFoundationReader(input));remote=true;}catch(Exception e){re=e.GetType().Name+" / "+e.HResult.ToString("X8");}
            results.Add(new(format,local,remote,le,re,bytes));
        }
        File.WriteAllText(report,JsonSerializer.Serialize(results,new JsonSerializerOptions{WriteIndented=true}));
        Assert.True(results.Single(x=>x.Format=="wav").FileDecode);Assert.True(results.Single(x=>x.Format=="wav").RangeDecode);
        Assert.True(results.Single(x=>x.Format=="mp3").FileDecode,"MP3 local decoder is a required baseline.");
    }
    [Fact] public void AuthenticodeFixture(){
        var signed=Environment.GetEnvironmentVariable("XURIFY_TEST_SIGNED")??throw new InvalidOperationException("Disposable Authenticode fixture missing.");
        using var cert=X509CertificateLoader.LoadCertificateFromFile(Environment.GetEnvironmentVariable("XURIFY_TEST_CERT")!);
        var diagnostic=new List<string>();Authenticode.VerifyFixture(signed,cert,message=>{diagnostic.Add(message);Console.WriteLine(message);});
        Assert.Contains(diagnostic,x=>x.StartsWith("WinVerifyTrust HRESULT=0x"));Assert.Contains(diagnostic,x=>x.StartsWith("RFC3161 SHA256 timestamp="));Assert.Contains(diagnostic,x=>x.StartsWith("Native publisher provider error="));
        var altered=Path.Combine(dir,"modified.exe");var bytes=File.ReadAllBytes(signed);
        int pe=BitConverter.ToInt32(bytes,0x3c);int optionalSize=BitConverter.ToUInt16(bytes,pe+20);int section=pe+24+optionalSize;int data=BitConverter.ToInt32(bytes,section+20);Assert.InRange(data,512,bytes.Length-512);bytes[data+16]^=1;File.WriteAllBytes(altered,bytes);
        Assert.ThrowsAny<CryptographicException>(()=>Authenticode.VerifyFixture(altered,cert));
        using var rsa=RSA.Create(2048);var request=new CertificateRequest("CN=Wrong",rsa,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);using var wrong=request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1),DateTimeOffset.UtcNow.AddDays(1));Assert.ThrowsAny<CryptographicException>(()=>Authenticode.VerifyFixture(signed,wrong));
    }
    [Fact] public void AuthenticodeFixtureRejectsUnsigned(){
        using var cert=X509CertificateLoader.LoadCertificateFromFile(Environment.GetEnvironmentVariable("XURIFY_TEST_CERT")!);
        var path=Environment.GetEnvironmentVariable("XURIFY_TEST_UNSIGNED")??throw new InvalidOperationException("Missing unsigned fixture.");
        Assert.ThrowsAny<CryptographicException>(()=>Authenticode.VerifyFixture(path,cert));
    }
    [Fact] public void AuthenticodeFixtureRejectsMissingTimestamp(){
        using var cert=X509CertificateLoader.LoadCertificateFromFile(Environment.GetEnvironmentVariable("XURIFY_TEST_CERT")!);
        var path=Environment.GetEnvironmentVariable("XURIFY_TEST_UNTIMESTAMPED")??throw new InvalidOperationException("Missing unsigned-timestamp fixture.");
        Assert.ThrowsAny<CryptographicException>(()=>Authenticode.VerifyFixture(path,cert));
    }
    [Fact] public void AuthenticodeFixtureRejectsModifiedTimestamp(){
        using var cert=X509CertificateLoader.LoadCertificateFromFile(Environment.GetEnvironmentVariable("XURIFY_TEST_CERT")!);
        var bytes=File.ReadAllBytes(Environment.GetEnvironmentVariable("XURIFY_TEST_SIGNED")!);
        // Microsoft RFC3161 attribute OID, in the unsigned PKCS#7 attributes (outside PE image digest).
        byte[] oid=[0x06,0x0a,0x2b,0x06,0x01,0x04,0x01,0x82,0x37,0x03,0x03,0x01];
        int offset=bytes.AsSpan().LastIndexOf(oid);Assert.True(offset>=0,"Timestamp attribute not found.");
        bytes[offset+oid.Length-1]=0x02;var path=Path.Combine(dir,"timestamp-removed.exe");File.WriteAllBytes(path,bytes);
        Assert.ThrowsAny<CryptographicException>(()=>Authenticode.VerifyFixture(path,cert));
    }
    public void Dispose(){Directory.Delete(dir,true);}
}
