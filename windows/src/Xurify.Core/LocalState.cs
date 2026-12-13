using System.Text.Json;
namespace Xurify.Core;
public record TrackReference(string Id,string Revision);
public record QueueSnapshot(List<TrackReference> Tracks,int Index,double Fraction,bool Shuffle,int Repeat);
public record DownloadJob(string Id,string Revision,string State);
public record DesktopPreferences(bool BackgroundSync=false,bool MinimizeToTray=false,int BufferKiB=1024,double Volume=.8,bool StartWithWindows=false);
public record WindowGeometry(double Left,double Top,double Width,double Height,bool Maximized);
public static class AtomicJson
{
    public static T? Read<T>(string path) where T:class{
        if(!File.Exists(path))return null;
        var info=new FileInfo(path);if(info.Length>16*1024*1024)throw new InvalidDataException("State file too large.");
        using var file=File.OpenRead(path);return JsonSerializer.Deserialize<T>(file)??throw new InvalidDataException("Invalid local state.");
    }
    public static void Write<T>(string path,T value){
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);var tmp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{using(var file=new FileStream(tmp,FileMode.CreateNew,FileAccess.Write,FileShare.None)){JsonSerializer.Serialize(file,value);file.Flush(true);}File.Move(tmp,path,true);}
        finally{File.Delete(tmp);}
    }
}
public sealed class LocalState(string root)
{
    string PathFor(string account,string name)=>Path.Combine(Identity.AccountDirectory(root,account),name);
    public QueueSnapshot? Queue(string account)=>AtomicJson.Read<QueueSnapshot>(PathFor(account,"queue.json"));
    public void SaveQueue(string account,QueueSnapshot snapshot)=>AtomicJson.Write(PathFor(account,"queue.json"),snapshot);
    public List<DownloadJob> Jobs(string account)=>AtomicJson.Read<List<DownloadJob>>(PathFor(account,"downloads.json"))??[];
    public void SaveJobs(string account,List<DownloadJob> jobs)=>AtomicJson.Write(PathFor(account,"downloads.json"),jobs);
    public DateTimeOffset LastSync(string account)=>AtomicJson.Read<SyncStamp>(PathFor(account,"sync.json"))?.At??DateTimeOffset.MinValue;
    public void Synced(string account)=>AtomicJson.Write(PathFor(account,"sync.json"),new SyncStamp(DateTimeOffset.UtcNow));
    public void Erase(string account){var dir=Identity.AccountDirectory(root,account);if(Directory.Exists(dir))Directory.Delete(dir,true);}
    public record SyncStamp(DateTimeOffset At);
    public static (List<Track> Tracks,int Index,double Fraction) ResolveQueue(QueueSnapshot snapshot,IReadOnlyList<Track> tracks){
        var lookup=tracks.ToDictionary(x=>x.Id);var result=new List<Track>();int selected=-1;
        for(int i=0;i<snapshot.Tracks.Count;i++){var item=snapshot.Tracks[i];if(lookup.TryGetValue(item.Id,out var t)&&t.Revision==item.Revision){if(i==snapshot.Index)selected=result.Count;result.Add(t);}}
        return (result,result.Count==0?-1:Math.Max(0,selected),selected<0||!double.IsFinite(snapshot.Fraction)?0:Math.Clamp(snapshot.Fraction,0,1));
    }
}
