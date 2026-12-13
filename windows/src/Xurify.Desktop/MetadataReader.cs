using System.IO;
using Windows.Storage;
using Windows.Storage.FileProperties;
using Xurify.Core;
namespace Xurify.Desktop;
internal static class MetadataReader
{
    static string? Limit(string? value)=>!string.IsNullOrWhiteSpace(value)&&value.Length<=512?value:null;
    public static async Task<MusicMetadata?> Read(Track track,string? file,Drive drive,string account,CancellationToken token){
        using var timeout=CancellationTokenSource.CreateLinkedTokenSource(token);timeout.CancelAfter(TimeSpan.FromSeconds(8));var ct=timeout.Token;
        if(file is not null){
            // Native shell properties and embedded music thumbnail; no remote artwork services.
            try{
                var storage=await StorageFile.GetFileFromPathAsync(file).AsTask(ct);
                var props=await storage.Properties.GetMusicPropertiesAsync().AsTask(ct);byte[]? picture=null;
                using var thumb=await storage.GetThumbnailAsync(ThumbnailMode.MusicView,256,ThumbnailOptions.UseCurrentScale).AsTask(ct);
                if(thumb is not null&&thumb.Type==ThumbnailType.Image&&thumb.Size is >0 and <=2097152){
                    using var stream=thumb.AsStreamForRead();picture=new byte[(int)thumb.Size];await stream.ReadExactlyAsync(picture,ct);
                }
                return new(Limit(props.Title),Limit(props.Artist),Limit(props.Album),picture);
            }catch(System.Runtime.InteropServices.COMException){}catch(UnauthorizedAccessException){}
            using var local=File.OpenRead(file);if(local.Length<10)return null;byte[] header=new byte[10];await local.ReadExactlyAsync(header,ct);int length=EmbeddedTags.HeaderLength(header);if(length==0||length>local.Length)return null;var bytes=new byte[length];header.CopyTo(bytes,0);await local.ReadExactlyAsync(bytes.AsMemory(10),ct);return EmbeddedTags.Parse(bytes);
        }
        // For remote files only read a bounded ID3 prefix; never fetch a whole track for tags.
        if(track.Size<10)return null;var head=await drive.Range(account,track,0,10,ct);int total=EmbeddedTags.HeaderLength(head);if(total==0||total>track.Size)return null;
        var data=new byte[total];head.CopyTo(data,0);for(int offset=10;offset<total;){var chunk=await drive.Range(account,track,offset,Math.Min(total-offset,1024*1024),ct);chunk.CopyTo(data,offset);offset+=chunk.Length;}return EmbeddedTags.Parse(data);
    }
}
