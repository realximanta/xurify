using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using Xurify.Core;
namespace Xurify.Desktop;
public sealed class FolderPicker:Window{
    readonly Drive drive;readonly string account;readonly CancellationTokenSource lifetime;readonly List<Folder> trail=[];
    readonly TextBlock crumb=new(){FontSize=16},status=new(){Foreground=System.Windows.Media.Brushes.LightGray,TextWrapping=TextWrapping.Wrap};
    readonly ListBox list=new(){DisplayMemberPath="Name"};readonly Button use=new(){Content="Use this folder"},back=new(){Content="Back"},retry=new(){Content="Retry"};
    bool loading;public Folder? Chosen{get;private set;}
    public FolderPicker(Drive drive,string account,Folder root,CancellationToken ct){
        this.drive=drive;this.account=account;lifetime=CancellationTokenSource.CreateLinkedTokenSource(ct);trail.Add(root);
        Title="Choose your music folder";Width=620;Height=480;MinWidth=440;MinHeight=340;WindowStartupLocation=WindowStartupLocation.CenterOwner;Background=System.Windows.Media.Brushes.Black;Foreground=System.Windows.Media.Brushes.White;
        var panel=new DockPanel{Margin=new Thickness(24)};Content=panel;
        var top=new StackPanel();DockPanel.SetDock(top,Dock.Top);panel.Children.Add(top);
        top.Children.Add(new TextBlock{Text="Choose your music folder",FontSize=25,FontWeight=FontWeights.SemiBold});top.Children.Add(new TextBlock{Text="Xurify scans this folder and all its subfolders. Nothing on Drive is modified.",Margin=new Thickness(0,8,0,12)});top.Children.Add(crumb);
        var bottom=new StackPanel();DockPanel.SetDock(bottom,Dock.Bottom);panel.Children.Add(bottom);bottom.Children.Add(status);
        var buttons=new WrapPanel{HorizontalAlignment=HorizontalAlignment.Right};bottom.Children.Add(buttons);buttons.Children.Add(back);buttons.Children.Add(retry);var open=new Button{Content="Open selected folder"};buttons.Children.Add(open);open.Click+=async (_,_)=>await Open();var cancel=new Button{Content="Cancel",IsCancel=true};buttons.Children.Add(cancel);buttons.Children.Add(use);use.Background=new System.Windows.Media.SolidColorBrush(System.Windows.Media.Color.FromRgb(163,230,53));use.Foreground=System.Windows.Media.Brushes.Black;
        panel.Children.Add(list);list.MouseDoubleClick+=async (_,_)=>await Open();list.KeyDown+=async (_,e)=>{if(e.Key==Key.Enter){e.Handled=true;await Open();}};
        back.Click+=async (_,_)=>{if(!loading&&trail.Count>1){trail.RemoveAt(trail.Count-1);await Load();}};retry.Click+=async (_,_)=>await Load();use.Click+=(_,_)=>{Chosen=trail[^1];DialogResult=true;};
        Loaded+=async (_,_)=>await Load();Closed+=(_,_)=>lifetime.Cancel();
    }
    async Task Open(){if(loading||list.SelectedItem is not Folder f)return;trail.Add(f);await Load();}
    async Task Load(){if(loading)return;loading=true;list.ItemsSource=null;use.IsEnabled=false;back.IsEnabled=false;retry.IsEnabled=false;crumb.Text=string.Join("  /  ",trail.Select(f=>f.Name));status.Text="Loading folders…";
        try{var children=await drive.Folders(account,trail[^1].Id,lifetime.Token);list.ItemsSource=children;status.Text=children.Count==0?"No subfolders. You can still select this folder.":children.Count+" folders • Double-click or press Enter to open.";use.IsEnabled=true;}
        catch(OperationCanceledException){status.Text="Cancelled.";}catch(Exception ex){status.Text=$"Could not load folders ({ex.GetType().Name}). Retry or go back.";}
        finally{loading=false;back.IsEnabled=trail.Count>1;retry.IsEnabled=true;}
    }
}
