$ErrorActionPreference='Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$dir=Join-Path (Get-Location) 'out/fixtures'
New-Item -ItemType Directory -Force $dir | Out-Null
if(-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)){
  if($env:GITHUB_ACTIONS -ne 'true'){throw 'Install ffmpeg to generate synthetic audio verification fixtures'}
  & choco install ffmpeg --version=9.0.2 -y --no-progress
  if($LASTEXITCODE -ne 0){throw 'Pinned ffmpeg test dependency installation failed'}
  $env:Path="$env:ChocolateyInstall\bin;$env:Path"
}
if(-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)){throw 'ffmpeg unavailable after installation'}
& ffmpeg -version | Select-Object -First 1
foreach($item in @(@('wav','pcm_s16le'),@('mp3','libmp3lame'),@('m4a','aac'),@('aac','aac'),@('flac','flac'),@('ogg','libvorbis'))){
  $extension=$item[0];$codec=$item[1]
  & ffmpeg -nostdin -hide_banner -loglevel error -y -f lavfi -i 'sine=frequency=440:duration=3:sample_rate=44100' -c:a $codec -metadata 'title=Synthetic tone' -metadata 'artist=Xurify test fixture' "$dir/tone.$extension"
  if($LASTEXITCODE -ne 0 -or -not (Test-Path "$dir/tone.$extension")){throw "Synthetic audio fixture generation failed: $extension"}
}
$env:XURIFY_AUDIO_FIXTURES=$dir
$env:XURIFY_CODEC_REPORT=Join-Path (Get-Location) 'out/evidence/codec-results.json'
New-Item -ItemType Directory -Force (Split-Path $env:XURIFY_CODEC_REPORT) | Out-Null
