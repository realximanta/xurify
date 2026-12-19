using System.IO;
using System.Security.Cryptography;
using Xurify.Core;
namespace Xurify.Desktop;
// Presence is deliberately cheaper than integrity verification; audio is verified before opening.
public enum OfflineParts { Missing, Present, Damaged }
internal sealed class OfflineCopyUnavailableException() : IOException("The offline copy must be downloaded again.") { }
public sealed class OfflineStore(string root)
{
    string PathFor(string account,Track track){if(!Identity.IsAudio(track.Name))throw new InvalidDataException("Unsupported audio extension.");return Path.Combine(Identity.AccountDirectory(root,account),Identity.Hash(track.Id+"\n"+track.Revision)+Path.GetExtension(track.Name).ToLowerInvariant());}
    public void CleanupInterrupted(){if(!Directory.Exists(root))return;foreach(var f in Directory.EnumerateFiles(root,"*.part*",SearchOption.AllDirectories))File.Delete(f);}
    public long Usage()=>Directory.Exists(root)?Directory.EnumerateFiles(root,"*",SearchOption.AllDirectories).Sum(f=>new FileInfo(f).Length):0;
    static long? LengthOrMissing(string path,bool strict){
        var info=new FileInfo(path);
        try{return !strict&&!info.Exists?null:info.Length;}
        catch(FileNotFoundException){return null;}
        catch(DirectoryNotFoundException){return null;}
    }
    public OfflineParts Inspect(string account,Track t,bool strict=false){
        var path=PathFor(account,t);
        try{
            var size=LengthOrMissing(path,strict);var sidecar=LengthOrMissing(path+".sha256",strict);
            if(size is null&&sidecar is null)return OfflineParts.Missing;
            return size==t.Size&&sidecar==64?OfflineParts.Present:OfflineParts.Damaged;
        }catch(IOException){return OfflineParts.Damaged;}catch(UnauthorizedAccessException){return OfflineParts.Damaged;}
    }
    public async Task<string?> Verify(string account,Track t,CancellationToken ct){
        ct.ThrowIfCancellationRequested();
        var p=PathFor(account,t);if(Inspect(account,t)!=OfflineParts.Present)return null;
        using var f=File.OpenRead(p);var hash=Convert.ToHexString(await SHA256.HashDataAsync(f,ct));
        return hash.Equals(await File.ReadAllTextAsync(p+".sha256",ct),StringComparison.Ordinal)?p:null;
    }
    // Null is the only result which permits streaming, and only when there is no local intent or trace.
    public async Task<string?> ResolvePlayback(string account,Track t,bool localOnly,CancellationToken ct){
        ct.ThrowIfCancellationRequested();
        if(!localOnly&&Inspect(account,t,strict:true)==OfflineParts.Missing)return null;
        try{return await Verify(account,t,ct)??throw new OfflineCopyUnavailableException();}
        catch(OfflineCopyUnavailableException){throw;}
        catch(IOException){throw new OfflineCopyUnavailableException();}
        catch(UnauthorizedAccessException){throw new OfflineCopyUnavailableException();}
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
