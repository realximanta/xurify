using System.Diagnostics;
using System.IO;
using System.Reflection;
using System.Security.Cryptography.X509Certificates;
using System.Windows;
using System.Windows.Controls;
using Microsoft.Data.Sqlite;
using Microsoft.Win32;
using Xurify.Core;
namespace Xurify.Installer;
public partial class MainWindow:Window
{
    readonly ReleaseClient client=new();readonly X509Certificate2? publisher;CancellationTokenSource? operation;bool busy;
    public MainWindow(bool smoke){InitializeComponent();using var cert=Assembly.GetExecutingAssembly().GetManifestResourceStream("Xurify.Publisher.cer");if(cert is not null){using var memory=new MemoryStream();cert.CopyTo(memory);var candidate=X509CertificateLoader.LoadCertificate(memory.ToArray());if(candidate.Thumbprint.Equals(ReleaseSecurity.PublisherThumbprint,StringComparison.OrdinalIgnoreCase))publisher=candidate;else candidate.Dispose();}
        if(smoke){Status.Text="Synthetic UI smoke • no published version or certificate asserted";return;}Loaded+=async (_,_)=>await Refresh();Closing+=(_,e)=>{if(busy){operation?.Cancel();e.Cancel=true;}};Closed+=(_,_)=>{publisher?.Dispose();client.Dispose();};}
    async Task Run(Func<CancellationToken,Task> task){if(busy)return;busy=true;using var ct=new CancellationTokenSource();operation=ct;UpdateButtons();try{await task(ct.Token);}catch(OperationCanceledException){Status.Text="Cancelled.";}catch(Exception){Status.Text="Operation rejected or unavailable. Check internet, verified publisher, package, or installed version and retry.";}finally{operation=null;busy=false;Progress.Value=0;UpdateButtons();}}
    void UpdateButtons(){Versions.IsEnabled=!busy;RetryButton.IsEnabled=!busy;InstallButton.IsEnabled=!busy&&publisher is not null&&Versions.SelectedItem is WindowsRelease;LocalButton.IsEnabled=!busy&&publisher is not null;CancelButton.IsEnabled=busy;}
    Task Refresh()=>Run(async ct=>{Status.Text="Checking official releases…";var items=await client.List(ct);Versions.ItemsSource=items;Versions.SelectedIndex=items.Count>0?0:-1;Status.Text=publisher is null?"Publisher certificate not embedded. Installation is disabled.":items.Count==0?"No compatible stable Windows release is published.":"Choose a version. Older installed-version downgrades are blocked.";});
    async void RefreshClick(object sender,RoutedEventArgs e)=>await Refresh();
    void VersionChanged(object sender,SelectionChangedEventArgs e){if(Versions.SelectedItem is WindowsRelease r){Notes.Text=r.Notes;SizeLabel.Text=(r.Size/1048576.0).ToString("F1")+" MiB • Windows x64";}else{Notes.Text="No compatible Windows release selected.";SizeLabel.Text="";}UpdateButtons();}
    void CancelClick(object sender,RoutedEventArgs e)=>operation?.Cancel();
    static void CheckInstall(ReleaseManifest m){
        if(!Environment.Is64BitOperatingSystem)throw new InvalidOperationException("x64 Windows required.");
        using var k=Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Uninstall\XurifyWindows_is1");
        var existingText=k?.GetValue("DisplayVersion") as string;Version? installed=null;if(existingText is not null&&!Version.TryParse(existingText,out installed))throw new IOException("Cannot identify installed version.");
        int schema=0;string db=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Xurify","Windows","library.db");
        if(File.Exists(db)){using var connection=new SqliteConnection(new SqliteConnectionStringBuilder{DataSource=db,Mode=SqliteOpenMode.ReadOnly}.ToString());connection.Open();using var cmd=connection.CreateCommand();cmd.CommandText="PRAGMA user_version";schema=Convert.ToInt32(cmd.ExecuteScalar());}
        if(!ReleaseSecurity.CanInstall(ReleaseSecurity.VersionOf(m.Tag)!,installed,schema,m.DatabaseSchema))throw new IOException("Unsafe downgrade blocked.");
    }
    async Task Execute(string path,ReleaseManifest manifest,CancellationToken ct){
        CheckInstall(manifest);using var immutable=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);await ReleaseSecurity.VerifyPackage(path,manifest,ct);
        if(MessageBox.Show("Run the verified Xurify setup? It will show its installation options. Existing user data is preserved. Windows may show a self-signed publisher warning.","Verify installation",MessageBoxButton.YesNo)!=MessageBoxResult.Yes){Status.Text="Installation cancelled.";return;}
        ct.ThrowIfCancellationRequested();
        using var process=Process.Start(new ProcessStartInfo(path){UseShellExecute=true})??throw new IOException("Installer failed to start.");
        Status.Text="Setup is running. Finish or cancel in the setup window.";await process.WaitForExitAsync();Status.Text=process.ExitCode==0?"Setup completed. Use the Start menu to open Xurify.":"Setup did not complete.";
    }
    async void InstallClick(object sender,RoutedEventArgs e){if(publisher is null||Versions.SelectedItem is not WindowsRelease r)return;await Run(async ct=>{var dir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Xurify","InstallerTemp",Guid.NewGuid().ToString("N"));Directory.CreateDirectory(dir);try{Status.Text="Verifying signed release manifest…";var m=await client.Manifest(r,publisher,ct);CheckInstall(m);var path=Path.Combine(dir,m.FileName);Status.Text="Downloading verified package…";await client.Download(r,m,path,new Progress<double>(p=>Progress.Value=p),ct);await Execute(path,m,ct);}finally{Directory.Delete(dir,true);}});}
    async void LocalClick(object sender,RoutedEventArgs e){if(publisher is null)return;var dialog=new OpenFileDialog{Filter="Xurify setup|Xurify-Windows-v*-x64-Setup.exe"};if(dialog.ShowDialog()!=true)return;await Run(async ct=>{var name=Path.GetFileName(dialog.FileName);var tag="windows-"+name["Xurify-Windows-".Length..^"-x64-Setup.exe".Length];if(ReleaseSecurity.VersionOf(tag) is null||name!=ReleaseSecurity.Setup(tag))throw new IOException("Invalid setup name.");var dir=Path.GetDirectoryName(dialog.FileName)!;var manifestPath=Path.Combine(dir,ReleaseSecurity.Manifest(tag));var signaturePath=Path.Combine(dir,ReleaseSecurity.Signature(tag));if(new FileInfo(manifestPath).Length>65536||new FileInfo(signaturePath).Length>8192)throw new IOException("Invalid manifest size.");var bytes=await File.ReadAllBytesAsync(manifestPath,ct);var sig=await File.ReadAllBytesAsync(signaturePath,ct);var m=ReleaseSecurity.VerifyManifest(bytes,sig,publisher,tag);var staging=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Xurify","InstallerTemp",Guid.NewGuid().ToString("N"));Directory.CreateDirectory(staging);try{var path=Path.Combine(staging,name);if(new FileInfo(dialog.FileName).Length!=m.Size)throw new IOException("Invalid local package size.");File.Copy(dialog.FileName,path);await Execute(path,m,ct);}finally{Directory.Delete(staging,true);}});}
}
