using System.Globalization;
using System.IO;
using System.Windows;
using System.Windows.Data;
using System.Windows.Media.Imaging;
namespace Xurify.Desktop;
public sealed class ArtworkConverter:IValueConverter{
    public object? Convert(object value,Type targetType,object parameter,CultureInfo culture){
        try{var bytes=value is Row row?row.Art??row.ArtLoader?.Invoke():value as byte[];if(bytes is null||bytes.Length==0||bytes.Length>8*1024*1024)return null;using var stream=new MemoryStream(bytes);var image=new BitmapImage();image.BeginInit();image.CacheOption=BitmapCacheOption.OnLoad;image.DecodePixelWidth=256;image.StreamSource=stream;image.EndInit();image.Freeze();return image;}catch(Exception ex) when(ex is IOException or Microsoft.Data.Sqlite.SqliteException or NotSupportedException or ArgumentException or System.Runtime.InteropServices.COMException){return null;}
    }
    public object ConvertBack(object value,Type targetType,object parameter,CultureInfo culture)=>DependencyProperty.UnsetValue;
}
