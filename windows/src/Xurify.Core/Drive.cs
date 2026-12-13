using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
namespace Xurify.Core;
public sealed class Drive : IDisposable
{
    readonly IDriveAuthorization oauth;
    readonly HttpClient http;
    const string Base="https://www.googleapis.com/drive/v3/";
    public Drive(IDriveAuthorization oauth,HttpMessageHandler? handler=null){this.oauth=oauth;http=new HttpClient(handler??new HttpClientHandler{AllowAutoRedirect=false}){Timeout=TimeSpan.FromSeconds(45)};}
    async Task<HttpResponseMessage> Get(string account,string path,CancellationToken ct,long? start=null,long? end=null)
    {
        bool refreshed=false;
        for(int attempt=0;attempt<4;attempt++){
            using var req=new HttpRequestMessage(HttpMethod.Get,Base+path);
            req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",await oauth.TokenAsync(account,ct));
            if(start.HasValue)req.Headers.Range=new RangeHeaderValue(start,end);
            var response=await http.SendAsync(req,HttpCompletionOption.ResponseHeadersRead,ct);
            if(response.IsSuccessStatusCode)return response;
            var status=response.StatusCode;var retry=response.Headers.RetryAfter?.Delta;response.Dispose();
            if(status==HttpStatusCode.Unauthorized&&!refreshed){await oauth.TokenAsync(account,ct,true);refreshed=true;continue;}
            if((int)status==429||(int)status>=500){await Task.Delay(retry.HasValue?TimeSpan.FromSeconds(Math.Clamp(retry.Value.TotalSeconds,1,20)):TimeSpan.FromSeconds(1<<attempt),ct);continue;}
            throw new IOException("Drive request failed ("+(int)status+").");
        }
        throw new IOException("Drive retry limit reached.");
    }
    static string E(string s)=>Uri.EscapeDataString(s);
    async Task<JsonDocument> Json(string account,string path,CancellationToken ct)
    {
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(ct);deadline.CancelAfter(TimeSpan.FromSeconds(60));ct=deadline.Token;
        using var response=await Get(account,path,ct); using var stream=await response.Content.ReadAsStreamAsync(ct);using var output=new MemoryStream();
        var buffer=new byte[8192];int n;while((n=await stream.ReadAsync(buffer,ct))>0){if(output.Length+n>8*1024*1024)throw new IOException("Drive metadata response too large.");output.Write(buffer,0,n);}
        return JsonDocument.Parse(output.ToArray());
    }
    public Task<Folder> Root(string account,CancellationToken ct)=>FolderDetails(account,"root",ct);
    public async Task<Folder> FolderDetails(string account,string id,CancellationToken ct){using var d=await Json(account,"files/"+Identity.SafeId(id)+"?fields=id,name,mimeType,trashed",ct);var x=d.RootElement;if(x.GetProperty("mimeType").GetString()!=FolderMime||x.GetProperty("trashed").GetBoolean())throw new IOException("Folder is not available.");return new(Identity.SafeId(x.GetProperty("id").GetString()!),x.GetProperty("name").GetString()!);}
    async Task<List<JsonElement>> Children(string account,string folder,CancellationToken ct)
    {
        Identity.SafeId(folder);var list=new List<JsonElement>();var seen=new HashSet<string>();string? page=null;
        do{
            using var d=await Json(account,"files?q="+E("'"+folder+"' in parents and trashed = false")+"&pageSize=1000&fields="+E("nextPageToken,incompleteSearch,files(id,name,mimeType,size,version,md5Checksum,capabilities(canDownload))")+(page is null?"":"&pageToken="+E(page)),ct);
            var root=d.RootElement;if(root.TryGetProperty("incompleteSearch",out var incomplete)&&incomplete.GetBoolean())throw new IOException("Incomplete Drive listing.");
            list.AddRange(root.GetProperty("files").EnumerateArray().Select(x=>x.Clone()));if(list.Count>100000)throw new IOException("Folder limit exceeded.");
            page=root.TryGetProperty("nextPageToken",out var p)?p.GetString():null;if(page is not null&&!seen.Add(page))throw new IOException("Repeated Drive page.");
        }while(!string.IsNullOrEmpty(page));return list;
    }
    const string FolderMime="application/vnd.google-apps.folder";
    public async Task<IReadOnlyList<Folder>> Folders(string account,string parent,CancellationToken ct)=>(await Children(account,parent,ct)).Where(x=>x.GetProperty("mimeType").GetString()==FolderMime).Select(x=>new Folder(Identity.SafeId(x.GetProperty("id").GetString()!),x.GetProperty("name").GetString()!)).OrderBy(x=>x.Name).ToList();
    public async Task<IReadOnlyList<Track>> Scan(string account,Folder root,CancellationToken ct,IProgress<(int Folders,int Tracks)>? progress=null)
    {
        var pending=new Stack<Folder>();pending.Push(root);var visited=new HashSet<string>();var tracks=new Dictionary<string,Track>();
        while(pending.TryPop(out var folder)){
            ct.ThrowIfCancellationRequested();if(!visited.Add(folder.Id))continue;if(visited.Count>100000)throw new IOException("Folder limit exceeded.");
            foreach(var x in await Children(account,folder.Id,ct)){
                var id=Identity.SafeId(x.GetProperty("id").GetString()!);var name=x.GetProperty("name").GetString()!;var mime=x.GetProperty("mimeType").GetString()!;
                if(mime==FolderMime){pending.Push(new(id,name));continue;}
                if(mime.StartsWith("application/vnd.google-apps.")||!Identity.IsAudio(name))continue;
                if(!x.TryGetProperty("capabilities",out var cap)||!cap.TryGetProperty("canDownload",out var can)||!can.GetBoolean())continue;
                if(!x.TryGetProperty("size",out var s)||!long.TryParse(s.GetString(),out var size)||size<=0||!x.TryGetProperty("version",out var v))continue;
                tracks.TryAdd(id,new Track(id,name,folder.Id,folder.Name,v.GetString()!,size,mime,null,x.TryGetProperty("md5Checksum",out var md5)?md5.GetString():null));
                if(tracks.Count>200000)throw new IOException("Library limit exceeded.");
            }
            progress?.Report((visited.Count,tracks.Count));
        }return tracks.Values.ToList();
    }
    public async Task VerifyRevision(string account,Track track,CancellationToken ct)
    {
        using var d=await Json(account,"files/"+Identity.SafeId(track.Id)+"?fields=version,size,trashed",ct);
        var x=d.RootElement;if(x.GetProperty("trashed").GetBoolean()||x.GetProperty("version").GetString()!=track.Revision||!long.TryParse(x.GetProperty("size").GetString(),out var size)||size!=track.Size)throw new IOException("Track changed; synchronize the library.");
    }
    public async Task<byte[]> VerifiedRange(string account,Track track,long start,int count,CancellationToken ct){await VerifyRevision(account,track,ct);var bytes=await Range(account,track,start,count,ct);await VerifyRevision(account,track,ct);return bytes;}
    public async Task<byte[]> Range(string account,Track track,long start,int count,CancellationToken ct)
    {
        if(start<0||count<1||count>1024*1024||start>=track.Size)throw new ArgumentOutOfRangeException(nameof(start));
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(ct);deadline.CancelAfter(TimeSpan.FromSeconds(60));ct=deadline.Token;
        var end=Math.Min(track.Size-1,start+count-1);
        using var response=await Get(account,"files/"+Identity.SafeId(track.Id)+"?alt=media",ct,start,end);
        var range=response.Content.Headers.ContentRange;
        if(response.StatusCode!=HttpStatusCode.PartialContent||range?.From!=start||range.To!=end||range.Length!=track.Size)throw new IOException("Invalid media range.");
        int expected=checked((int)(end-start+1));var bytes=new byte[expected];using var stream=await response.Content.ReadAsStreamAsync(ct);
        await stream.ReadExactlyAsync(bytes,ct);if(await stream.ReadAsync(new byte[1],ct)!=0)throw new IOException("Oversized media range.");return bytes;
    }
    public async Task Download(string account,Track track,string path,IProgress<double>? progress,CancellationToken ct)
    {
        await VerifyRevision(account,track,ct);
        using(var output=new FileStream(path,FileMode.CreateNew,FileAccess.Write,FileShare.None,65536,true)){
            for(long offset=0;offset<track.Size;){var data=await Range(account,track,offset,1024*1024,ct);await output.WriteAsync(data,ct);offset+=data.Length;progress?.Report((double)offset/track.Size);}
            await output.FlushAsync(ct);output.Flush(true);
        }
        await VerifyRevision(account,track,ct);
        if(track.Md5 is not null){using var file=File.OpenRead(path);var hash=Convert.ToHexString(await System.Security.Cryptography.MD5.HashDataAsync(file,ct));if(!hash.Equals(track.Md5,StringComparison.OrdinalIgnoreCase))throw new IOException("Drive checksum mismatch.");}
    }
    public void Dispose()=>http.Dispose();
}
