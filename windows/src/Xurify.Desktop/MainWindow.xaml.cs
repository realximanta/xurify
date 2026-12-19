using System.ComponentModel;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Threading;
using Xurify.Core;
namespace Xurify.Desktop;
public partial class MainWindow:Window
{
    readonly PlayerViewModel vm;readonly bool smoke;System.Windows.Forms.NotifyIcon? tray;SystemMedia? systemMedia;bool closing,closed,seeking,updatingSeek;
    public MainWindow(PlayerViewModel vm,bool smoke=false){
        InitializeComponent();this.vm=vm;this.smoke=smoke;DataContext=vm;
        SourceInitialized+=(_,_)=>ApplyNativeCaption();
        vm.PropertyChanged+=(_,e)=>{
            if(e.PropertyName==nameof(PlayerViewModel.Screen)){
                if(SystemParameters.ClientAreaAnimation)ContentSurface.BeginAnimation(OpacityProperty,new System.Windows.Media.Animation.DoubleAnimation(.86,1,TimeSpan.FromMilliseconds(140)));
                if(vm.Screen=="search")QueueSearchFocus();
            }
            if(e.PropertyName==nameof(PlayerViewModel.Position)&&!seeking){updatingSeek=true;try{SeekSlider.Value=vm.Position;}finally{updatingSeek=false;}}
        };SeekSlider.Value=vm.Position;
        if(!smoke)Loaded+=(_,_)=>{if(vm.Connected&&!vm.HasRoot)vm.BrowseCommand.Execute(null);};
        if(!smoke){LoadBounds();SourceInitialized+=(_,_)=>{if(PresentationSource.FromVisual(this) is HwndSource source){source.AddHook(WindowMessage);try{systemMedia=new SystemMedia(source.Handle,vm,Dispatcher);}catch(System.Runtime.InteropServices.COMException){vm.Status="System media session unavailable; player controls remain usable.";}}};CreateTray();}
        StateChanged+=(_,_)=>{if(!smoke&&WindowState==WindowState.Minimized&&vm.MinimizeToTray)Hide();};
        Closing+=CloseAsync;Closed+=(_,_)=>{try{systemMedia?.Dispose();}catch(System.Runtime.InteropServices.COMException){}tray?.Dispose();vm.Dispose();};
    }
    void LoadBounds(){
        try{var g=AtomicJson.Read<WindowGeometry>(Path.Combine(vm.DataDirectory,"window.json"));if(g is null)return;
            var area=SystemParameters.WorkArea;if(!double.IsFinite(g.Width)||!double.IsFinite(g.Height)||!double.IsFinite(g.Left)||!double.IsFinite(g.Top))return;
            Width=Math.Clamp(g.Width,MinWidth,Math.Max(MinWidth,area.Width));Height=Math.Clamp(g.Height,MinHeight,Math.Max(MinHeight,area.Height));Left=Math.Clamp(g.Left,area.Left,Math.Max(area.Left,area.Right-Width));Top=Math.Clamp(g.Top,area.Top,Math.Max(area.Top,area.Bottom-Height));if(g.Maximized)WindowState=WindowState.Maximized;
        }catch(IOException){}catch(System.Text.Json.JsonException){}
    }
    void SaveBounds(){var b=RestoreBoundsRect();AtomicJson.Write(Path.Combine(vm.DataDirectory,"window.json"),new WindowGeometry(b.Left,b.Top,b.Width,b.Height,WindowState==WindowState.Maximized));}
    Rect RestoreBoundsRect()=>WindowState==WindowState.Normal?new Rect(Left,Top,ActualWidth,ActualHeight):RestoreBounds;
    void CreateTray(){
        var menu=new System.Windows.Forms.ContextMenuStrip();
        menu.Items.Add("Open Xurify",null,(_,_)=>Dispatcher.Invoke(ShowFromTray));
        menu.Items.Add("Play / pause",null,(_,_)=>Dispatcher.Invoke(()=>vm.ToggleCommand.Execute(null)));
        menu.Items.Add("Next",null,(_,_)=>Dispatcher.Invoke(()=>vm.NextCommand.Execute(null)));
        menu.Items.Add("Exit",null,(_,_)=>Dispatcher.Invoke(Close));
        tray=new System.Windows.Forms.NotifyIcon{Icon=System.Drawing.Icon.ExtractAssociatedIcon(Environment.ProcessPath!) ?? throw new InvalidOperationException("Xurify application icon missing."),Text="Xurify",ContextMenuStrip=menu,Visible=true};tray.DoubleClick+=(_,_)=>Dispatcher.Invoke(ShowFromTray);
    }
    void ShowFromTray(){Show();WindowState=WindowState.Normal;Activate();}
    async void CloseAsync(object? sender,CancelEventArgs e){if(closed||smoke)return;e.Cancel=true;if(closing)return;closing=true;try{SaveBounds();await vm.ShutdownAsync();}catch{MessageBox.Show("Some local state could not be saved. Existing data has not intentionally been removed.","Xurify");}finally{closed=true;Close();}}
    IntPtr WindowMessage(IntPtr hwnd,int msg,IntPtr wParam,IntPtr lParam,ref bool handled){
        if(msg==0x0319){int command=(int)((lParam.ToInt64()>>16)&0x0fff);switch(command){case 11:vm.NextCommand.Execute(null);break;case 12:vm.PreviousCommand.Execute(null);break;case 14:vm.ToggleCommand.Execute(null);break;default:return IntPtr.Zero;}handled=true;return new IntPtr(1);}return IntPtr.Zero;
    }
    [System.Runtime.InteropServices.DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr hwnd,int attribute,ref int value,int size);
    void ApplyNativeCaption(){if(SystemParameters.HighContrast)return;int dark=1;var handle=new WindowInteropHelper(this).Handle;if(DwmSetWindowAttribute(handle,20,ref dark,4)!=0)_=DwmSetWindowAttribute(handle,19,ref dark,4);}
    void QueueSearchFocus(){
        // Screen visibility is data-bound; wait for layout before directing keyboard input.
        _=Dispatcher.InvokeAsync(()=>{
            if(vm.Screen=="search"&&IsActive&&LibrarySearchBox.IsVisible&&LibrarySearchBox.Focus())
                LibrarySearchBox.SelectAll();
        }, DispatcherPriority.Loaded);
    }
    void FocusLibrarySearch(){
        if(vm.Busy)return;
        // Navigating again clears Search. A second Ctrl+F should select, not erase, the query.
        if(vm.Screen=="search")QueueSearchFocus();
        else vm.NavigateCommand.Execute("search");
    }
    void PlayerKeyboard(object sender,KeyEventArgs e){
        if(HandlePlayerShortcut(e.Key,Keyboard.Modifiers))e.Handled=true;
    }
    internal bool HandlePlayerShortcut(Key key,ModifierKeys modifiers){
        if(modifiers!=ModifierKeys.Control)return false;
        switch(key){
            case Key.Space:vm.ToggleCommand.Execute(null);return true;
            case Key.F:FocusLibrarySearch();return true;
            case Key.H:vm.NavigateCommand.Execute("home");return true;
            default:return false;
        }
    }
    void OpenRow(object sender,MouseButtonEventArgs e){if(e.OriginalSource is DependencyObject d&&FindAncestor<Button>(d) is not null)return;if(vm.OpenCommand.CanExecute(null))vm.OpenCommand.Execute(null);}
    static T? FindAncestor<T>(DependencyObject? obj) where T:DependencyObject{while(obj is not null){if(obj is T t)return t;obj=obj is System.Windows.Media.Visual?System.Windows.Media.VisualTreeHelper.GetParent(obj):LogicalTreeHelper.GetParent(obj);}return null;}
    void OpenRowKey(object sender,KeyEventArgs e){if(e.Key==Key.Enter){e.Handled=true;vm.OpenCommand.Execute(null);}}
    void CardOpen(object sender,RoutedEventArgs e){if(sender is FrameworkElement element&&element.DataContext is Row row){if(vm.Screen=="home")vm.OpenHomeCollection(row);else{vm.Selected=row;vm.OpenCommand.Execute(null);}}}
    void RowMenu(object sender,RoutedEventArgs e){
        if(sender is not Button button||button.DataContext is not Row row)return;
        vm.Selected=row;var menu=new ContextMenu{Background=new System.Windows.Media.SolidColorBrush(System.Windows.Media.Color.FromRgb(30,30,30)),Foreground=System.Windows.Media.Brushes.White,PlacementTarget=button};
        void Add(string text,System.Windows.Input.ICommand command,string? parameter=null){menu.Items.Add(new MenuItem{Header=text,Command=command,CommandParameter=parameter,Foreground=System.Windows.Media.Brushes.White});}
        if(row.Track is not null){Add("Play",vm.PlayCommand);Add("Add to queue",vm.AddQueueCommand);Add("Toggle favourite",vm.FavouriteCommand);Add("Add to playlist",vm.AddPlaylistCommand);if(row.Track.LocalPath is null){Add("Download",vm.DownloadCommand);Add("Remove download",vm.RemoveDownloadCommand);}if(vm.Screen=="queue"){Add("Move up",vm.MoveQueueCommand,"up");Add("Move down",vm.MoveQueueCommand,"down");Add("Remove from queue",vm.RemoveQueueCommand);}if(vm.Screen=="playlist"){Add("Move up",vm.MovePlaylistCommand,"up");Add("Move down",vm.MovePlaylistCommand,"down");Add("Remove from playlist",vm.RemovePlaylistTrackCommand);}}
        else{Add("Open",vm.OpenCommand);if(row.Playlist is not null){Add("Rename",vm.RenamePlaylistCommand);Add("Delete",vm.DeletePlaylistCommand);}}
        menu.IsOpen=true;
    }
    void OpenDiagnostics(object sender,RoutedEventArgs e)=>System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(vm.DataDirectory){UseShellExecute=true});
    void OpenWebsite(object sender,RoutedEventArgs e)=>System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo("https://xurify.ximanta.xyz/"){UseShellExecute=true});
    void SeekStart(object sender,MouseButtonEventArgs e)=>seeking=true;
    void SeekMouse(object sender,MouseButtonEventArgs e){seeking=false;vm.Seek(((Slider)sender).Value);}
    void SeekCaptureLost(object sender,MouseEventArgs e){if(seeking&&Mouse.LeftButton==MouseButtonState.Released){seeking=false;vm.Seek(((Slider)sender).Value);}}
    void SeekChanged(object sender,RoutedPropertyChangedEventArgs<double> e){if(vm is null||seeking||updatingSeek||!vm.HasPlayback||Math.Abs(e.NewValue-vm.Position)<.002)return;vm.Seek(e.NewValue);}
    async void ImportDrop(object sender,DragEventArgs e){if(e.Data.GetData(DataFormats.FileDrop) is string[] files)await vm.ImportPathsAsync(files);}
}
