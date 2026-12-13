using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
namespace Xurify.Installer;
public partial class App:Application
{
    protected override void OnStartup(StartupEventArgs e){base.OnStartup(e);bool smoke=e.Args.Length==2&&e.Args[0]=="--smoke";var window=new MainWindow(smoke);MainWindow=window;window.Show();if(smoke)window.Dispatcher.BeginInvoke(new Action(()=>{try{window.UpdateLayout();var bitmap=new RenderTargetBitmap((int)window.ActualWidth,(int)window.ActualHeight,96,96,PixelFormats.Pbgra32);bitmap.Render(window);var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(bitmap));using(var f=File.Create(e.Args[1]))encoder.Save(f);Shutdown(0);}catch{Shutdown(1);}}),System.Windows.Threading.DispatcherPriority.ApplicationIdle);}
}
