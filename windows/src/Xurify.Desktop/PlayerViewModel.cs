using System.Collections.ObjectModel;
using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Text.Json;
using System.Windows;
using System.Windows.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Microsoft.Win32;
using NAudio.Wave;
using Xurify.Core;
namespace Xurify.Desktop;
public record Row(string Title,string Subtitle,string Detail,Track? Track=null,Folder? Folder=null,string? Playlist=null);
public sealed partial class PlayerViewModel:ObservableObject,IDisposable
{
    readonly string data;readonly OAuth oauth;readonly Drive drive;readonly Library library;readonly OfflineStore offline;readonly CollectionsStore collections;
    readonly DispatcherTimer timer;readonly Dispatcher dispatcher=Dispatcher.CurrentDispatcher;
    CancellationTokenSource? operation,playback;WaveOutEvent? output;WaveStream? reader;RangeStream? remoteStream;string? temporary;bool disposed;
    List<Track> queue=[];int index=-1;string queueAccount="local";int generation;bool shuffle;int repeat;double previousVolume=.8;
    string view="all";Folder? folder;string? albumId,playlistId;List<Row> source=[];
    public ObservableCollection<Row> Rows{get;}=[];
    [ObservableProperty] string heading="All songs";
    [ObservableProperty] string accountLabel="Google Drive disconnected • connect or import local music";
    [ObservableProperty] string search="";
    [ObservableProperty] Row? selected;
    [ObservableProperty] string status="Ready";
    [ObservableProperty] double progress;
    [ObservableProperty] string nowPlaying="Nothing playing";
    [ObservableProperty] string timeLabel="0:00 / 0:00";
    [ObservableProperty] double position;
    [ObservableProperty] double volume=.8;
    [ObservableProperty] string playLabel="Play";
    [ObservableProperty] string repeatLabel="Repeat off";
    [ObservableProperty] bool busy;
    public PlayerViewModel(string data,bool smoke=false){
        this.data=data;using var stream=Assembly.GetExecutingAssembly().GetManifestResourceStream("Xurify.OAuth.json")!;
        oauth=new(JsonSerializer.Deserialize<OAuthConfig>(stream)!,data);drive=new(oauth);library=new(Path.Combine(data,"library.db"));collections=new(Path.Combine(data,"library.db"));offline=new(Path.Combine(data,"downloads"));
        if(smoke){library.Import(new("synthetic","Synthetic test tone.wav","fixture","Sample collection","1",44,"audio/wav",Path.Combine(data,"not-real.wav")));view="local";}
        timer=new DispatcherTimer{Interval=TimeSpan.FromMilliseconds(300)};timer.Tick+=(_,_)=>Tick();timer.Start();Refresh();
    }
    string AccountKey=>view=="local"||oauth.Current is null?"local":oauth.Current.Key;
    void Refresh(){
        AccountLabel=oauth.Current is null?"Google Drive disconnected • local music is available":"Connected: "+oauth.Current.Display;
        var tracks=library.Tracks(AccountKey,view is "history" or "favourites"?view: "all");
        if(view=="albums"){
            var groups=tracks.GroupBy(x=>x.FolderId).OrderBy(g=>g.Key,StringComparer.Ordinal).ToList();
            var duplicates=groups.GroupBy(g=>g.First().Album,StringComparer.Ordinal).ToDictionary(g=>g.Key,g=>g.Count(),StringComparer.Ordinal);
            var ordinals=new Dictionary<string,int>(StringComparer.Ordinal);
            source=groups.Select(g=>{var name=g.First().Album;ordinals[name]=ordinals.GetValueOrDefault(name)+1;return new Row(name,duplicates[name]>1?"Folder album "+ordinals[name]+" of "+duplicates[name]:"Folder album",g.Count()+" songs",Folder:new Folder(g.Key,name));}).OrderBy(x=>x.Title).ThenBy(x=>x.Subtitle).ToList();Heading="Albums";
        }
        else if(view=="playlists"){source=collections.List(AccountKey).Select(p=>new Row(p.Name,"Local playlist","Open",Playlist:p.Id)).ToList();Heading="Playlists";}
        else if(view=="folders"){Heading=folder?.Name??"My Drive";return;}
        else{
            if(view=="album")tracks=tracks.Where(x=>x.FolderId==albumId).ToList();
            if(view=="playlist")tracks=collections.Tracks(AccountKey,playlistId!,tracks);
            if(view=="downloads")tracks=tracks.Where(x=>offline.Exists(AccountKey,x)).ToList();
            Heading=view switch{"local"=>"Local music","favourites"=>"Favourites","history"=>"Listening history","downloads"=>"Downloads","album"=>"Album tracks","playlist"=>"Playlist tracks",_=>"All songs"};
            source=tracks.Select(x=>new Row(x.Name,x.Album,x.LocalPath is not null?"Local":offline.Exists(AccountKey,x)?"Downloaded":"Google Drive",x)).ToList();
        }
        Filter();
    }
    void Filter(){var query=Identity.SearchKey(Search);Rows.Clear();foreach(var row in source.Where(x=>Identity.SearchKey(x.Title+" "+x.Subtitle).Contains(query,StringComparison.Ordinal)))Rows.Add(row);}
    partial void OnSearchChanged(string value)=>Filter();
    partial void OnVolumeChanged(double value){if(output is not null)output.Volume=(float)value;}
    async Task Run(Func<CancellationToken,Task> work){
        if(Busy||disposed)return;Busy=true;Progress=0;using var cts=new CancellationTokenSource();operation=cts;
        try{await work(cts.Token);}catch(OperationCanceledException){Status="Cancelled.";}catch(Exception){Status="Operation failed. Check connection, access, storage or audio format and retry.";}
        finally{operation=null;Busy=false;Progress=0;}
    }
    [RelayCommand] void Cancel()=>operation?.Cancel();
    [RelayCommand] void Navigate(string destination){if(Busy)return;view=destination;Search="";Refresh();}
    [RelayCommand] Task Connect()=>Run(async ct=>{
        Stop();Status="Authorize Xurify in your browser.";await oauth.ConnectAsync(ct);view="all";Refresh();Status="Connected. Browse Drive to select a music folder.";
    });
    [RelayCommand] Task Browse()=>Run(async ct=>{
        if(oauth.Current is not Account a){Status="Connect a Google account first.";return;}var root=await drive.Root(a.Key,ct);await ShowFolder(a.Key,root,ct);
    });
    async Task ShowFolder(string a,Folder f,CancellationToken ct){var children=await drive.Folders(a,f.Id,ct);folder=f;view="folders";Heading=f.Name;source=children.Select(x=>new Row(x.Name,"Drive folder","Open",Folder:x)).ToList();Search="";Filter();Status="Open a child folder or use this folder as your music root. Browse Drive returns to My Drive.";}
    [RelayCommand] Task Open()=>Run(async ct=>{
        if(Selected?.Folder is Folder f){if(view=="folders"&&oauth.Current is Account a)await ShowFolder(a.Key,f,ct);else if(view=="albums"){albumId=f.Id;view="album";Search="";Refresh();}}
        else if(Selected?.Playlist is string p){playlistId=p;view="playlist";Search="";Refresh();}
        else if(Selected?.Track is Track t)await StartQueue([t],0,AccountKey,ct);
    });
    [RelayCommand] Task SelectFolder()=>Run(async ct=>{if(view!="folders"||folder is null||oauth.Current is not Account a){Status="Browse and open a Drive folder first.";return;}await Scan(a.Key,folder,ct);});
    [RelayCommand] Task Sync()=>Run(async ct=>{if(oauth.Current is not Account a||library.Root(a.Key) is not Folder root){Status="Choose a music root first.";return;}await Scan(a.Key,root,ct);});
    async Task Scan(string account,Folder root,CancellationToken ct){Status="Scanning complete folder tree…";root=await drive.FolderDetails(account,root.Id,ct);var tracks=await drive.Scan(account,root,ct);ct.ThrowIfCancellationRequested();if(oauth.Current?.Key!=account)throw new InvalidOperationException();await Task.Run(()=>library.Replace(account,root,tracks),ct);view="all";Refresh();Status=tracks.Count+" songs synchronized.";}
    [RelayCommand] void Favourite(){if(Busy||Selected?.Track is not Track t)return;library.Favourite(AccountKey,t.Id);Refresh();Status="Favourite toggled.";}
    [RelayCommand] void ImportFolder(){if(Busy)return;var dlg=new OpenFolderDialog{Title="Select a local audio folder"};if(dlg.ShowDialog()==true)ImportPaths(Directory.EnumerateFiles(dlg.FolderName,"*",new EnumerationOptions{RecurseSubdirectories=true,IgnoreInaccessible=true,AttributesToSkip=FileAttributes.ReparsePoint}).Take(200000));}
    [RelayCommand] void Import(){if(Busy)return;var dlg=new OpenFileDialog{Multiselect=true,Filter="Audio|*.mp3;*.wav;*.m4a;*.aac;*.flac;*.ogg"};if(dlg.ShowDialog()==true)ImportPaths(dlg.FileNames);}
    public void ImportPaths(IEnumerable<string> paths){if(Busy)return;int count=0;foreach(var p in paths.Where(File.Exists).Where(Identity.IsAudio)){var full=Path.GetFullPath(p);var info=new FileInfo(full);library.Import(new(Identity.Hash(full),info.Name,Identity.Hash(info.DirectoryName!),info.Directory!.Name,info.LastWriteTimeUtc.Ticks.ToString(),info.Length,"local",full));count++;}view="local";Search="";Refresh();Status=count+" local file references imported (originals are not copied).";}
    [RelayCommand] Task Download()=>Run(async ct=>{if(Selected?.Track is not Track t||t.LocalPath is not null||oauth.Current is not Account a){Status="Select a cloud track.";return;}Status="Downloading selected track…";await offline.Save(a.Key,t,drive,new Progress<double>(p=>Progress=p),ct);Refresh();Status="Download saved." ;});
    [RelayCommand] Task DownloadCollection()=>Run(async ct=>{
        if(oauth.Current is not Account a||view is not ("album" or "playlist")){Status="Open a cloud album or playlist first.";return;}
        var tracks=Rows.Where(x=>x.Track is not null&&x.Track.LocalPath is null).Select(x=>x.Track!).ToList();
        if(tracks.Count==0){Status="No cloud tracks in this collection.";return;}
        if(MessageBox.Show("Download "+tracks.Count+" tracks in this collection?","Download collection",MessageBoxButton.YesNo)!=MessageBoxResult.Yes)return;
        for(int i=0;i<tracks.Count;i++){ct.ThrowIfCancellationRequested();int completed=i;Status="Downloading "+(i+1)+" of "+tracks.Count;await offline.Save(a.Key,tracks[i],drive,new Progress<double>(p=>Progress=(completed+p)/tracks.Count),ct);}
        Refresh();Status="Collection downloaded.";
    });
    [RelayCommand] void RemoveDownload(){if(Busy||Selected?.Track is not Track t||oauth.Current is not Account a)return;if(MessageBox.Show("Remove this offline copy? The Drive original is unchanged.","Xurify",MessageBoxButton.YesNo)==MessageBoxResult.Yes){try{Stop();offline.Remove(a.Key,t);Refresh();Status="Offline copy removed.";}catch(IOException){Status="Could not remove offline copy.";}}}
    [RelayCommand] void NewPlaylist(){if(Busy)return;string? name=Prompt("New playlist","Playlist name");if(!string.IsNullOrWhiteSpace(name)){collections.Create(AccountKey,name.Trim());view="playlists";Refresh();}}
    [RelayCommand] void AddPlaylist(){if(Busy||Selected?.Track is not Track t)return;var list=collections.List(AccountKey);if(list.Count==0){Status="Create a playlist first.";return;}var name=Prompt("Add to playlist","Enter an existing playlist name");var match=list.Where(x=>x.Name==name).ToArray();if(match.Length!=1){Status="Enter a unique existing playlist name.";return;}collections.Add(AccountKey,match[0].Id,t.Id);Status="Added to playlist.";}
    [RelayCommand] void RenamePlaylist(){if(Busy||Selected?.Playlist is not string id)return;var name=Prompt("Rename playlist","New playlist name");if(!string.IsNullOrWhiteSpace(name)){collections.Rename(AccountKey,id,name.Trim());Refresh();}}
    [RelayCommand] void RemovePlaylistTrack(){if(Busy||view!="playlist"||playlistId is null||Selected?.Track is not Track t)return;collections.Remove(AccountKey,playlistId,t.Id);Refresh();}
    [RelayCommand] void DeletePlaylist(){if(Busy||Selected?.Playlist is not string p)return;if(MessageBox.Show("Delete selected playlist?","Xurify",MessageBoxButton.YesNo)==MessageBoxResult.Yes){collections.Delete(AccountKey,p);Refresh();}}
    static string? Prompt(string title,string label){var box=new System.Windows.Controls.TextBox{Margin=new Thickness(10),MinWidth=280};var button=new System.Windows.Controls.Button{Content="Save",IsDefault=true};var panel=new System.Windows.Controls.StackPanel{Margin=new Thickness(14)};panel.Children.Add(new System.Windows.Controls.TextBlock{Text=label});panel.Children.Add(box);panel.Children.Add(button);var w=new Window{Title=title,SizeToContent=SizeToContent.WidthAndHeight,WindowStartupLocation=WindowStartupLocation.CenterOwner,Owner=Application.Current.MainWindow,Content=panel,Background=System.Windows.Media.Brushes.Black};button.Click+=(_,_)=>w.DialogResult=true;return w.ShowDialog()==true?box.Text:null;}
    [RelayCommand] void About()=>MessageBox.Show("Xurify Windows 1.0.0 • Development build\nYour music. Your cloud. Your vibe.\nInspired by the repository owner's brother and his love of Assamese and Hindi music.\nhttps://xurify.ximanta.xyz\nxurifymusic@gmail.com\nNo backend, ads or analytics.","About Xurify");
    [RelayCommand] Task Settings()=>Run(async ct=>{
        if(oauth.Current is not Account a){MessageBox.Show("Connect Google Drive using the sidebar. Local imports stay on this PC. No analytics. Downloads are stored in local application data.","Settings");return;}
        if(MessageBox.Show("Disconnect locally and remove this account's library, playlists, history and downloads? This does not revoke Google authorization or delete Drive files. Other devices are unaffected.","Settings • privacy",MessageBoxButton.YesNo)==MessageBoxResult.Yes){Stop();await oauth.DisconnectAsync(ct);library.RemoveAccount(a.Key);offline.RemoveAccount(a.Key);view="local";Refresh();Status="Disconnected locally.";}
    });
    [RelayCommand] Task Play()=>Run(async ct=>{if(Selected?.Track is Track t){var list=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();await StartQueue(list,list.IndexOf(t),AccountKey,ct);}else Status="Choose a track.";});
    [RelayCommand] Task PlayAll()=>Run(async ct=>{var tracks=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();if(tracks.Count==0){Status="No tracks in this view.";return;}await StartQueue(tracks,0,AccountKey,ct);});
    async Task StartQueue(List<Track> tracks,int start,string account,CancellationToken ct){queue=tracks;index=start;queueAccount=account;await StartTrack(ct);}
    async Task StartTrack(CancellationToken ct){
        if(index<0||index>=queue.Count)return;Stop();var t=queue[index];var a=queueAccount;int stamp=++generation;
        var lifetime=new CancellationTokenSource();playback=lifetime;using var link=ct.Register(lifetime.Cancel);var token=lifetime.Token;Status="Opening audio…";
        try{
            string? path=t.LocalPath;
            if(path is null){if(oauth.Current?.Key!=a)throw new InvalidOperationException();path=await offline.Verify(a,t,token);}
            if(path is null){
                await drive.VerifyRevision(a,t,token);
                remoteStream=new RangeStream(t.Size,(offset,count,c)=>drive.Range(a,t,offset,count,c),token);
                try{
                    var input=remoteStream;
                    reader=await Task.Run<WaveStream>(()=>Path.GetExtension(t.Name).Equals(".wav",StringComparison.OrdinalIgnoreCase)?new WaveFileReader(input):new StreamMediaFoundationReader(input),token);
                }catch(System.Runtime.InteropServices.COMException) when(!token.IsCancellationRequested){
                    // Some Media Foundation containers require a file URL to identify their decoder.
                    remoteStream.Dispose();remoteStream=null;
                    if(t.Size>256L*1024*1024)throw new IOException("Codec fallback limit exceeded.");
                    var dir=Identity.AccountDirectory(Path.Combine(data,"temporary"),a);Directory.CreateDirectory(dir);temporary=Path.Combine(dir,Guid.NewGuid().ToString("N")+Path.GetExtension(t.Name).ToLowerInvariant());
                    Status="Decoder requires a temporary full-file fallback…";
                    await drive.Download(a,t,temporary,new Progress<double>(p=>Progress=p),token);
                    var final=temporary;reader=await Task.Run<WaveStream>(()=>new MediaFoundationReader(final),token);
                }
            }else{
                var final=path;reader=await Task.Run<WaveStream>(()=>Path.GetExtension(final).Equals(".wav",StringComparison.OrdinalIgnoreCase)?new WaveFileReader(final):new MediaFoundationReader(final),token);
            }
            token.ThrowIfCancellationRequested();output=new WaveOutEvent{Volume=(float)Volume};output.Init(reader);output.PlaybackStopped+=(_,args)=>dispatcher.BeginInvoke(new Action(()=>{if(stamp!=generation||disposed)return;if(args.Exception is not null){Stop();Status="Audio playback failed.";return;}if(!Busy)_=Run(c=>Advance(1,true,c));}));
            output.Play();NowPlaying=t.Name;PlayLabel="Pause";library.Played(a,t.Id);Status="Playing";
        }catch{Stop();throw;}
    }
    async Task Advance(int delta,bool automatic,CancellationToken ct){if(queue.Count==0)return;if(automatic&&repeat==2){await StartTrack(ct);return;}if(shuffle&&queue.Count>1){int next=Random.Shared.Next(queue.Count-1);index=next>=index?next+1:next;}else index+=delta;if(index>=queue.Count||index<0){if(repeat==1)index=(index+queue.Count)%queue.Count;else{Stop();index=Math.Clamp(index,0,queue.Count-1);Status="Queue ended.";return;}}await StartTrack(ct);}
    [RelayCommand] Task Next()=>Run(ct=>Advance(1,false,ct));
    [RelayCommand] Task Previous()=>Run(ct=>Advance(-1,false,ct));
    [RelayCommand] Task Toggle()=>Run(async ct=>{if(output is null){if(index>=0)await StartTrack(ct);return;}if(output.PlaybackState==PlaybackState.Playing){output.Pause();PlayLabel="Play";}else{output.Play();PlayLabel="Pause";}});
    [RelayCommand] void Shuffle(){shuffle=!shuffle;Status=shuffle?"Shuffle enabled":"Shuffle disabled";}
    [RelayCommand] void Repeat(){repeat=(repeat+1)%3;RepeatLabel=repeat switch{1=>"Repeat all",2=>"Repeat one",_=>"Repeat off"};}
    [RelayCommand] void Mute(){if(Volume>0){previousVolume=Volume;Volume=0;}else Volume=previousVolume;}
    void Tick(){if(reader is null)return;try{TimeLabel=reader.CurrentTime.ToString(@"m\:ss")+" / "+reader.TotalTime.ToString(@"m\:ss");Position=reader.TotalTime.TotalSeconds>0?reader.CurrentTime.TotalSeconds/reader.TotalTime.TotalSeconds:0;}catch{}}
    public void Seek(double fraction){if(reader is not null&&!Busy)try{reader.CurrentTime=TimeSpan.FromSeconds(reader.TotalTime.TotalSeconds*Math.Clamp(fraction,0,1));}catch{Status="Seek unavailable.";}}
    void Stop(){generation++;playback?.Cancel();output?.Dispose();output=null;reader?.Dispose();reader=null;remoteStream?.Dispose();remoteStream=null;playback?.Dispose();playback=null;if(temporary is not null){try{File.Delete(temporary);}catch(IOException){}temporary=null;}NowPlaying="Nothing playing";PlayLabel="Play";Position=0;TimeLabel="0:00 / 0:00";}
    public void Dispose(){disposed=true;timer.Stop();operation?.Cancel();Stop();/* outstanding operations own their cancellation; process shutdown closes network resources */}
}
