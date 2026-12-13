using System.ComponentModel;
using System.Windows.Threading;
using Windows.Media;
namespace Xurify.Desktop;
// Windows SDK projection, not a second playback engine.
internal sealed class SystemMedia:IDisposable
{
    readonly PlayerViewModel vm;readonly Dispatcher dispatcher;readonly SystemMediaTransportControls controls;
    public SystemMedia(IntPtr hwnd,PlayerViewModel vm,Dispatcher dispatcher){
        this.vm=vm;this.dispatcher=dispatcher;
        controls=SystemMediaTransportControlsInterop.GetForWindow(hwnd);
        controls.IsPlayEnabled=true;controls.IsPauseEnabled=true;controls.IsNextEnabled=true;controls.IsPreviousEnabled=true;controls.IsEnabled=false;
        controls.ButtonPressed+=Pressed;controls.PlaybackPositionChangeRequested+=Seek;vm.PropertyChanged+=Changed;Update();
    }
    void Pressed(SystemMediaTransportControls sender,SystemMediaTransportControlsButtonPressedEventArgs e)=>dispatcher.BeginInvoke(new Action(()=>{
        switch(e.Button){case SystemMediaTransportControlsButton.Play:if(vm.PlayLabel=="Play")vm.ToggleCommand.Execute(null);break;
        case SystemMediaTransportControlsButton.Pause:if(vm.PlayLabel=="Pause")vm.ToggleCommand.Execute(null);break;
        case SystemMediaTransportControlsButton.Next:vm.NextCommand.Execute(null);break;
        case SystemMediaTransportControlsButton.Previous:vm.PreviousCommand.Execute(null);break;}
    }));
    void Seek(SystemMediaTransportControls sender,PlaybackPositionChangeRequestedEventArgs e)=>dispatcher.BeginInvoke(new Action(()=>{if(vm.DurationSeconds>0)vm.Seek(e.RequestedPlaybackPosition.TotalSeconds/vm.DurationSeconds);}));
    void Changed(object? sender,PropertyChangedEventArgs e){if(e.PropertyName is nameof(vm.NowPlaying) or nameof(vm.NowArtist) or nameof(vm.PlayLabel) or nameof(vm.Position) or nameof(vm.DurationSeconds))Update();}
    void Update(){
        try{
            controls.IsEnabled=vm.HasPlayback;
            controls.PlaybackStatus=!vm.HasPlayback?MediaPlaybackStatus.Stopped:vm.PlayLabel=="Pause"?MediaPlaybackStatus.Playing:MediaPlaybackStatus.Paused;
            if(!vm.HasPlayback)return;
            var display=controls.DisplayUpdater;display.Type=MediaPlaybackType.Music;display.MusicProperties.Title=vm.NowPlaying;display.MusicProperties.Artist=vm.NowArtist;display.Update();
            if(vm.DurationSeconds>0){var duration=TimeSpan.FromSeconds(vm.DurationSeconds);controls.UpdateTimelineProperties(new SystemMediaTransportControlsTimelineProperties{StartTime=TimeSpan.Zero,MinSeekTime=TimeSpan.Zero,EndTime=duration,MaxSeekTime=duration,Position=TimeSpan.FromSeconds(Math.Clamp(vm.Position,0,1)*vm.DurationSeconds)});}
        }catch(System.Runtime.InteropServices.COMException){/* system shell unavailable; ordinary player remains active */}
    }
    public void Dispose(){vm.PropertyChanged-=Changed;controls.ButtonPressed-=Pressed;controls.PlaybackPositionChangeRequested-=Seek;controls.IsEnabled=false;}
}
