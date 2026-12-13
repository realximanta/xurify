using System.IO;
using System.Threading;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
namespace Xurify.Desktop;
public partial class App:Application
{
    Mutex? instance;
    protected override void OnStartup(StartupEventArgs e){
        base.OnStartup(e);bool smoke=e.Args.Length==2&&e.Args[0]=="--smoke";
        if(!smoke){instance=new Mutex(true,"Local\\Xurify.Desktop.v1",out bool created);if(!created){Shutdown();return;}}
        string root=smoke?Path.Combine(Path.GetTempPath(),"Xurify-smoke-"+Guid.NewGuid()):Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Xurify","Windows");
        Directory.CreateDirectory(root);
        var window=new MainWindow(new PlayerViewModel(root,smoke),smoke);MainWindow=window;window.Show();
        if(smoke)window.Dispatcher.BeginInvoke(new Action(()=>{try{window.UpdateLayout();var image=new RenderTargetBitmap((int)window.ActualWidth,(int)window.ActualHeight,96,96,PixelFormats.Pbgra32);image.Render(window);var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(image));using(var f=File.Create(e.Args[1]))encoder.Save(f);Shutdown(0);}catch{Shutdown(1);}}),System.Windows.Threading.DispatcherPriority.ApplicationIdle);
    }
    protected override void OnExit(ExitEventArgs e){if(instance is not null){try{instance.ReleaseMutex();}catch(ApplicationException){}instance.Dispose();}base.OnExit(e);}
}
