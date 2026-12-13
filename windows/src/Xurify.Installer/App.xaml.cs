using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
namespace Xurify.Installer;
public partial class App:Application
{
    protected override void OnStartup(StartupEventArgs e){base.OnStartup(e);
        if((e.Args.Length==2||e.Args.Length==3)&&e.Args[0]=="--verify-signed"){
            try{using var stream=typeof(App).Assembly.GetManifestResourceStream("Xurify.Publisher.cer")??throw new InvalidOperationException();using var memory=new MemoryStream();stream.CopyTo(memory);using var cert=System.Security.Cryptography.X509Certificates.X509CertificateLoader.LoadCertificate(memory.ToArray());Xurify.Core.Authenticode.Verify(e.Args[1],cert,message=>{if(e.Args.Length==3)File.AppendAllText(e.Args[2],message+Environment.NewLine);});Shutdown(0);}catch(System.Security.Cryptography.CryptographicException ex){if(e.Args.Length==3)File.AppendAllText(e.Args[2],ex.Message+Environment.NewLine);Shutdown(24);}catch{if(e.Args.Length==3)File.AppendAllText(e.Args[2],"Native verifier failed unexpectedly."+Environment.NewLine);Shutdown(24);}return;
        }
        if(e.Args.Length==3&&e.Args[0]=="--check-install"){
            try{Xurify.Core.InstallGuard.Check(Version.Parse(e.Args[1]),int.Parse(e.Args[2]));Shutdown(0);}catch{Shutdown(23);}return;
        }
        bool smoke=e.Args.Length==2&&e.Args[0]=="--smoke";var window=new MainWindow(smoke);MainWindow=window;window.Show();if(smoke)window.Dispatcher.BeginInvoke(new Action(()=>{try{window.UpdateLayout();var bitmap=new RenderTargetBitmap((int)window.ActualWidth,(int)window.ActualHeight,96,96,PixelFormats.Pbgra32);bitmap.Render(window);var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(bitmap));using(var f=File.Create(e.Args[1]))encoder.Save(f);Shutdown(0);}catch{Shutdown(1);}}),System.Windows.Threading.DispatcherPriority.ApplicationIdle);}
}
