using System.IO;
using System.Security.Cryptography;
using Xurify.Core;
namespace Xurify.Desktop;
public sealed class OfflineStore(string root)
{
    string PathFor(string account,Track track){if(!Identity.IsAudio(track.Name))throw new InvalidDataException("Unsupported audio extension.");return Path.Combine(Identity.AccountDirectory(root,account),Identity.Hash(track.Id+"\n"+track.Revision)+Path.GetExtension(track.Name).ToLowerInvariant());}
    public void CleanupInterrupted(){if(!Directory.Exists(root))return;foreach(var f in Directory.EnumerateFiles(root,"*.part*",SearchOption.AllDirectories))File.Delete(f);}
    public long Usage()=>Directory.Exists(root)?Directory.EnumerateFiles(root,"*",SearchOption.AllDirectories).Sum(f=>new FileInfo(f).Length):0;
    public bool Exists(string account,Track t){var path=PathFor(account,t);return File.Exists(path)&&File.Exists(path+".sha256");}
    public async Task<string?> Verify(string account,Track t,CancellationToken ct){
        var p=PathFor(account,t);if(!Exists(account,t))return null;
        if(new FileInfo(p).Length!=t.Size)return null;
        using var f=File.OpenRead(p);var hash=Convert.ToHexString(await SHA256.HashDataAsync(f,ct));return hash.Equals(await File.ReadAllTextAsync(p+".sha256",ct),StringComparison.Ordinal)?p:null;
    }
    public async Task Save(string account,Track t,Drive drive,IProgress<double> progress,CancellationToken ct){
        if(await Verify(account,t,ct) is not null){progress.Report(1);return;}
        if(t.Size>1024L*1024*1024)throw new IOException("Track exceeds 1 GiB download limit.");
        string path=PathFor(account,t);Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string tmp=path+"."+Guid.NewGuid().ToString("N")+".part",hashFile=tmp+".sha256";
        try{await drive.Download(account,t,tmp,progress,ct);using(var f=File.OpenRead(tmp)){await File.WriteAllTextAsync(hashFile,Convert.ToHexString(await SHA256.HashDataAsync(f,ct)),ct);}ct.ThrowIfCancellationRequested();File.Move(tmp,path,true);File.Move(hashFile,path+".sha256",true);}
        finally{File.Delete(tmp);File.Delete(hashFile);}
    }
    public void Remove(string account,Track t){var p=PathFor(account,t);File.Delete(p);File.Delete(p+".sha256");}
    public void RemoveAccount(string account){var p=Identity.AccountDirectory(root,account);if(Directory.Exists(p))Directory.Delete(p,true);}
}
