using System.ComponentModel;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using Xurify.Core;
namespace Xurify.Desktop;
public partial class MainWindow:Window
{
    readonly PlayerViewModel vm;readonly bool smoke;System.Windows.Forms.NotifyIcon? tray;SystemMedia? systemMedia;bool closing,closed;
    public MainWindow(PlayerViewModel vm,bool smoke=false){
        InitializeComponent();this.vm=vm;this.smoke=smoke;DataContext=vm;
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
        tray=new System.Windows.Forms.NotifyIcon{Icon=System.Drawing.SystemIcons.Application,Text="Xurify",ContextMenuStrip=menu,Visible=true};tray.DoubleClick+=(_,_)=>Dispatcher.Invoke(ShowFromTray);
    }
    void ShowFromTray(){Show();WindowState=WindowState.Normal;Activate();}
    async void CloseAsync(object? sender,CancelEventArgs e){if(closed||smoke)return;e.Cancel=true;if(closing)return;closing=true;try{SaveBounds();await vm.ShutdownAsync();}catch{MessageBox.Show("Some local state could not be saved. Existing data has not intentionally been removed.","Xurify");}finally{closed=true;Close();}}
    IntPtr WindowMessage(IntPtr hwnd,int msg,IntPtr wParam,IntPtr lParam,ref bool handled){
        if(msg==0x0319){int command=(int)((lParam.ToInt64()>>16)&0x0fff);switch(command){case 11:vm.NextCommand.Execute(null);break;case 12:vm.PreviousCommand.Execute(null);break;case 14:vm.ToggleCommand.Execute(null);break;default:return IntPtr.Zero;}handled=true;return new IntPtr(1);}return IntPtr.Zero;
    }
    void MinimizeWindow(object sender,RoutedEventArgs e)=>WindowState=WindowState.Minimized;
    void MaximizeWindow(object sender,RoutedEventArgs e)=>WindowState=WindowState==WindowState.Maximized?WindowState.Normal:WindowState.Maximized;
    void CloseWindow(object sender,RoutedEventArgs e)=>Close();
    void OpenRow(object sender,MouseButtonEventArgs e){if(vm.OpenCommand.CanExecute(null))vm.OpenCommand.Execute(null);}
    void SeekMouse(object sender,MouseButtonEventArgs e)=>vm.Seek(((Slider)sender).Value);
    void SeekKey(object sender,KeyEventArgs e)=>vm.Seek(((Slider)sender).Value);
    void ImportDrop(object sender,DragEventArgs e){if(e.Data.GetData(DataFormats.FileDrop) is string[] files)vm.ImportPaths(files);}
}
