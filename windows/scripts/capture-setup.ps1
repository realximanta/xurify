param([Parameter(Mandatory=$true)][string]$Setup,[Parameter(Mandatory=$true)][string]$Destination)
$ErrorActionPreference='Stop'
$process=$null;$captured=$false;$reason='Hosted interactive wizard capture unavailable'
try{
  Add-Type -AssemblyName System.Drawing
  Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class XurifyWindowCapture{
 [StructLayout(LayoutKind.Sequential)]public struct RECT{public int Left,Top,Right,Bottom;}
 [DllImport("user32.dll")]public static extern bool GetWindowRect(IntPtr hwnd,out RECT rect);
 [DllImport("user32.dll")]public static extern bool PrintWindow(IntPtr hwnd,IntPtr hdc,uint flags);
}
'@
  $process=Start-Process $Setup -ArgumentList @('/NORESTART','/SP-') -PassThru
  for($i=0;$i -lt 40;$i++){
    Start-Sleep -Milliseconds 250
    $process.Refresh()
    if($process.HasExited){break}
    if($process.MainWindowHandle -ne [IntPtr]::Zero){break}
  }
  if(-not $process.HasExited -and $process.MainWindowHandle -ne [IntPtr]::Zero){
    $rect=New-Object XurifyWindowCapture+RECT
    if([XurifyWindowCapture]::GetWindowRect($process.MainWindowHandle,[ref]$rect)){
      $w=$rect.Right-$rect.Left;$h=$rect.Bottom-$rect.Top
      if($w -ge 300 -and $h -ge 200 -and $w -lt 3000 -and $h -lt 3000){
        $bitmap=[System.Drawing.Bitmap]::new($w,$h)
        try{
          $graphics=[System.Drawing.Graphics]::FromImage($bitmap)
          try{$dc=$graphics.GetHdc();try{$ok=[XurifyWindowCapture]::PrintWindow($process.MainWindowHandle,$dc,2)}finally{$graphics.ReleaseHdc($dc)}}finally{$graphics.Dispose()}
          $colors=[System.Collections.Generic.HashSet[int]]::new()
          for($y=0;$y -lt $h;$y+=10){for($x=0;$x -lt $w;$x+=10){$null=$colors.Add($bitmap.GetPixel($x,$y).ToArgb())}}
          if($ok -and $colors.Count -gt 15){$bitmap.Save($Destination,[System.Drawing.Imaging.ImageFormat]::Png);$captured=$true;$reason='Actual native HWND captured; owner visual review still required'}
        }finally{$bitmap.Dispose()}
      }
    }
  }
}catch{$reason='Hosted wizard capture failed: '+$_.Exception.GetType().Name}
finally{
  if($process -and -not $process.HasExited){$null=$process.CloseMainWindow();if(-not $process.WaitForExit(1500)){Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue}}
  @{captured=$captured;detail=$reason}|ConvertTo-Json|Set-Content (Join-Path (Split-Path $Destination) 'direct-setup-result.json')
  Write-Host $reason
}
