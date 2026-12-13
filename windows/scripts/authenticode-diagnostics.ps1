# Public signature status only; never print certificate objects, environment variables or private data.
function Write-AuthenticodeDiagnostics([string]$Path) {
  try {
    $signature=Get-AuthenticodeSignature -LiteralPath $Path -ErrorAction Stop
    Write-Host ("PowerShell Authenticode Status={0}; StatusMessage={1}" -f $signature.Status, ($signature.StatusMessage -replace '[\r\n]+',' '))
  } catch {
    Write-Warning 'PowerShell signature diagnostic unavailable; native verifier remains mandatory.'
  }
}
