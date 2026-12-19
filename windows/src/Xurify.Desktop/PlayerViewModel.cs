using System.Net.Http;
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
public record Row(string Title,string Subtitle,string Detail,Track? Track=null,Folder? Folder=null,string? Playlist=null,byte[]? Art=null,Func<byte[]?>? ArtLoader=null);
public sealed partial class PlayerViewModel:ObservableObject,IDisposable
{
    readonly string data;readonly OAuth oauth;readonly Drive drive;readonly Library library;readonly OfflineStore offline;readonly CollectionsStore collections;
    readonly LocalState state;readonly string settingsPath,erasePath;readonly bool smokeMode;DesktopPreferences preferences;DateTimeOffset? sleepUntil;DateTimeOffset nextBackgroundCheck;bool startupJobsChecked,sampling;TaskCompletionSource? idle;int? pendingEnd;double resumeFraction;long lastSaved;
    readonly DispatcherTimer timer;readonly Dispatcher dispatcher=Dispatcher.CurrentDispatcher;
    CancellationTokenSource? operation,playback;IWavePlayer? output;PcmOutput? gain;readonly Func<IWavePlayer> outputFactory;Exception? pendingPlaybackError;WaveStream? reader;RangeStream? remoteStream;string? temporary;bool disposed;
    // The shuffle timeline is scoped to a single queue, uses track IDs (not mutable indices),
    // and only advances after playback has actually started.
    readonly List<TrackReference> shuffleTrail=[];int trailPosition=-1;bool queueLocalOnly;
    void ResetTrail(){shuffleTrail.Clear();trailPosition=-1;}
    void RecordShuffle(Track t,int? destination){
        if(!shuffle)return;
        if(destination is int known){trailPosition=known;return;}
        var reference=new TrackReference(t.Id,t.Revision);
        if(trailPosition>=0&&shuffleTrail[trailPosition]==reference)return;
        if(trailPosition+1<shuffleTrail.Count)shuffleTrail.RemoveRange(trailPosition+1,shuffleTrail.Count-trailPosition-1);
        if(shuffleTrail.Count>=256)shuffleTrail.RemoveAt(0);
        shuffleTrail.Add(reference);trailPosition=shuffleTrail.Count-1;
    }
    List<Track> queue=[];int index=-1;string queueAccount="local";int generation;bool shuffle;int repeat;double previousVolume=.8;
    bool searchLocal;string view="home";Folder? folder;string? albumId,playlistId,artistId;List<Row> source=[];
    public ObservableCollection<Row> Rows{get;}=[];
    public ObservableCollection<Row> HomeAlbums{get;}=[];
    public ObservableCollection<Row> HomePlaylists{get;}=[];
    [ObservableProperty] string heading="Home";
    [ObservableProperty] string screen="home";
    [ObservableProperty] string librarySummary="";
    [ObservableProperty] string emptyMessage="Connect Google Drive or import local music to begin.";
    [ObservableProperty] bool isEmpty;
    [ObservableProperty] bool hasRoot;
    [ObservableProperty] bool connected;
    [ObservableProperty] string rootLabel="No Drive folder selected";
    [ObservableProperty] string heroTitle="Your music, on your terms.";
    [ObservableProperty] string heroDescription="Connect a Google Drive library or listen to music stored on this PC.";
    [ObservableProperty] bool backgroundSyncEnabled;
    [ObservableProperty] bool minimizeTrayEnabled;
    [ObservableProperty] bool startWindowsEnabled;
    [ObservableProperty] double bufferSizeKiB=512;
    [ObservableProperty] bool shuffleActive;
    [ObservableProperty] string elapsed="0:00";
    [ObservableProperty] string total="0:00";
    [ObservableProperty] string accountLabel="Google Drive disconnected • connect or import local music";
    [ObservableProperty] string search="";
    [ObservableProperty] Row? selected;
    [ObservableProperty] string status="Ready";
    [ObservableProperty] double progress;
    [ObservableProperty] string nowPlaying="Nothing playing";
    [ObservableProperty] string nowArtist="";
    [ObservableProperty] double durationSeconds;
    [ObservableProperty] System.Windows.Media.ImageSource? artwork;
    public bool HasPlayback=>output is not null;
    internal int PlaybackGeneration=>generation;
    internal bool IsActuallyPlaying=>output?.PlaybackState==PlaybackState.Playing;
    internal string? PlayingTrackId=>index>=0&&index<queue.Count?queue[index].Id:null;
    [ObservableProperty] string timeLabel="0:00 / 0:00";
    [ObservableProperty] double position;
    [ObservableProperty] double volume=.8;
    [ObservableProperty] string playLabel="Play";
    [ObservableProperty] string repeatLabel="Repeat off";
    [ObservableProperty] bool busy;
    public string DataDirectory=>data;
    public bool MinimizeToTray=>preferences.MinimizeToTray;
    public PlayerViewModel(string data,bool smoke=false):this(data,smoke,true,null,null,null){}
    internal PlayerViewModel(string data,bool smoke,bool seedSmoke,HttpMessageHandler? oauthHandler,HttpMessageHandler? driveHandler,Func<IWavePlayer>? testOutput){
        if(!smoke&&(oauthHandler is not null||driveHandler is not null||testOutput is not null))throw new InvalidOperationException("Test injection is restricted to smoke mode.");
        outputFactory=testOutput??(()=>new WaveOutEvent{DesiredLatency=300,NumberOfBuffers=3});
        this.data=data;smokeMode=smoke;settingsPath=Path.Combine(data,"settings.json");erasePath=Path.Combine(data,"erase.pending.json");
        state=new(Path.Combine(data,"state"));preferences=AtomicJson.Read<DesktopPreferences>(settingsPath)??new();Volume=Math.Clamp(preferences.Volume,0,1);BackgroundSyncEnabled=preferences.BackgroundSync;MinimizeTrayEnabled=preferences.MinimizeToTray;StartWindowsEnabled=preferences.StartWithWindows;BufferSizeKiB=preferences.BufferKiB;using var stream=Assembly.GetExecutingAssembly().GetManifestResourceStream("Xurify.OAuth.json")!;
        oauth=new(JsonSerializer.Deserialize<OAuthConfig>(stream)!,data,oauthHandler);drive=new(oauth,driveHandler);library=new(Path.Combine(data,"library.db"));collections=new(Path.Combine(data,"library.db"));offline=new(Path.Combine(data,"downloads"));
        RecoverErasure();
        if(Directory.Exists(Path.Combine(data,"temporary")))Directory.Delete(Path.Combine(data,"temporary"),true);
        offline.CleanupInterrupted();
        if(smoke&&seedSmoke){
            foreach(var (id,title,album) in new[]{("one","Morning Light.wav","Synthetic acoustic"),("two","সুৰ — Synthetic.wav","Synthetic Assamese"),("three","संगीत — Synthetic.wav","Synthetic Hindi"),("four","Evening Tone.wav","Synthetic acoustic")}){
                var path=Path.Combine(data,id+".wav");using(var writer=new WaveFileWriter(path,new WaveFormat(44100,16,1))){var bytes=new byte[88200];for(int i=0;i<44100;i++){short sample=(short)(Math.Sin(i*2*Math.PI*440/44100)*3000);bytes[i*2]=(byte)sample;bytes[i*2+1]=(byte)(sample>>8);}for(int second=0;second<18;second++)writer.Write(bytes,0,bytes.Length);}
                library.Import(new(id,title,Identity.Hash(album),album,"1",new FileInfo(path).Length,"audio/wav",path));
            }collections.Create("local","Synthetic evening mix");var playlist=collections.List("local")[0];collections.Add("local",playlist.Id,"one");collections.Add("local",playlist.Id,"four");view="home";Status="Synthetic preview • private library data is not used.";
        }
        RestoreQueue(oauth.Current?.Key??"local");
        timer=new DispatcherTimer{Interval=TimeSpan.FromMilliseconds(300)};timer.Tick+=(_,_)=>Tick();timer.Start();Refresh();
    }
    string AccountKey=>view=="queue"?queueAccount:view=="local"||(view=="search"&&searchLocal)||oauth.Current is null?"local":oauth.Current.Key;
    void SavePreferences(){preferences=preferences with{Volume=Volume};AtomicJson.Write(settingsPath,preferences);}
    void RestoreQueue(string account){
        queue=[];index=-1;queueAccount=account;resumeFraction=0;ResetTrail();queueLocalOnly=false;shuffle=false;ShuffleActive=false;repeat=0;RepeatLabel="Repeat off";
        try{if(state.Queue(account) is QueueSnapshot saved){var resolved=LocalState.ResolveQueue(saved,library.Tracks(account));queue=resolved.Tracks;index=resolved.Index;resumeFraction=resolved.Fraction;shuffle=saved.Shuffle;ShuffleActive=shuffle;repeat=Math.Clamp(saved.Repeat,0,2);RepeatLabel=repeat switch{1=>"Repeat all",2=>"Repeat one",_=>"Repeat off"};if(index>=0){NowPlaying=queue[index].Name+" • resume";PlayLabel="Play";Position=resumeFraction;}}}catch(IOException){Status="Could not restore queue.";}catch(JsonException){Status="Could not restore queue.";}
    }
    void SaveQueue(){
        if(queueAccount!="local"&&oauth.Current?.Key!=queueAccount)return;
        try{state.SaveQueue(queueAccount,new(queue.Select(t=>new TrackReference(t.Id,t.Revision)).ToList(),index,Math.Clamp(reader is null?resumeFraction:Position,0,1),shuffle,repeat));}catch(IOException){Status="Could not save playback state.";}
    }
    void RecoverErasure(){
        if(AtomicJson.Read<EraseRequest>(erasePath) is not EraseRequest pending)return;
        if(pending.Account=="local")throw new InvalidDataException("Invalid erasure request.");
        if(oauth.Current?.Key==pending.Account)oauth.DisconnectAsync(CancellationToken.None).GetAwaiter().GetResult();
        RemoveAccountData(pending.Account);File.Delete(erasePath);
    }
    void RemoveAccountData(string account){
        library.RemoveAccount(account);offline.RemoveAccount(account);state.Erase(account);
        var temp=Identity.AccountDirectory(Path.Combine(data,"temporary"),account);if(Directory.Exists(temp))Directory.Delete(temp,true);
    }
    sealed record EraseRequest(string Account);
    void Refresh(){
        Screen=view;Connected=oauth.Current is not null;var musicRoot=oauth.Current is Account current?library.Root(current.Key):null;HasRoot=musicRoot is not null;RootLabel=musicRoot is null?"No Drive folder selected":"Music folder: "+musicRoot.Name;
        HeroTitle=!Connected?"Your music, on your terms.":!HasRoot?"Choose your music folder.":"Your library is ready.";
        HeroDescription=!Connected?"Connect a Google Drive library or listen to music stored on this PC.":!HasRoot?"Google Drive is connected. Choose a folder to scan your music library.":RootLabel+" • Your files stay in Google Drive.";
        AccountLabel=oauth.Current is null?"Google Drive disconnected • local music is available":"Connected: "+oauth.Current.Display;
        var rowAccount=AccountKey;var tracks=library.Tracks(AccountKey,view is "history" or "favourites"?view: "all");var tags=library.MetadataFor(AccountKey);
        LibrarySummary=tracks.Count+" tracks";
        HomeAlbums.Clear();HomePlaylists.Clear();
        if(view=="home"){foreach(var g in tracks.GroupBy(t=>t.FolderId).Take(6))HomeAlbums.Add(new Row(g.First().Album,"Album",g.Count()+" tracks",Folder:new Folder(g.Key,g.First().Album),ArtLoader:()=>library.AlbumArtwork(rowAccount,g.Key)));foreach(var p in collections.List(AccountKey).Take(6))HomePlaylists.Add(new Row(p.Name,"Playlist","Open",Playlist:p.Id));}
        if(view=="albums"){
            var groups=tracks.GroupBy(x=>x.FolderId).OrderBy(g=>g.Key,StringComparer.Ordinal).ToList();
            var duplicates=groups.GroupBy(g=>g.First().Album,StringComparer.Ordinal).ToDictionary(g=>g.Key,g=>g.Count(),StringComparer.Ordinal);
            var ordinals=new Dictionary<string,int>(StringComparer.Ordinal);
            source=groups.Select(g=>{var name=g.First().Album;ordinals[name]=ordinals.GetValueOrDefault(name)+1;return new Row(name,duplicates[name]>1?"Folder album "+ordinals[name]+" of "+duplicates[name]:"Folder album",g.Count()+" songs",Folder:new Folder(g.Key,name),ArtLoader:()=>library.AlbumArtwork(rowAccount,g.Key));}).OrderBy(x=>x.Title).ThenBy(x=>x.Subtitle).ToList();Heading="Albums";
        }
        else if(view=="artists"){source=tracks.GroupBy(t=>tags.GetValueOrDefault(t.Id)?.Artist??"Unknown artist").Select(g=>new Row(g.Key,"Artist",g.Count()+" songs",Folder:new Folder(g.Key,g.Key))).OrderBy(x=>x.Title).ToList();Heading="Artists";}
        else if(view=="playlists"){source=collections.List(AccountKey).Select(p=>new Row(p.Name,"Local playlist","Open",Playlist:p.Id)).ToList();Heading="Playlists";}
        else if(view=="folders"){Heading=folder?.Name??"My Drive";return;}
        else if(view is "settings" or "about"){Heading=view=="settings"?"Settings":"About Xurify";source=[];Filter();return;}
        else{
            if(view=="album")tracks=tracks.Where(x=>x.FolderId==albumId).ToList();
            if(view=="artist")tracks=tracks.Where(x=>(tags.GetValueOrDefault(x.Id)?.Artist??"Unknown artist")==artistId).ToList();
            if(view=="playlist")tracks=collections.Tracks(AccountKey,playlistId!,tracks);
            var jobs=state.Jobs(AccountKey).ToLookup(j=>(j.Id,j.Revision));
            string SourceLabel(Track track){
                if(track.LocalPath is not null)return "Local";
                var job=jobs[(track.Id,track.Revision)].FirstOrDefault();var parts=offline.Inspect(rowAccount,track);
                if(job?.State=="repair"||parts==OfflineParts.Damaged||job?.State=="ready"&&parts==OfflineParts.Missing)return "Download needs repair";
                if(parts==OfflineParts.Present)return "Downloaded";
                return job?.State switch{"queued"=>"Download queued","paused"=>"Download paused","failed"=>"Download failed",_=>"Google Drive"};
            }
            if(view=="queue")tracks=queue.ToList();
            Heading=view switch{"home"=>"Home","search"=>rowAccount=="local"?"Search local music":"Search Google Drive","local"=>"Local music","favourites"=>"Favourites","history"=>"Recently played","downloads"=>"Downloads","album"=>tracks.FirstOrDefault()?.Album??"Album tracks","artist"=>artistId??"Artist tracks","playlist"=>collections.List(AccountKey).FirstOrDefault(p=>p.Id==playlistId)?.Name??"Playlist tracks","queue"=>"Playback queue",_=>"All songs"};
            source=tracks.Select(x=>{var tag=tags.GetValueOrDefault(x.Id);return new Row(tag?.Title??x.Name,x.Album+(tag?.Artist is string artist?" • "+artist:"")+(tag?.EmbeddedAlbum is string embedded?" • "+embedded:""),SourceLabel(x),x,ArtLoader:tag is null?null:()=>library.Metadata(rowAccount,x)?.Artwork);}).ToList();
            if(view=="downloads")source=source.Where(row=>row.Detail!="Local"&&row.Detail!="Google Drive").ToList();
        }
        if(view=="home"){
            var recent=library.Tracks(AccountKey,"history").ToList();
            var recentIds=recent.Select(t=>t.Id).ToHashSet();
            source=source.Where(row=>row.Track is Track track&&recentIds.Contains(track.Id)).OrderBy(row=>recent.FindIndex(t=>t.Id==row.Track!.Id)).Take(8).ToList();
        }
        EmptyMessage=view switch{
            "home"=>"No listening history yet. Browse your library to start playing.",
            "search"=>"No matching music. Try another title or artist.",
            "downloads"=>"Download a cloud track to listen offline.",
            "favourites"=>"Save tracks you love using the track menu.",
            "history"=>"Music you play will appear here.",
            "playlists"=>"Create a playlist to organize your music.",
            "local"=>"Import files or a folder from this PC.",
            "queue"=>"Play a track or add music to your queue.",
            _=>!Connected?"Connect Google Drive or import local music to begin.":!HasRoot?"Choose your Google Drive music folder to populate your library.":"No playable tracks found. Choose another folder or synchronize again."
        };
        if(view!="home")LibrarySummary=source.Count+(view=="albums"?" albums":view=="artists"?" artists":view=="playlists"?" playlists":" tracks");
        Filter();
    }
    void Filter(){var query=Identity.SearchKey(Search);Rows.Clear();foreach(var row in source.Where(x=>Identity.SearchKey(x.Title+" "+x.Subtitle).Contains(query,StringComparison.Ordinal)))Rows.Add(row);IsEmpty=Rows.Count==0;if(view=="search")LibrarySummary=Rows.Count+" matches";}
    partial void OnSearchChanged(string value)=>Filter();
    partial void OnVolumeChanged(double value){if(gain is not null)gain.Volume=(float)Math.Clamp(value,0,1);}
    async Task Run(Func<CancellationToken,Task> work){
        if(Busy||disposed)return;Busy=true;Progress=0;idle=new(TaskCreationOptions.RunContinuationsAsynchronously);using var cts=new CancellationTokenSource();operation=cts;
        try{await work(cts.Token);}catch(OperationCanceledException){Status="Cancelled.";}catch(Exception ex){LogFailure("operation",ex);Status=FailureMessage(ex);}
        finally{operation=null;Busy=false;Progress=0;idle?.TrySetResult();if(pendingPlaybackError is Exception failure&&!disposed){pendingPlaybackError=null;pendingEnd=null;_ = dispatcher.BeginInvoke(new Action(()=>_=Run(async c=>{await StopAsync();Status=FailureMessage(failure);})));}else if(pendingEnd==generation&&!disposed){pendingEnd=null;_ = dispatcher.BeginInvoke(new Action(()=>_=Run(c=>Advance(1,true,c))));}}
    }
    void LogFailure(string stage,Exception ex){
        // Never write exception messages, request URLs, paths, account identifiers or credentials.
        try{var path=Path.Combine(data,"diagnostics.log");if(File.Exists(path)&&new FileInfo(path).Length>256*1024)File.Delete(path);File.AppendAllText(path,$"{DateTimeOffset.UtcNow:O} {stage} {ex.GetType().Name} 0x{ex.HResult:X8}"+Environment.NewLine);}catch(IOException){}catch(UnauthorizedAccessException){}
    }
    static string FailureMessage(Exception ex)=>ex switch{
        NAudio.MmException=>"Audio output could not open. Check the Windows playback device and try again.",
        System.Runtime.InteropServices.COMException=>"The audio decoder could not open this format. Try a WAV or MP3 file.",
        System.Net.Http.HttpRequestException=>"Network request failed. Check your connection and retry.",
        UnauthorizedAccessException=>"Access denied. Check folder or file permissions.",
        OfflineCopyUnavailableException=>"Offline copy is missing or damaged. Select the track and choose Download again. Nothing was streamed.",
        IOException=>"Music could not be read or synchronized. Check the file, Drive access and network, then retry.",
        _=>"Operation could not complete. Retry or check the local diagnostics log in Settings."
    };
    [RelayCommand] void Cancel()=>operation?.Cancel();
    [RelayCommand] void Navigate(string destination){if(Busy)return;searchLocal=destination=="search"&&AccountKey=="local";view=destination;Search="";Refresh();}
    [RelayCommand] Task Connect()=>Run(async ct=>{
        SaveQueue();await StopAsync();Status="Authorize Xurify in your browser.";await Task.Run(RecoverErasure,ct);try{await oauth.ConnectAsync(ct);}finally{RestoreQueue(oauth.Current?.Key??"local");startupJobsChecked=false;view="home";Search="";Refresh();}Status="Google account connected.";var active=oauth.Current??throw new InvalidOperationException("Authorization did not return an active account.");if(library.Root(active.Key) is null)await ChooseRoot(active.Key,ct);else Status="Connected. Your saved library is ready.";
    });
    [RelayCommand] Task Browse()=>Run(async ct=>{
        if(oauth.Current is not Account a){Status="Connect a Google account first.";return;}await ChooseRoot(a.Key,ct);
    });
    async Task ChooseRoot(string account,CancellationToken ct){
        var root=await drive.Root(account,ct);
        var picker=new FolderPicker(drive,account,root,ct){Owner=Application.Current.MainWindow};
        if(picker.ShowDialog()==true&&picker.Chosen is Folder chosen){
            await Scan(account,chosen,ct);
        }else Status="No folder selected. You can choose a music folder from Home or Settings.";
    }
    async Task ShowFolder(string a,Folder f,CancellationToken ct){var children=await drive.Folders(a,f.Id,ct);folder=f;view="folders";Heading=f.Name;source=children.Select(x=>new Row(x.Name,"Drive folder","Open",Folder:x)).ToList();Search="";Filter();Status="Open a child folder or use this folder as your music root. Browse Drive returns to My Drive.";}
    [RelayCommand] Task Open()=>Run(async ct=>{
        if(Selected?.Folder is Folder f){if(view=="folders"&&oauth.Current is Account a)await ShowFolder(a.Key,f,ct);else if(view=="albums"){albumId=f.Id;view="album";Search="";Refresh();}else if(view=="artists"){artistId=f.Id;view="artist";Search="";Refresh();}}
        else if(Selected?.Playlist is string p){playlistId=p;view="playlist";Search="";Refresh();}
        else if(Selected?.Track is Track t){var list=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();await StartQueue(list,list.IndexOf(t),AccountKey,ct);}
    });
    [RelayCommand] Task SelectFolder()=>Run(async ct=>{if(view!="folders"||folder is null||oauth.Current is not Account a){Status="Browse and open a Drive folder first.";return;}await Scan(a.Key,folder,ct);});
    [RelayCommand] Task Sync()=>Run(async ct=>{if(oauth.Current is not Account a||library.Root(a.Key) is not Folder root){Status="Choose a music root first.";return;}await Scan(a.Key,root,ct);});
    async Task Scan(string account,Folder root,CancellationToken ct,bool navigate=true){Status="Scanning complete folder tree…";root=await drive.FolderDetails(account,root.Id,ct);var tracks=await drive.Scan(account,root,ct,new Progress<(int Folders,int Tracks)>(p=>Status=$"Scanning • {p.Folders} folders • {p.Tracks} tracks"));ct.ThrowIfCancellationRequested();if(oauth.Current?.Key!=account)throw new InvalidOperationException();await Task.Run(()=>library.Replace(account,root,tracks),ct);state.Synced(account);if(navigate)view="all";if(view!="folders")Refresh();Status=tracks.Count==0?"No supported music found in this folder. Choose another folder or retry.":tracks.Count+" songs synchronized.";}
    public void OpenHomeCollection(Row row){if(Busy)return;if(row.Playlist is string p){playlistId=p;view="playlist";}else if(row.Folder is Folder f){albumId=f.Id;view="album";}else return;Search="";Refresh();}
    [RelayCommand] void Favourite(){if(Busy||Selected?.Track is not Track t)return;library.Favourite(AccountKey,t.Id);Refresh();Status="Favourite toggled.";}
    [RelayCommand] Task ImportFolder(){
        if(Busy)return Task.CompletedTask;var dlg=new OpenFolderDialog{Title="Select a local audio folder"};
        return dlg.ShowDialog()==true?ImportPathsAsync(Directory.EnumerateFiles(dlg.FolderName,"*",new EnumerationOptions{RecurseSubdirectories=true,IgnoreInaccessible=true,AttributesToSkip=FileAttributes.ReparsePoint})):Task.CompletedTask;
    }
    [RelayCommand] Task Import(){
        if(Busy)return Task.CompletedTask;var dlg=new OpenFileDialog{Multiselect=true,Filter="Audio|*.mp3;*.wav;*.m4a;*.aac;*.flac;*.ogg"};return dlg.ShowDialog()==true?ImportPathsAsync(dlg.FileNames):Task.CompletedTask;
    }
    public Task ImportPathsAsync(IEnumerable<string> paths)=>Run(async ct=>{
        Status="Reading local music…";
        int count=await Task.Run(()=>{
            var tracks=new List<Track>();
            foreach(var p in paths.Take(200000)){ct.ThrowIfCancellationRequested();if(!File.Exists(p)||!Identity.IsAudio(p))continue;var full=Path.GetFullPath(p);var info=new FileInfo(full);tracks.Add(new(Identity.Hash(full),info.Name,Identity.Hash(info.DirectoryName!),info.Directory!.Name,info.LastWriteTimeUtc.Ticks.ToString(),info.Length,"local",full));}
            library.ImportBatch(tracks,ct);return tracks.Count;
        },ct);
        view="local";Search="";Refresh();Status=count+" local file references imported (originals are not copied).";
    });
    void Enqueue(string account,IEnumerable<Track> tracks){
        var jobs=state.Jobs(account);
        foreach(var t in tracks){jobs.RemoveAll(x=>x.Id==t.Id);jobs.Add(new(t.Id,t.Revision,"queued"));}
        state.SaveJobs(account,jobs);
    }
    async Task DrainDownloads(string account,CancellationToken ct){
        var jobs=state.Jobs(account);var tracks=library.Tracks(account).ToDictionary(t=>t.Id);int count=jobs.Count(x=>x.State=="queued"),done=0;
        foreach(var job in jobs.Where(x=>x.State=="queued").ToList()){
            if(oauth.Current?.Key!=account)throw new InvalidOperationException("Account changed.");
            if(!tracks.TryGetValue(job.Id,out var t)||t.Revision!=job.Revision){jobs.Remove(job);state.SaveJobs(account,jobs);continue;}
            try{
                ct.ThrowIfCancellationRequested();Status="Downloading "+(done+1)+" of "+count;int completed=done;
                await offline.Save(account,t,drive,new Progress<double>(value=>Progress=(completed+value)/Math.Max(1,count)),ct);
                jobs[jobs.IndexOf(job)]=job with{State="ready"};state.SaveJobs(account,jobs);done++;
            }catch(OperationCanceledException){jobs=jobs.Select(x=>x.State=="queued"?x with{State="paused"}:x).ToList();state.SaveJobs(account,jobs);throw;}
            catch{jobs[jobs.IndexOf(job)]=job with{State="failed"};state.SaveJobs(account,jobs);throw;}
        }
        if(view!="folders")Refresh();Status=done+" download(s) completed.";
    }
    [RelayCommand] Task Download()=>Run(async ct=>{
        if(Selected?.Track is not Track t||t.LocalPath is not null||oauth.Current is not Account a){Status="Select a cloud track.";return;}
        Enqueue(a.Key,[t]);await DrainDownloads(a.Key,ct);
    });
    [RelayCommand] Task DownloadCollection()=>Run(async ct=>{
        if(oauth.Current is not Account a||view is not ("album" or "playlist")){Status="Open a cloud album or playlist first.";return;}
        var tracks=Rows.Where(x=>x.Track is not null&&x.Track.LocalPath is null).Select(x=>x.Track!).ToList();
        if(tracks.Count==0){Status="No cloud tracks in this collection.";return;}
        if(MessageBox.Show("Download "+tracks.Count+" tracks in this collection?","Download collection",MessageBoxButton.YesNo)!=MessageBoxResult.Yes)return;
        Enqueue(a.Key,tracks);await DrainDownloads(a.Key,ct);
    });
    [RelayCommand] Task RetryDownloads()=>Run(async ct=>{
        if(oauth.Current is not Account a)return;state.SaveJobs(a.Key,state.Jobs(a.Key).Select(j=>j.State=="ready"?j:j with{State="queued"}).ToList());await DrainDownloads(a.Key,ct);
    });
    [RelayCommand] Task RemoveDownload()=>Run(async ct=>{
        if(Selected?.Track is not Track t||oauth.Current is not Account a||t.LocalPath is not null)return;
        if(MessageBox.Show("Remove this offline copy and any pending download? The Drive original is unchanged.","Xurify",MessageBoxButton.YesNo)!=MessageBoxResult.Yes)return;
        SaveQueue();await StopAsync();offline.Remove(a.Key,t);state.SaveJobs(a.Key,state.Jobs(a.Key).Where(x=>x.Id!=t.Id).ToList());Refresh();Status="Offline copy removed.";
    });
    [RelayCommand] void NewPlaylist(){if(Busy)return;string? name=Prompt("New playlist","Playlist name");if(!string.IsNullOrWhiteSpace(name)){collections.Create(AccountKey,name.Trim());view="playlists";Refresh();}}
    [RelayCommand] void AddPlaylist(){if(Busy||Selected?.Track is not Track t)return;var list=collections.List(AccountKey);if(list.Count==0){Status="Create a playlist first.";return;}var picker=new System.Windows.Controls.ListBox{ItemsSource=list,DisplayMemberPath="Name",MinHeight=160,Margin=new Thickness(0,8,0,8)};var add=new System.Windows.Controls.Button{Content="Add to playlist",IsDefault=true};var cancel=new System.Windows.Controls.Button{Content="Cancel",IsCancel=true};var panel=new System.Windows.Controls.StackPanel{Margin=new Thickness(20)};panel.Children.Add(new System.Windows.Controls.TextBlock{Text="Choose a playlist",FontSize=23});panel.Children.Add(picker);var actions=new System.Windows.Controls.WrapPanel{HorizontalAlignment=HorizontalAlignment.Right};actions.Children.Add(cancel);actions.Children.Add(add);panel.Children.Add(actions);var dialog=new Window{Title="Add to playlist",Width=440,SizeToContent=SizeToContent.Height,WindowStartupLocation=WindowStartupLocation.CenterOwner,Owner=Application.Current.MainWindow,Content=panel,Background=System.Windows.Media.Brushes.Black,Foreground=System.Windows.Media.Brushes.White};add.Click+=(_,_)=>{if(picker.SelectedItem is Playlist)dialog.DialogResult=true;};if(dialog.ShowDialog()!=true||picker.SelectedItem is not Playlist match)return;collections.Add(AccountKey,match.Id,t.Id);Status="Added to playlist.";}
    [RelayCommand] void RenamePlaylist(){if(Busy||Selected?.Playlist is not string id)return;var name=Prompt("Rename playlist","New playlist name");if(!string.IsNullOrWhiteSpace(name)){collections.Rename(AccountKey,id,name.Trim());Refresh();}}
    [RelayCommand] void RemovePlaylistTrack(){if(Busy||view!="playlist"||playlistId is null||Selected?.Track is not Track t)return;collections.Remove(AccountKey,playlistId,t.Id);Refresh();}
    [RelayCommand] void MovePlaylist(string direction){if(Busy||view!="playlist"||playlistId is null||Selected?.Track is not Track t)return;collections.Move(AccountKey,playlistId,t.Id,direction=="up"?-1:1);Refresh();Selected=Rows.FirstOrDefault(x=>x.Track?.Id==t.Id);}
    [RelayCommand] void DeletePlaylist(){if(Busy||Selected?.Playlist is not string p)return;if(MessageBox.Show("Delete selected playlist?","Xurify",MessageBoxButton.YesNo)==MessageBoxResult.Yes){collections.Delete(AccountKey,p);Refresh();}}
    static string? Prompt(string title,string label){var box=new System.Windows.Controls.TextBox{Margin=new Thickness(10),MinWidth=280};var button=new System.Windows.Controls.Button{Content="Save",IsDefault=true};var panel=new System.Windows.Controls.StackPanel{Margin=new Thickness(14)};panel.Children.Add(new System.Windows.Controls.TextBlock{Text=label});panel.Children.Add(box);panel.Children.Add(button);var w=new Window{Title=title,SizeToContent=SizeToContent.WidthAndHeight,WindowStartupLocation=WindowStartupLocation.CenterOwner,Owner=Application.Current.MainWindow,Content=panel,Background=System.Windows.Media.Brushes.Black,Foreground=System.Windows.Media.Brushes.White};button.Click+=(_,_)=>w.DialogResult=true;return w.ShowDialog()==true?box.Text:null;}
    [RelayCommand] void About()=>MessageBox.Show("Xurify Windows 1.0.0 • Development build\nYour music. Your cloud. Your vibe.\nInspired by the repository owner's brother and his love of Assamese and Hindi music.\nhttps://xurify.ximanta.xyz\nxurifymusic@gmail.com\nNo backend, ads or analytics.","About Xurify");
    [RelayCommand] void SaveSettings(){
        if(Busy)return;
        try{
            if(StartWindowsEnabled!=preferences.StartWithWindows&&!smokeMode){using var key=Microsoft.Win32.Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");if(StartWindowsEnabled)key.SetValue("Xurify","\""+Environment.ProcessPath+"\"");else key.DeleteValue("Xurify",false);}
            preferences=preferences with{BackgroundSync=BackgroundSyncEnabled,MinimizeToTray=MinimizeTrayEnabled,StartWithWindows=StartWindowsEnabled,BufferKiB=(int)Math.Clamp(BufferSizeKiB,64,1024)};
            SavePreferences();Status="Preferences saved.";
        }catch(Exception ex){LogFailure("settings",ex);Status="Could not save preferences. Check Windows permissions and retry.";}
    }
    [RelayCommand] void Settings(){
        if(Busy)return;
        var panel=new System.Windows.Controls.StackPanel{Margin=new Thickness(18)};
        var window=new Window{Title="Xurify settings",Width=460,SizeToContent=SizeToContent.Height,WindowStartupLocation=WindowStartupLocation.CenterOwner,Owner=Application.Current.MainWindow,Content=panel,Background=System.Windows.Media.Brushes.Black,Foreground=System.Windows.Media.Brushes.White};
        panel.Children.Add(new System.Windows.Controls.TextBlock{Text="Desktop and playback",FontSize=22,Margin=new Thickness(0,0,0,10)});
        var sync=new System.Windows.Controls.CheckBox{Content="Background sync every 12 hours while Xurify runs",IsChecked=preferences.BackgroundSync,Foreground=System.Windows.Media.Brushes.White,Margin=new Thickness(4)};
        var tray=new System.Windows.Controls.CheckBox{Content="Minimize to tray",IsChecked=preferences.MinimizeToTray,Foreground=System.Windows.Media.Brushes.White,Margin=new Thickness(4)};
        panel.Children.Add(sync);panel.Children.Add(tray);
        var startup=new System.Windows.Controls.CheckBox{Content="Start Xurify with Windows",IsChecked=preferences.StartWithWindows,Foreground=System.Windows.Media.Brushes.White,Margin=new Thickness(4)};panel.Children.Add(startup);
        panel.Children.Add(new System.Windows.Controls.TextBlock{Text="Streaming memory buffer (64–1024 KiB)",Margin=new Thickness(4)});
        var buffer=new System.Windows.Controls.Slider{Minimum=64,Maximum=1024,TickFrequency=64,IsSnapToTickEnabled=true,Value=Math.Clamp(preferences.BufferKiB,64,1024),Margin=new Thickness(4)};
        panel.Children.Add(buffer);
        void Apply(){
            bool start=startup.IsChecked==true;
            if(start!=preferences.StartWithWindows){using var key=Microsoft.Win32.Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run");if(start)key.SetValue("Xurify","\""+Environment.ProcessPath+"\"");else key.DeleteValue("Xurify",false);}
            preferences=preferences with{BackgroundSync=sync.IsChecked==true,MinimizeToTray=tray.IsChecked==true,BufferKiB=(int)buffer.Value,StartWithWindows=start};SavePreferences();
        }
        void ActionButton(string text,Action action){var button=new System.Windows.Controls.Button{Content=text};button.Click+=(_,_)=>{Apply();window.Close();action();};panel.Children.Add(button);}
        ActionButton("Sleep timer",()=>SleepCommand.Execute(null));
        ActionButton("Storage usage and temporary cache",()=>StorageCommand.Execute(null));
        ActionButton("Retry pending downloads",()=>RetryDownloadsCommand.Execute(null));
        ActionButton("Disconnect and remove current account data",()=>DisconnectCommand.Execute(null));
        ActionButton("Save settings",()=>{});
        window.ShowDialog();
    }
    [RelayCommand] void Sleep(){
        var value=Prompt("Sleep timer","Minutes (0 cancels the timer)");
        if(value is not null&&int.TryParse(value,out int minutes)&&minutes>=0&&minutes<=720){sleepUntil=minutes==0?null:DateTimeOffset.UtcNow.AddMinutes(minutes);Status=minutes==0?"Sleep timer disabled.":"Sleep timer set for "+minutes+" minutes.";}
    }
    [RelayCommand] Task Storage()=>Run(async ct=>{
        long bytes=await Task.Run(()=>offline.Usage(),ct);
        if(MessageBox.Show("Offline storage: "+(bytes/1048576.0).ToString("F1")+" MiB. Streaming cache is bounded in memory. Clear temporary playback files (stops playback)?","Storage",MessageBoxButton.YesNo)==MessageBoxResult.Yes){SaveQueue();await StopAsync();var dir=Path.Combine(data,"temporary");if(Directory.Exists(dir))await Task.Run(()=>Directory.Delete(dir,true),ct);Status="Temporary cache cleared.";}
    });
    [RelayCommand] Task Disconnect()=>Run(async ct=>{
        if(oauth.Current is not Account a){Status="No active Google account.";return;}
        if(MessageBox.Show("Disconnect locally and remove this account's library, playlists, history, queue and downloads? This does not revoke Google authorization or delete Drive files.","Privacy",MessageBoxButton.YesNo)!=MessageBoxResult.Yes)return;
        await StopAsync();AtomicJson.Write(erasePath,new EraseRequest(a.Key));
        await oauth.DisconnectAsync(CancellationToken.None);queue=[];index=-1;queueAccount="local";view="local";Refresh();
        await Task.Run(()=>RemoveAccountData(a.Key));File.Delete(erasePath);RestoreQueue("local");Refresh();Status="Disconnected locally.";
    });
    [RelayCommand] void AddQueue(){if(Busy||Selected?.Track is not Track t)return;string account=AccountKey;if(queueAccount!=account){if(HasPlayback){Status="Stop or switch the existing playback account before adding this track.";return;}queue=[];index=-1;queueAccount=account;resumeFraction=0;ResetTrail();queueLocalOnly=false;}if(queue.All(x=>x.Id!=t.Id)){queue.Add(t);if(index<0)index=0;SaveQueue();Status="Added to queue.";}if(view=="queue")Refresh();}
    [RelayCommand] void RemoveQueue(){if(Busy||view!="queue"||Selected?.Track is not Track t)return;int i=queue.FindIndex(x=>x.Id==t.Id);if(i<0)return;if(i==index&&HasPlayback){Status="Use Next before removing the playing track.";return;}queue.RemoveAt(i);for(int k=shuffleTrail.Count-1;k>=0;k--)if(shuffleTrail[k].Id==t.Id){shuffleTrail.RemoveAt(k);if(k<=trailPosition)trailPosition--;}if(i<index)index--;if(index>=queue.Count)index=queue.Count-1;if(queue.Count==0){resumeFraction=0;NowPlaying="Nothing playing";}SaveQueue();Refresh();}
    [RelayCommand] void MoveQueue(string direction){if(Busy||view!="queue"||Selected?.Track is not Track t)return;int i=queue.FindIndex(x=>x.Id==t.Id),j=i+(direction=="up"?-1:1);if(i<0||j<0||j>=queue.Count)return;(queue[i],queue[j])=(queue[j],queue[i]);if(index==i)index=j;else if(index==j)index=i;SaveQueue();Refresh();Selected=Rows.FirstOrDefault(x=>x.Track?.Id==t.Id);}
    [RelayCommand] Task Play()=>Run(async ct=>{if(Selected?.Track is Track t){var list=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();await StartQueue(list,list.IndexOf(t),AccountKey,ct);}else Status="Choose a track.";});
    [RelayCommand] Task PlayAll()=>Run(async ct=>{var tracks=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();if(tracks.Count==0){Status="No tracks in this view.";return;}await StartQueue(tracks,0,AccountKey,ct);});
    async Task StartQueue(List<Track> tracks,int start,string account,CancellationToken ct){SaveQueue();bool downloads=view=="downloads"||(view=="queue"&&queueLocalOnly);queue=tracks;index=start;queueAccount=account;resumeFraction=0;ResetTrail();queueLocalOnly=downloads;await StartTrack(ct);}
    async Task StartTrack(CancellationToken ct,int? trailDestination=null){
        if(index<0||index>=queue.Count)return;await StopAsync();var t=queue[index];var a=queueAccount;int stamp=++generation;
        var lifetime=new CancellationTokenSource();playback=lifetime;using var link=ct.Register(lifetime.Cancel);var token=lifetime.Token;Status="Opening audio…";
        try{
            string? path=t.LocalPath;
            if(path is null){
                if(oauth.Current?.Key!=a)throw new InvalidOperationException();
                var jobs=state.Jobs(a);var job=jobs.Find(j=>j.Id==t.Id&&j.Revision==t.Revision);
                try{path=await offline.ResolvePlayback(a,t,queueLocalOnly||(job?.State is "ready" or "repair"),token);}
                catch(OfflineCopyUnavailableException){
                    // A damaged file remains visible for an explicit repair; never start a Drive fallback.
                    if(job is null||job.State=="ready"){
                        jobs.RemoveAll(j=>j.Id==t.Id&&j.Revision==t.Revision);jobs.Add(new(t.Id,t.Revision,"repair"));state.SaveJobs(a,jobs);
                    }
                    if(view!="folders")Refresh();throw;
                }
                // Upgrade legacy copies as they are used. A later deletion of both files stays local-only.
                if(path is not null&&job?.State!="ready"){
                    jobs.RemoveAll(j=>j.Id==t.Id&&j.Revision==t.Revision);jobs.Add(new(t.Id,t.Revision,"ready"));state.SaveJobs(a,jobs);
                }
            }
            if(path is null){
                await drive.VerifyRevision(a,t,token);
                remoteStream=new RangeStream(t.Size,(offset,count,c)=>drive.VerifiedRange(a,t,offset,count,c),token,Math.Clamp(preferences.BufferKiB,64,1024)*1024);
                try{
                    var input=remoteStream;
                    reader=await Task.Run<WaveStream>(()=>Path.GetExtension(t.Name).Equals(".wav",StringComparison.OrdinalIgnoreCase)?new WaveFileReader(input):new StreamMediaFoundationReader(input),token);
                }catch(Exception ex) when(!token.IsCancellationRequested && ex is System.Runtime.InteropServices.COMException or FormatException or NotSupportedException){
                    // Some Media Foundation containers require a file URL to identify their decoder.
                    LogFailure("stream-decoder-fallback",ex);remoteStream.Dispose();remoteStream=null;
                    if(t.Size>256L*1024*1024)throw new IOException("Codec fallback limit exceeded.");
                    var dir=Identity.AccountDirectory(Path.Combine(data,"temporary"),a);Directory.CreateDirectory(dir);temporary=Path.Combine(dir,Guid.NewGuid().ToString("N")+Path.GetExtension(t.Name).ToLowerInvariant());
                    Status="Decoder requires a temporary full-file fallback…";
                    await drive.Download(a,t,temporary,new Progress<double>(p=>Progress=p),token);
                    var final=temporary;reader=await Task.Run<WaveStream>(()=>new MediaFoundationReader(final),token);
                }
            }else{
                var final=path;reader=await Task.Run<WaveStream>(()=>Path.GetExtension(final).Equals(".wav",StringComparison.OrdinalIgnoreCase)?new WaveFileReader(final):new MediaFoundationReader(final),token);
            }
            token.ThrowIfCancellationRequested();var opened=reader??throw new IOException("Decoder unavailable.");var seek=resumeFraction;resumeFraction=0;
            output=outputFactory();var device=output;float initialGain=(float)Volume;var pcm=await Task.Run(()=>{if(seek>0)opened.CurrentTime=TimeSpan.FromSeconds(opened.TotalTime.TotalSeconds*seek);var converted=new PcmOutput(opened){Volume=initialGain};device.Init(converted);return converted;},token);gain=pcm;gain.Volume=(float)Volume;token.ThrowIfCancellationRequested();output.PlaybackStopped+=(_,args)=>_ = dispatcher.BeginInvoke(new Action(()=>{if(stamp!=generation||disposed)return;if(args.Exception is not null){LogFailure("audio-output",args.Exception);if(Busy)pendingPlaybackError=args.Exception;else _=Run(async c=>{await StopAsync();Status=FailureMessage(args.Exception);});return;}if(!Busy)_=Run(c=>Advance(1,true,c));else pendingEnd=stamp;}));
            await Task.Run(device.Play,token);NowPlaying=t.Name;PlayLabel="Pause";DurationSeconds=await Task.Run(()=>opened.TotalTime.TotalSeconds,token);Total=TimeSpan.FromSeconds(DurationSeconds).ToString(@"m\:ss");Elapsed=TimeSpan.FromSeconds(DurationSeconds*seek).ToString(@"m\:ss");TimeLabel=Elapsed+" / "+Total;library.Played(a,t.Id);RecordShuffle(t,trailDestination);Position=seek;SaveQueue();Status="Playing";
            var metadata=library.Metadata(a,t);if(metadata is not null)ApplyMetadata(metadata,t);
            else _=LoadMetadataAsync(t,path??temporary,a,stamp,token);
        }catch{await StopAsync();throw;}
    }
    async Task LoadMetadataAsync(Track track,string? path,string account,int stamp,CancellationToken token){
        try{var metadata=await Task.Run(()=>MetadataReader.Read(track,path,drive,account,token),token);
            if(metadata is not null&&stamp==generation&&!token.IsCancellationRequested&&!disposed){library.SaveMetadata(account,track,metadata);ApplyMetadata(metadata,track);}
        }catch(OperationCanceledException){}catch(Exception ex){LogFailure("metadata",ex);}
    }
    void ApplyMetadata(MusicMetadata metadata,Track track){
        NowPlaying=metadata.Title??track.Name;NowArtist=metadata.Artist??"";Artwork=null;
        if(metadata.Artwork is byte[] bytes)try{using var stream=new MemoryStream(bytes);var image=new System.Windows.Media.Imaging.BitmapImage();image.BeginInit();image.CacheOption=System.Windows.Media.Imaging.BitmapCacheOption.OnLoad;image.DecodePixelWidth=128;image.StreamSource=stream;image.EndInit();image.Freeze();Artwork=image;}catch(Exception ex){LogFailure("artwork",ex);}
    }
    async Task Advance(int delta,bool automatic,CancellationToken ct){
        if(queue.Count==0)return;SaveQueue();resumeFraction=0;
        if(automatic&&repeat==2){await StartTrack(ct);return;}
        if(shuffle){
            for(int i=trailPosition+delta;i>=0&&i<shuffleTrail.Count;i+=delta){
                var reference=shuffleTrail[i];int found=queue.FindIndex(t=>t.Id==reference.Id&&t.Revision==reference.Revision);
                if(found>=0){index=found;await StartTrack(ct,i);return;}
            }
            if(delta<0){await StartTrack(ct);return;} // no earlier played track: restart this one
            if(queue.Count>1){int next=Random.Shared.Next(queue.Count-1);index=next>=index?next+1:next;await StartTrack(ct);return;}
        }
        index+=delta;
        if(index>=queue.Count||index<0){
            if(repeat==1)index=(index+queue.Count)%queue.Count;
            else{await StopAsync();index=Math.Clamp(index,0,queue.Count-1);SaveQueue();Status="Queue ended.";return;}
        }
        await StartTrack(ct);
    }
    [RelayCommand] Task Next()=>Run(ct=>Advance(1,false,ct));
    [RelayCommand] Task Previous()=>Run(async ct=>{if(!shuffle&&index==0){resumeFraction=0;await StartTrack(ct);}else await Advance(-1,false,ct);});
    [RelayCommand] Task Toggle()=>Run(async ct=>{if(output is null){if(index>=0)await StartTrack(ct);else if(Selected?.Track is Track t){var tracks=Rows.Where(x=>x.Track is not null).Select(x=>x.Track!).ToList();await StartQueue(tracks,tracks.IndexOf(t),AccountKey,ct);}else Status="Choose a track to start playback.";return;}var device=output;if(device.PlaybackState==PlaybackState.Playing){await Task.Run(device.Pause,ct);PlayLabel="Play";}else{await Task.Run(device.Play,ct);PlayLabel="Pause";}});
    [RelayCommand] void Shuffle(){shuffle=!shuffle;ShuffleActive=shuffle;ResetTrail();if(shuffle&&HasPlayback&&index>=0)RecordShuffle(queue[index],null);SaveQueue();Status=shuffle?"Shuffle enabled":"Shuffle disabled";}
    [RelayCommand] void Repeat(){repeat=(repeat+1)%3;SaveQueue();RepeatLabel=repeat switch{1=>"Repeat all",2=>"Repeat one",_=>"Repeat off"};}
    internal void CreateSmokeCollection(){if(!smokeMode)throw new InvalidOperationException();var tracks=library.Tracks(AccountKey);if(tracks.Count==0)return;collections.Create(AccountKey,"Synthetic favourites");var p=collections.List(AccountKey).First(x=>x.Name=="Synthetic favourites");foreach(var t in tracks.Take(2))collections.Add(AccountKey,p.Id,t.Id);Refresh();}
    [RelayCommand] void FavouritePlaying(){if(index<0||index>=queue.Count||Busy)return;library.Favourite(queueAccount,queue[index].Id);Refresh();Status="Favourite toggled for current track.";}
    [RelayCommand] void Mute(){if(Volume>0){previousVolume=Volume;Volume=0;}else Volume=previousVolume;}
    async void Tick(){
        if(disposed)return;
        if(sleepUntil is DateTimeOffset deadline&&DateTimeOffset.UtcNow>=deadline){sleepUntil=null;if(output?.PlaybackState==PlaybackState.Playing){output.Pause();PlayLabel="Play";Status="Sleep timer ended.";}}
        if(!smokeMode&&!Busy&&DateTimeOffset.UtcNow>=nextBackgroundCheck){
            nextBackgroundCheck=DateTimeOffset.UtcNow.AddMinutes(1);
            if(oauth.Current is Account a){
                if(!startupJobsChecked){startupJobsChecked=true;try{if(state.Jobs(a.Key).Any(j=>j.State=="queued")){_=Run(ct=>DrainDownloads(a.Key,ct));return;}}catch(IOException){Status="Could not read pending downloads.";}}
                if(preferences.BackgroundSync&&library.Root(a.Key) is Folder root&&DateTimeOffset.UtcNow-state.LastSync(a.Key)>=TimeSpan.FromHours(12)){_=Run(ct=>Scan(a.Key,root,ct,false));return;}
            }
        }
        if(sampling||Busy||reader is null)return;sampling=true;var current=reader;int stamp=generation;
        try{var times=await Task.Run(()=>{lock(current)return(current.CurrentTime,current.TotalTime);});if(stamp!=generation||disposed)return;Elapsed=times.CurrentTime.ToString(@"m\:ss");Total=times.TotalTime.ToString(@"m\:ss");TimeLabel=Elapsed+" / "+Total;Position=times.TotalTime.TotalSeconds>0?times.CurrentTime.TotalSeconds/times.TotalTime.TotalSeconds:0;
            if(Environment.TickCount64-lastSaved>=3000){lastSaved=Environment.TickCount64;SaveQueue();}
        }catch(Exception ex){if(stamp==generation&&!disposed)LogFailure("playback-position",ex);}finally{sampling=false;}
    }
    public Task SeekAsync(double fraction){if(reader is null||Busy)return Task.CompletedTask;return Run(async ct=>{var current=reader;if(current is null)return;bool wasPlaying=output?.PlaybackState==PlaybackState.Playing;var device=output;await Task.Run(()=>{device?.Pause();lock(current)current.CurrentTime=TimeSpan.FromSeconds(current.TotalTime.TotalSeconds*Math.Clamp(fraction,0,1));if(wasPlaying)device?.Play();},ct);Position=Math.Clamp(fraction,0,1);SaveQueue();});}
    public void Seek(double fraction)=>_=SeekAsync(fraction);
    async Task StopAsync(){
        generation++;pendingEnd=null;pendingPlaybackError=null;var lifetime=playback;var device=output;var current=reader;var remote=remoteStream;var temp=temporary;
        playback=null;output=null;gain=null;reader=null;remoteStream=null;temporary=null;lifetime?.Cancel();
        await Task.Run(()=>{try{device?.Dispose();}finally{try{current?.Dispose();}finally{try{remote?.Dispose();}finally{lifetime?.Dispose();if(temp is not null)try{File.Delete(temp);}catch(IOException){}}}}});
        NowPlaying="Nothing playing";NowArtist="";Artwork=null;DurationSeconds=0;PlayLabel="Play";Position=0;TimeLabel="0:00 / 0:00";Elapsed="0:00";Total="0:00";
    }
    public async Task ShutdownAsync(){
        if(disposed)return;disposed=true;timer.Stop();operation?.Cancel();var pending=idle?.Task;if(pending is not null)await pending;
        try{SaveQueue();SavePreferences();}finally{try{await StopAsync();}finally{drive.Dispose();oauth.Dispose();}}
    }
    public void Dispose(){if(!disposed){timer.Stop();operation?.Cancel();playback?.Cancel();}}
}
