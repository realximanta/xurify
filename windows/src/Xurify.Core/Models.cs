using System.Security.Cryptography;
using System.Text;
namespace Xurify.Core;
public record Track(string Id,string Name,string FolderId,string Album,string Revision,long Size,string Mime,string? LocalPath=null,string? Md5=null);
public record Folder(string Id,string Name);
public record Account(string Key,string Display);
public static class Identity
{
    public static string Hash(string value)=>Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(value))).ToLowerInvariant();
    public static string SafeId(string id) => id.Length is >0 and <=512 && id.All(c=>char.IsAsciiLetterOrDigit(c)||c=='_'||c=='-') ? id : throw new InvalidDataException("Invalid Drive identifier.");
    public static string SearchKey(string s)=>s.Normalize(NormalizationForm.FormC).ToUpperInvariant();
    public static bool IsAudio(string name)=>new[]{".mp3",".wav",".flac",".m4a",".aac",".ogg"}.Contains(Path.GetExtension(name),StringComparer.OrdinalIgnoreCase);
    public static string AccountDirectory(string root,string account)=>Path.Combine(root,Hash(account));
}
