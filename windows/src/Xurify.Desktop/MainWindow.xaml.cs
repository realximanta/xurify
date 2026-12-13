using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
namespace Xurify.Desktop;
public partial class MainWindow:Window
{
    readonly PlayerViewModel vm;
    public MainWindow(PlayerViewModel vm){InitializeComponent();this.vm=vm;DataContext=vm;Closed+=(_,_)=>vm.Dispose();}
    void MinimizeWindow(object sender,RoutedEventArgs e)=>WindowState=WindowState.Minimized;
    void MaximizeWindow(object sender,RoutedEventArgs e)=>WindowState=WindowState==WindowState.Maximized?WindowState.Normal:WindowState.Maximized;
    void CloseWindow(object sender,RoutedEventArgs e)=>Close();
    void OpenRow(object sender,MouseButtonEventArgs e){if(vm.OpenCommand.CanExecute(null))vm.OpenCommand.Execute(null);else if(vm.PlayCommand.CanExecute(null))vm.PlayCommand.Execute(null);}
    void SeekMouse(object sender,MouseButtonEventArgs e)=>vm.Seek(((Slider)sender).Value);
    void SeekKey(object sender,KeyEventArgs e)=>vm.Seek(((Slider)sender).Value);
    void ImportDrop(object sender,DragEventArgs e){if(e.Data.GetData(DataFormats.FileDrop) is string[] files)vm.ImportPaths(files);}
}
