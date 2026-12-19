using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Windows;
using System.Windows.Automation.Peers;
using System.Windows.Automation.Provider;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using NAudio.Wave;
using Xurify.Core;
namespace Xurify.Desktop;

// Invoked only by the explicit --experience-smoke command. All content and HTTP responses are synthetic.
// The production application always uses WaveOutEvent and the real Google endpoints.
internal static class ExperienceSmoke{
    static IEnumerable<DependencyObject> Visuals(DependencyObject root){
        yield return root;for(int i=0;i<VisualTreeHelper.GetChildrenCount(root);i++)foreach(var child in Visuals(VisualTreeHelper.GetChild(root,i)))yield return child;
    }
    static Button ButtonFor(Window w,string label)=>Visuals(w).OfType<Button>().First(b=>b.IsVisible&&(b.Content as string==label||System.Windows.Automation.AutomationProperties.GetName(b)==label));
    static void Click(Button b){if(!b.IsEnabled)throw new InvalidOperationException("Expected enabled control.");var peer=new ButtonAutomationPeer(b);((IInvokeProvider)peer.GetPattern(PatternInterface.Invoke)!).Invoke();}
    static async Task Until(Func<bool> predicate,string stage){for(int i=0;i<300;i++){if(predicate())return;await Task.Delay(40);}throw new InvalidOperationException("UI timeout: "+stage);}
    static async Task Settled(PlayerViewModel vm){await Task.Delay(100);await Until(()=>!vm.Busy,"operation");}
    static async Task Capture(Window w,string path){
        await w.Dispatcher.InvokeAsync(()=>{},System.Windows.Threading.DispatcherPriority.ApplicationIdle);w.UpdateLayout();
        var image=new RenderTargetBitmap((int)Math.Ceiling(w.ActualWidth),(int)Math.Ceiling(w.ActualHeight),96,96,PixelFormats.Pbgra32);image.Render(w);
        var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(image));using var file=File.Create(path);encoder.Save(file);
    }
    static async Task Navigate(MainWindow w,PlayerViewModel vm,string view){
        Click(Visuals(w).OfType<Button>().First(b=>b.IsVisible&&b.CommandParameter as string==view&&b.Command==vm.NavigateCommand));await Until(()=>vm.Screen==view,view);
    }
    static void Require(bool value,string stage){if(!value)throw new InvalidOperationException("Acceptance assertion: "+stage);}
    public static async Task Run(string output){
        Directory.CreateDirectory(output);string root=Path.Combine(Path.GetTempPath(),"Xurify-experience-"+Guid.NewGuid().ToString("N"));Directory.CreateDirectory(root);
        MainWindow? window=null;PlayerViewModel? vm=null;
        try{
            vm=new PlayerViewModel(Path.Combine(root,"empty"),true,false,null,null,null);window=new MainWindow(vm,true);Application.Current.MainWindow=window;window.Show();
            await Capture(window,Path.Combine(output,"onboarding.png"));await vm.ShutdownAsync();window.Close();window=null;vm=null;
            string data=Path.Combine(root,"connected");Directory.CreateDirectory(data);
            var account=new Account(Identity.Hash("synthetic-permission"),"Synthetic Google fixture (not a live account)");
            File.WriteAllBytes(Path.Combine(data,"grant.dpapi"),ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(new SavedGrant("synthetic-refresh",account)),null,DataProtectionScope.CurrentUser));
            var fixture=new SyntheticDrive();
            bool physicalDevice=WaveOut.DeviceCount>0;var probes=new List<SampleOutput>();
            Func<IWavePlayer>? factory=physicalDevice?null:()=>{var probe=new SampleOutput();probes.Add(probe);return probe;};
            vm=new PlayerViewModel(data,true,true,new SyntheticOAuth(),fixture,factory);
            window=new MainWindow(vm,true);Application.Current.MainWindow=window;window.Show();await Capture(window,Path.Combine(output,"connected.png"));
            // Browse through actual WPF controls and select a nested folder. No live Google requests.
            Click(ButtonFor(window,"Choose music folder"));
            await Until(()=>Application.Current.Windows.OfType<FolderPicker>().Any(w=>w.IsVisible),"folder picker");
            var picker=Application.Current.Windows.OfType<FolderPicker>().Single(w=>w.IsVisible);
            await Until(()=>ButtonFor(picker,"Use this folder").IsEnabled,"root folders");
            var list=Visuals(picker).OfType<ListBox>().Single();Require(list.Items.Count==1,"root folder listing");
            list.SelectedIndex=0;Click(ButtonFor(picker,"Open selected folder"));
            await Until(()=>ButtonFor(picker,"Use this folder").IsEnabled&&list.Items.Count==1&&list.Items[0] is Folder f&&f.Id=="fixture-album","nested folder listing");
            await Capture(picker,Path.Combine(output,"folder-selector.png"));Click(ButtonFor(picker,"Use this folder"));
            await Settled(vm);Require(vm.Screen=="all"&&vm.Rows.Count==3,"recursive sync");
            await Capture(window,Path.Combine(output,"all-songs.png"));
            // Exercise the same shortcut dispatcher as the real KeyDown handler; no injected OS keys.
            window.Activate();
            Require(!window.HandlePlayerShortcut(Key.F,ModifierKeys.None)&&vm.Screen=="all","plain F must not navigate");
            Require(window.HandlePlayerShortcut(Key.F,ModifierKeys.Control)&&vm.Screen=="search","Ctrl+F navigates to Search");
            await window.Dispatcher.InvokeAsync(()=>{},System.Windows.Threading.DispatcherPriority.ApplicationIdle);
            var searchBox=window.LibrarySearchBox;
            Require(searchBox.IsVisible,"search field is visible");
            bool activeSearchWindow=window.IsActive;
            if(activeSearchWindow)Require(searchBox.IsKeyboardFocused,"Ctrl+F focuses the search field");
            searchBox.SetCurrentValue(TextBox.TextProperty,"Morning");
            Require(vm.Search=="Morning"&&vm.Heading=="Search Google Drive"&&vm.Rows.Count==1&&vm.Rows[0].Track?.Id=="track-1","typed query searches only the Drive library");
            searchBox.Select(2,0);
            Require(window.HandlePlayerShortcut(Key.F,ModifierKeys.Control),"second Ctrl+F is handled");
            await window.Dispatcher.InvokeAsync(()=>{},System.Windows.Threading.DispatcherPriority.ApplicationIdle);
            Require(vm.Search=="Morning","second Ctrl+F preserves query");
            activeSearchWindow=activeSearchWindow&&window.IsActive;
            if(activeSearchWindow)Require(searchBox.IsKeyboardFocused&&searchBox.SelectedText=="Morning","second Ctrl+F selects the query");
            await Navigate(window,vm,"all");
            // Real VM queue/decoder/output pipeline. A sample-consuming output is used only on a runner without a WaveOut device.
            Click(ButtonFor(window,"Play all"));await Settled(vm);Require(vm.HasPlayback&&vm.IsActuallyPlaying&&vm.DurationSeconds>10,"start cloud playback");
            string first=vm.PlayingTrackId!;Require(fixture.RangeRequests>0,"authenticated media ranges");
            await Task.Delay(400);if(!physicalDevice){Require(probes.Sum(p=>p.BytesRead)>0&&probes.Last().NonzeroSamples>0,"decoded nonzero samples consumed");vm.Volume=0;await Task.Delay(250);var probe=probes.Last();long before=probe.NonzeroSamples,readBefore=probe.BytesRead;await Task.Delay(400);Require(probe.BytesRead>readBefore&&probe.NonzeroSamples==before,"software mute produces silence");vm.Volume=.8;await Task.Delay(250);}
            Click(ButtonFor(window,"Pause"));await Settled(vm);Require(!vm.IsActuallyPlaying&&vm.PlayLabel=="Play","pause");
            var seek=window.SeekSlider;var seekPeer=new SliderAutomationPeer(seek);((IRangeValueProvider)seekPeer.GetPattern(PatternInterface.RangeValue)!).SetValue(.45);await Settled(vm);Require(Math.Abs(vm.Position-.45)<.08,"seek via slider automation");
            Click(ButtonFor(window,"Play"));await Settled(vm);Require(vm.IsActuallyPlaying,"resume");
            Click(ButtonFor(window,"Next"));await Settled(vm);Require(vm.PlayingTrackId!=first&&vm.IsActuallyPlaying,"skip");
            Click(ButtonFor(window,"Previous"));await Settled(vm);Require(vm.PlayingTrackId==first&&vm.IsActuallyPlaying,"previous");
            await Task.Delay(350);vm.Status=physicalDevice?"Synthetic Drive fixture • real WaveOut device opened":"Synthetic Drive fixture • test sample output (no physical audio device)";
            await Capture(window,Path.Combine(output,"active-playback.png"));
            vm.Selected=vm.Rows.First(x=>x.Track?.Id==first);await vm.DownloadCommand.ExecuteAsync(null);Require(vm.Status.Contains("completed"),"offline download");
            vm.Selected=vm.Rows.First(x=>x.Track?.Id==first);int priorGeneration=vm.PlaybackGeneration,priorRanges=fixture.RangeRequests;
            fixture.BlockNetwork=true;await vm.PlayCommand.ExecuteAsync(null);Require(vm.IsActuallyPlaying&&vm.PlayingTrackId==first&&vm.PlaybackGeneration>priorGeneration&&fixture.RangeRequests==priorRanges&&vm.Status=="Playing","offline file reopened without network");fixture.BlockNetwork=false;
            await Navigate(window,vm,"albums");await Capture(window,Path.Combine(output,"albums.png"));
            await Navigate(window,vm,"all");vm.CreateSmokeCollection();await Navigate(window,vm,"playlists");
            vm.Selected=vm.Rows.First();await vm.OpenCommand.ExecuteAsync(null);Require(vm.Screen=="playlist"&&vm.Rows.Count==2,"playlist detail");await Capture(window,Path.Combine(output,"playlist-detail.png"));
            await Navigate(window,vm,"home");await Capture(window,Path.Combine(output,"home.png"));
            await Navigate(window,vm,"settings");await Capture(window,Path.Combine(output,"settings.png"));
            string imported=Path.Combine(data,"Imported synthetic.wav");fixture.CopyLocalFixture(imported);await vm.ImportPathsAsync([imported]);Require(vm.Screen=="local"&&vm.Rows.Count==5,"local import");Click(ButtonFor(window,"Play all"));await Settled(vm);Require(vm.IsActuallyPlaying&&vm.Rows.Any(x=>x.Track?.Id==vm.PlayingTrackId),"local playback");
            window.WindowState=WindowState.Maximized;await Task.Delay(300);await Capture(window,Path.Combine(output,"maximized.png"));
            window.WindowState=WindowState.Normal;window.Width=800;window.Height=560;await Task.Delay(200);await Capture(window,Path.Combine(output,"compact.png"));
            // Reopen from disk with fresh services and no seed, decoder, token or in-memory queue.
            // An isolated WPF window/VM restart in one process; not a reboot or a live-account test.
            await vm.ShutdownAsync();window.Close();window=null;vm=null;
            var offlineAuth=new UnavailableNetwork();var offlineDrive=new UnavailableNetwork();
            vm=new PlayerViewModel(data,true,false,offlineAuth,offlineDrive,factory);
            window=new MainWindow(vm,true);Application.Current.MainWindow=window;window.Show();
            Require(vm.Connected&&vm.HasRoot&&!vm.HasPlayback,"persisted fixture account and folder, no autoplay");
            // Previous session ended on its local queue; restart must restore the Drive account's queue.
            Require(vm.PlayingTrackId==first,"restored selected account queue, not the last local queue");
            await vm.ToggleCommand.ExecuteAsync(null);
            Require(vm.IsActuallyPlaying&&vm.PlayingTrackId==first&&vm.DurationSeconds>10,"restored download plays offline");
            await Navigate(window,vm,"downloads");
            Require(vm.Rows.Count==1&&vm.Rows[0].Track?.Id==first,"only the downloaded fixture is listed");
            await Navigate(window,vm,"local");
            Require(window.HandlePlayerShortcut(Key.F,ModifierKeys.Control)&&vm.Heading=="Search local music","search keeps local scope with a connected account");
            window.LibrarySearchBox.SetCurrentValue(TextBox.TextProperty,"Imported synthetic");
            Require(vm.Rows.Count==1&&vm.Rows[0].Track?.LocalPath==imported,"local search returns the imported file");
            await Navigate(window,vm,"local");
            vm.Selected=vm.Rows.Single(x=>x.Track?.LocalPath==imported);
            string localId=vm.Selected.Track!.Id;
            await vm.PlayCommand.ExecuteAsync(null);
            Require(vm.IsActuallyPlaying&&vm.PlayingTrackId==localId&&localId!=first&&vm.DurationSeconds>10,"imported local file plays after restart");
            vm.ShuffleCommand.Execute(null);
            await vm.NextCommand.ExecuteAsync(null);string? shuffled=vm.PlayingTrackId;
            Require(vm.IsActuallyPlaying&&shuffled is not null&&shuffled!=localId,"shuffle advances to a different track");
            await vm.PreviousCommand.ExecuteAsync(null);
            Require(vm.IsActuallyPlaying&&vm.PlayingTrackId==localId,"shuffle Previous retraces actual playback");
            await vm.NextCommand.ExecuteAsync(null);
            Require(vm.IsActuallyPlaying&&vm.PlayingTrackId==shuffled,"shuffle Next follows the same trail");

            // Flip one byte of our temporary downloaded WAV, preserving its length and sidecar.
            // Play from All Songs (not only Downloads) so a network fallback would be observable.
            await Navigate(window,vm,"all");
            vm.Selected=vm.Rows.Single(x=>x.Track?.Id==first);
            string? cached=await new OfflineStore(Path.Combine(data,"downloads")).Verify(account.Key,vm.Selected.Track!,CancellationToken.None);
            if(cached is null)throw new InvalidOperationException("Missing synthetic offline fixture.");
            using(var file=File.Open(cached,FileMode.Open,FileAccess.ReadWrite,FileShare.None)){
                file.Position=file.Length-1;int last=file.ReadByte();file.Position=file.Length-1;file.WriteByte((byte)(last^0xff));
            }
            await vm.PlayCommand.ExecuteAsync(null);
            Require(!vm.HasPlayback&&vm.Status.Contains("Download again",StringComparison.OrdinalIgnoreCase),"damaged download gives actionable error");
            Require(offlineAuth.Attempts==0&&offlineDrive.Attempts==0,"offline restore, local playback and damaged download never requested network");
            File.WriteAllText(Path.Combine(output,"experience-results.json"),JsonSerializer.Serialize(new{account="synthetic DPAPI grant; no live OAuth",folderSelection="passed",searchShortcut="shared WPF handler: navigation, filtering and retained query",searchKeyboardFocus=activeSearchWindow?"field focus and selection passed":"not verified; no active foreground window",recursiveSync="passed",authenticatedRanges=fixture.RangeRequests,cloudPlayback="passed",pause="passed",seek="passed",resume="passed",skip="passed",previous="passed",offlinePlayback="passed",offlineRestore="fresh window and services, account queue, downloaded and imported tracks; no live account",offlineOAuthRequests=offlineAuth.Attempts,offlineDriveRequests=offlineDrive.Attempts,damagedDownload="stopped with repair guidance and no network",shuffleHistory="Previous and Next retraced played IDs",localImport="passed",localPlayback="passed",playlist="passed",output=physicalDevice?"WaveOutEvent opened on hosted runner; audibility unverified":"sample-consuming CI-only output; no WaveOut device",decodedSampleBytes=probes.Sum(p=>p.BytesRead),softwareMute=physicalDevice?"requires audible owner verification":"passed sample silence check",taskbarPositions="physical Windows acceptance required"},new JsonSerializerOptions{WriteIndented=true}));
        }finally{if(vm is not null)await vm.ShutdownAsync();window?.Close();try{Directory.Delete(root,true);}catch(IOException){}}
    }
    sealed class UnavailableNetwork:HttpMessageHandler{
        int attempts;
        internal int Attempts=>Volatile.Read(ref attempts);
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken ct){
            Interlocked.Increment(ref attempts);throw new HttpRequestException("Network disabled in restart fixture.");
        }
    }
    sealed class SyntheticOAuth:HttpMessageHandler{
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken ct)=>Task.FromResult(Json(request.RequestUri!.Host=="oauth2.googleapis.com"?new{access_token="synthetic-access",expires_in=3600}: (object)new{user=new{permissionId="synthetic-permission",emailAddress="fixture@example.invalid"}}));
    }
    static HttpResponseMessage Json(object value)=>new(HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(value),Encoding.UTF8,"application/json")};
    sealed class SyntheticDrive:HttpMessageHandler{
        readonly byte[] audio;public int RangeRequests;public bool BlockNetwork;
        public void CopyLocalFixture(string path)=>File.WriteAllBytes(path,audio);
        const string FolderMime="application/vnd.google-apps.folder";
        public SyntheticDrive(){using var memory=new MemoryStream();using(var writer=new WaveFileWriter(new NAudio.Utils.IgnoreDisposeStream(memory),new WaveFormat(44100,16,1))){byte[] one=new byte[88200];for(int i=0;i<44100;i++){short sample=(short)(Math.Sin(i*2*Math.PI*440/44100)*2500);one[i*2]=(byte)sample;one[i*2+1]=(byte)(sample>>8);}for(int j=0;j<18;j++)writer.Write(one,0,one.Length);}audio=memory.ToArray();}
        object FolderItem(string id,string name)=>new{id,name,mimeType=FolderMime,trashed=false};
        object TrackItem(string id,string name)=>new{id,name,mimeType="audio/wav",size=audio.Length.ToString(),version="1",capabilities=new{canDownload=true}};
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken ct){
            ct.ThrowIfCancellationRequested();if(BlockNetwork)throw new HttpRequestException("Synthetic offline mode.");
            if(request.Headers.Authorization?.Parameter!="synthetic-access")return Task.FromResult(new HttpResponseMessage(HttpStatusCode.Unauthorized));
            var uri=request.RequestUri!;string query=Uri.UnescapeDataString(uri.Query),id=uri.AbsolutePath.Split('/').Last();
            if(query.Contains("alt=media")){
                var range=request.Headers.Range!.Ranges.Single();long start=range.From!.Value,end=range.To!.Value;Interlocked.Increment(ref RangeRequests);
                var response=new HttpResponseMessage(HttpStatusCode.PartialContent){Content=new ByteArrayContent(audio.AsSpan((int)start,(int)(end-start+1)).ToArray())};response.Content.Headers.ContentRange=new ContentRangeHeaderValue(start,end,audio.Length);return Task.FromResult(response);
            }
            if(query.Contains("version,size,trashed"))return Task.FromResult(Json(new{version="1",size=audio.Length.ToString(),trashed=false}));
            if(id=="files"){
                object[] files=query.Contains("'fixture-root'")?[FolderItem("fixture-music","Synthetic music")]:query.Contains("'fixture-music'")?[TrackItem("track-1","01 Morning Tone.wav"),FolderItem("fixture-album","Synthetic album")]:query.Contains("'fixture-album'")?[TrackItem("track-2","02 সুৰ.wav"),TrackItem("track-3","03 संगीत.wav")]:[];
                // Folder browser filters track records, recursive scan uses the same listing.
                return Task.FromResult(Json(new{files,incompleteSearch=false}));
            }
            return Task.FromResult(Json(id=="root"||id=="fixture-root"?FolderItem("fixture-root","My Drive"):id=="fixture-music"?FolderItem(id,"Synthetic music"):FolderItem(id,"Synthetic album")));
        }
    }
    sealed class SampleOutput:IWavePlayer{
        IWaveProvider? provider;readonly CancellationTokenSource lifetime=new();Task? worker;volatile PlaybackState state;long bytes,nonzero;
        public long BytesRead=>Interlocked.Read(ref bytes);public long NonzeroSamples=>Interlocked.Read(ref nonzero);public float Volume{get=>throw new InvalidOperationException("Hardware volume access is prohibited in this fixture.");set=>throw new InvalidOperationException("Hardware volume access is prohibited in this fixture.");}public PlaybackState PlaybackState=>state;public WaveFormat OutputWaveFormat=>provider!.WaveFormat;
        public event EventHandler<StoppedEventArgs>? PlaybackStopped;
        public void Init(IWaveProvider p){provider=p;}
        public void Play(){state=PlaybackState.Playing;worker??=Task.Run(Consume);}
        public void Pause(){state=PlaybackState.Paused;}
        public void Stop(){state=PlaybackState.Stopped;}
        async Task Consume(){try{var buffer=new byte[8192];while(!lifetime.IsCancellationRequested){if(state==PlaybackState.Playing){int n;lock(provider!)n=provider!.Read(buffer,0,buffer.Length);if(n==0){state=PlaybackState.Stopped;PlaybackStopped?.Invoke(this,new StoppedEventArgs());}else{Interlocked.Add(ref bytes,n);int count=0;for(int i=0;i+1<n;i+=2)if(buffer[i]!=0||buffer[i+1]!=0)count++;Interlocked.Add(ref nonzero,count);}}await Task.Delay(80,lifetime.Token);}}catch(OperationCanceledException){}catch(Exception ex){state=PlaybackState.Stopped;PlaybackStopped?.Invoke(this,new StoppedEventArgs(ex));}}
        public void Dispose(){lifetime.Cancel();try{worker?.GetAwaiter().GetResult();}finally{lifetime.Dispose();}}
    }
}
