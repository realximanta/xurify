using System.Net;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;
using System.Text.RegularExpressions;
namespace Xurify.Core;
public record WindowsRelease(string Tag,Version Version,string Setup,long Size,string Notes);
public record ReleaseManifest(string Tag,string Architecture,string FileName,long Size,string Sha256,int DatabaseSchema);
public static class ReleaseSecurity
{
    public const string PublisherThumbprint="EEE168C725A3FA6901B51B4BE4F14280679781CE";
    public const string PublisherSha256="3EE94D642181419EADFAE0D97B0E7CDC4BE6678541E81211EE221280B10814C3";
    public static void ValidatePublisher(X509Certificate2 cert, DateTimeOffset now){
        if(cert.HasPrivateKey||!cert.Thumbprint.Equals(PublisherThumbprint,StringComparison.OrdinalIgnoreCase)||
           !Convert.ToHexString(SHA256.HashData(cert.RawData)).Equals(PublisherSha256,StringComparison.Ordinal)||
           cert.Subject!="CN=Xurify"||cert.Issuer!=cert.Subject||now.UtcDateTime<cert.NotBefore.ToUniversalTime()||now.UtcDateTime>cert.NotAfter.ToUniversalTime())
            throw new CryptographicException("Publisher certificate identity or validity mismatch.");
        using var rsa=cert.GetRSAPublicKey();
        if(rsa is null||rsa.KeySize<3072||!cert.Extensions.OfType<X509EnhancedKeyUsageExtension>().Any(x=>x.EnhancedKeyUsages.Cast<Oid>().Any(o=>o.Value=="1.3.6.1.5.5.7.3.3"))||
           !cert.Extensions.OfType<X509KeyUsageExtension>().Any(x=>x.KeyUsages.HasFlag(X509KeyUsageFlags.DigitalSignature)))
            throw new CryptographicException("Invalid publisher key or usage.");
    }
    public const string Repo="https://github.com/realximanta/xurify/releases/download/";
    public static Version? VersionOf(string tag){
        var m=Regex.Match(tag,@"\Awindows-v(0|[1-9][0-9]{0,7})\.(0|[1-9][0-9]{0,7})\.(0|[1-9][0-9]{0,7})\z");
        return m.Success&&Version.TryParse(tag["windows-v".Length..],out var v)?v:null;
    }
    public static string Setup(string tag)=>"Xurify-Windows-"+tag["windows-".Length..]+"-x64-Setup.exe";
    public static string Manifest(string tag)=>"Xurify-Windows-"+tag["windows-".Length..]+"-manifest.json";
    public static string Signature(string tag)=>"Xurify-Windows-"+tag["windows-".Length..]+"-manifest.sig";
    public static IReadOnlyList<WindowsRelease> Parse(JsonElement data){
        var releases=new List<WindowsRelease>();foreach(var r in data.EnumerateArray()){
            if(r.GetProperty("draft").GetBoolean()||r.GetProperty("prerelease").GetBoolean())continue;
            var tag=r.GetProperty("tag_name").GetString()!;if(VersionOf(tag) is not Version version)continue;
            var setup=Setup(tag);var assets=r.GetProperty("assets").EnumerateArray().ToArray();
            JsonElement[] Find(string name)=>assets.Where(a=>a.GetProperty("name").GetString()==name&&a.GetProperty("state").GetString()=="uploaded"&&a.GetProperty("size").GetInt64()>0&&a.GetProperty("browser_download_url").GetString()==Repo+tag+"/"+name).ToArray();
            var found=Find(setup);if(found.Length!=1||Find(setup+".sha256").Length!=1||Find(Manifest(tag)).Length!=1||Find(Signature(tag)).Length!=1)continue;
            var size=found[0].GetProperty("size").GetInt64();if(size>1024L*1024*1024)continue;
            releases.Add(new(tag,version,setup,size,r.TryGetProperty("body",out var b)?b.GetString()??"":""));
        }return releases.OrderByDescending(x=>x.Version).ToList();
    }
    public static ReleaseManifest VerifyManifest(byte[] bytes,byte[] signature,X509Certificate2 publisher,string tag){
        ValidatePublisher(publisher,DateTimeOffset.UtcNow);
        return VerifyWithPinnedKey(bytes,signature,publisher,tag);
    }
    public static ReleaseManifest VerifyWithPinnedKey(byte[] bytes,byte[] signature,X509Certificate2 publisher,string tag){
        using var rsa=publisher.GetRSAPublicKey()??throw new CryptographicException("RSA publisher required.");
        if(bytes.Length>65536||signature.Length>8192||!rsa.VerifyData(bytes,signature,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1))throw new CryptographicException("Invalid release manifest signature.");
        var m=JsonSerializer.Deserialize<ReleaseManifest>(bytes)??throw new InvalidDataException("Missing manifest.");
        if(VersionOf(tag) is null||m.Tag!=tag||m.Architecture!="x64"||m.FileName!=Setup(tag)||m.Size is <=0 or >1073741824||m.Sha256 is null||!Regex.IsMatch(m.Sha256,@"\A[0-9A-Fa-f]{64}\z")||m.DatabaseSchema<1)throw new InvalidDataException("Invalid package manifest.");
        return m;
    }
    public static async Task VerifyPackage(string path,ReleaseManifest m,CancellationToken ct){
        using var f=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);
        if(f.Length!=m.Size)throw new InvalidDataException("Installer size mismatch.");
        var actual=Convert.ToHexString(await SHA256.HashDataAsync(f,ct));if(!actual.Equals(m.Sha256,StringComparison.OrdinalIgnoreCase))throw new CryptographicException("Installer checksum mismatch.");
    }
    public static bool CanInstall(Version requested,Version? existing,int databaseSchema,int supportedSchema)=>databaseSchema<=supportedSchema&&(existing is null||requested>=existing);
    public static bool AllowedAsset(Uri uri)=>uri.Scheme=="https"&&uri.IsDefaultPort&&uri.UserInfo.Length==0&&uri.Host is "github.com" or "release-assets.githubusercontent.com" or "objects.githubusercontent.com" or "github-releases.githubusercontent.com";
}
public sealed class ReleaseClient:IDisposable
{
    readonly HttpClient http;
    public ReleaseClient(HttpMessageHandler? handler=null){http=new HttpClient(handler??new HttpClientHandler{AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(45)};http.DefaultRequestHeaders.UserAgent.ParseAdd("Xurify-Windows-Installer/1.0");}
    async Task<HttpResponseMessage> Open(Uri url,bool asset,CancellationToken ct){
        for(int i=0;i<6;i++){
            if(asset?!ReleaseSecurity.AllowedAsset(url):url.Scheme!="https"||url.Host!="api.github.com")throw new IOException("Untrusted download address.");
            var response=await http.GetAsync(url,HttpCompletionOption.ResponseHeadersRead,ct);
            if(asset&&(int)response.StatusCode is 301 or 302 or 303 or 307 or 308){var next=response.Headers.Location;response.Dispose();if(next is null)throw new IOException("Invalid redirect.");url=next.IsAbsoluteUri?next:new Uri(url,next);continue;}
            if(!response.IsSuccessStatusCode){response.Dispose();throw new IOException("GitHub request failed.");}return response;
        }throw new IOException("Too many asset redirects.");
    }
    async Task<byte[]> Bytes(Uri url,bool asset,int limit,CancellationToken ct){
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(ct);deadline.CancelAfter(TimeSpan.FromSeconds(60));ct=deadline.Token;
        using var r=await Open(url,asset,ct);using var s=await r.Content.ReadAsStreamAsync(ct);using var m=new MemoryStream();byte[] buf=new byte[8192];int n;while((n=await s.ReadAsync(buf,ct))>0){if(m.Length+n>limit)throw new IOException("Response limit exceeded.");m.Write(buf,0,n);}return m.ToArray();
    }
    public async Task<IReadOnlyList<WindowsRelease>> List(CancellationToken ct){
        var list=new List<WindowsRelease>();for(int page=1;page<=20;page++){
            using var d=JsonDocument.Parse(await Bytes(new Uri("https://api.github.com/repos/realximanta/xurify/releases?per_page=100&page="+page),false,8*1024*1024,ct));
            list.AddRange(ReleaseSecurity.Parse(d.RootElement));if(d.RootElement.GetArrayLength()<100)return list.DistinctBy(x=>x.Tag).OrderByDescending(x=>x.Version).ToList();
        }throw new IOException("Release pagination limit exceeded.");
    }
    static Uri Asset(string tag,string name)=>new(ReleaseSecurity.Repo+tag+"/"+name);
    public async Task<ReleaseManifest> Manifest(WindowsRelease r,X509Certificate2 publisher,CancellationToken ct){
        var bytes=await Bytes(Asset(r.Tag,ReleaseSecurity.Manifest(r.Tag)),true,65536,ct);
        var sig=await Bytes(Asset(r.Tag,ReleaseSecurity.Signature(r.Tag)),true,8192,ct);
        var m=ReleaseSecurity.VerifyManifest(bytes,sig,publisher,r.Tag);if(m.Size!=r.Size)throw new IOException("Release asset size mismatch.");return m;
    }
    public async Task Download(WindowsRelease r,ReleaseManifest m,string path,IProgress<double> progress,CancellationToken ct){
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(ct);deadline.CancelAfter(TimeSpan.FromMinutes(20));ct=deadline.Token;
        bool created=false;try{
        using var response=await Open(Asset(r.Tag,r.Setup),true,ct);using var source=await response.Content.ReadAsStreamAsync(ct);
        using(var file=new FileStream(path,FileMode.CreateNew,FileAccess.Write,FileShare.None,65536,true)){
            created=true;byte[] bytes=new byte[65536];long total=0;int n;while((n=await source.ReadAsync(bytes,ct))>0){total+=n;if(total>m.Size)throw new IOException("Installer exceeds signed size.");await file.WriteAsync(bytes.AsMemory(0,n),ct);progress.Report((double)total/m.Size);}await file.FlushAsync(ct);
        }await ReleaseSecurity.VerifyPackage(path,m,ct);
        }catch{if(created)File.Delete(path);throw;}
    }
    public void Dispose()=>http.Dispose();
}
