using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
namespace Xurify.Core;
public sealed class Drive : IDisposable
{
    readonly IDriveAuthorization oauth;
    readonly HttpClient http;
    readonly TimeProvider clock;
    const string Base="https://www.googleapis.com/drive/v3/";
    const int MaxAttempts = 4;
    static readonly TimeSpan MaxRetryDelay = TimeSpan.FromSeconds(20);

    public Drive(IDriveAuthorization oauth, HttpMessageHandler? handler = null, TimeProvider? clock = null)
    {
        this.oauth = oauth;
        this.clock = clock ?? TimeProvider.System;
        http = new HttpClient(handler ?? new HttpClientHandler { AllowAutoRedirect = false }) { Timeout = TimeSpan.FromSeconds(45) };
    }

    static bool Transient(HttpRequestError error) => error is HttpRequestError.NameResolutionError
        or HttpRequestError.ConnectionError or HttpRequestError.ResponseEnded;
    static bool Transient(HttpStatusCode status) => status is HttpStatusCode.RequestTimeout
        or HttpStatusCode.TooManyRequests or HttpStatusCode.InternalServerError or HttpStatusCode.BadGateway
        or HttpStatusCode.ServiceUnavailable or HttpStatusCode.GatewayTimeout;
    static IOException TransportError() => new("Drive connection failed. Check your connection and try again.");

    // Only replay read-only GETs. Each attempt owns a fresh response and an unshared read buffer;
    // identity checks, OAuth exchanges, validation failures and local writes are never replayed here.
    async Task<T> Get<T>(string account, string path, CancellationToken ct,
        Func<HttpResponseMessage, CancellationToken, Task<T>> read, long? start = null, long? end = null)
    {
        bool refreshNext = false, refreshed = false;
        for (int attempt = 0; attempt < MaxAttempts; attempt++)
        {
            ct.ThrowIfCancellationRequested();
            using var req = new HttpRequestMessage(HttpMethod.Get, Base + path);
            string token;
            try { token = await oauth.TokenAsync(account, ct, refreshNext); }
            catch (HttpRequestException) { ct.ThrowIfCancellationRequested(); throw TransportError(); }
            catch (HttpIOException) { ct.ThrowIfCancellationRequested(); throw TransportError(); }
            req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
            refreshNext = false;
            if (start.HasValue) req.Headers.Range = new RangeHeaderValue(start, end);
            TimeSpan wait = TimeSpan.FromSeconds(1 << attempt);
            try
            {
                using var response = await http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead, ct);
                if (response.IsSuccessStatusCode) return await read(response, ct);
                var status = response.StatusCode;
                if (status == HttpStatusCode.Unauthorized && !refreshed && attempt + 1 < MaxAttempts)
                {
                    refreshNext = refreshed = true;
                    continue;
                }
                if (!Transient(status) || attempt + 1 == MaxAttempts)
                    throw new IOException($"Drive request failed ({(int)status}).");
                var retry = response.Headers.RetryAfter;
                var suggested = retry?.Delta ?? (retry?.Date - clock.GetUtcNow());
                if (suggested.HasValue)
                {
                    // Respect the server's minimum without pinning a UI action indefinitely.
                    if (suggested.Value > MaxRetryDelay) throw new IOException("Drive is busy. Try again later.");
                    wait = suggested.Value > TimeSpan.Zero ? suggested.Value : TimeSpan.Zero;
                }
            }
            catch (HttpRequestException ex)
            {
                ct.ThrowIfCancellationRequested();
                if (!Transient(ex.HttpRequestError) || attempt + 1 == MaxAttempts) throw TransportError();
            }
            catch (HttpIOException ex)
            {
                ct.ThrowIfCancellationRequested();
                if (!Transient(ex.HttpRequestError) || attempt + 1 == MaxAttempts) throw TransportError();
            }
            catch (OperationCanceledException) when (!ct.IsCancellationRequested)
            {
                // HttpClient's individual timeout, not the caller's cancellation or the outer deadline.
                if (attempt + 1 == MaxAttempts) throw TransportError();
            }
            await Task.Delay(wait, clock, ct);
        }
        throw TransportError();
    }
    static string E(string s)=>Uri.EscapeDataString(s);
    async Task<JsonDocument> Json(string account,string path,CancellationToken ct)
    {
        using var deadline=CancellationTokenSource.CreateLinkedTokenSource(ct);deadline.CancelAfter(TimeSpan.FromSeconds(60));
        return await Get(account,path,deadline.Token,async (response,token)=>{
            using var stream=await response.Content.ReadAsStreamAsync(token);using var output=new MemoryStream();
            var buffer=new byte[8192];int n;while((n=await stream.ReadAsync(buffer,token))>0){if(output.Length+n>8*1024*1024)throw new IOException("Drive metadata response too large.");output.Write(buffer,0,n);}
            try{return JsonDocument.Parse(output.ToArray());}
            catch(JsonException){throw new IOException("Invalid Drive metadata response.");}
        });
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
        return await Get(account,"files/"+Identity.SafeId(track.Id)+"?alt=media",ct,async (response,token)=>{
            var range=response.Content.Headers.ContentRange;
            if(response.StatusCode!=HttpStatusCode.PartialContent||range?.From!=start||range.To!=end||range.Length!=track.Size)throw new IOException("Invalid media range.");
            int expected=checked((int)(end-start+1));var bytes=new byte[expected];using var stream=await response.Content.ReadAsStreamAsync(token);
            await stream.ReadExactlyAsync(bytes,token);if(await stream.ReadAsync(new byte[1],token)!=0)throw new IOException("Oversized media range.");return bytes;
        },start,end);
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
