# Lists your Dispatcharr channels (Xtream output) with their group, so duplicates can be merged.
# Asks for your TerryTV login; nothing is saved and the password is never printed.
param([string]$Server = 'http://192.168.1.3:9191', [string]$Filter = '')
$user = Read-Host 'TerryTV username'
$sec = Read-Host 'TerryTV password' -AsSecureString
$pass = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
trap { Write-Host ("ERROR: " + ($_.Exception.Message -replace [regex]::Escape($pass), '***')); exit 1 }
$base = "$Server/player_api.php?username=$([uri]::EscapeDataString($user))&password=$([uri]::EscapeDataString($pass))"
$cats = @{}; Invoke-RestMethod "$base&action=get_live_categories" | % { $_ } | % { $cats["$($_.category_id)"] = $_.category_name }
$rows = Invoke-RestMethod "$base&action=get_live_streams" -TimeoutSec 120 | % { $_ } |
  ? { $Filter -eq '' -or $_.name -like "*$Filter*" } |
  % { [pscustomobject]@{ Num = $_.num; Name = $_.name; Group = $cats["$($_.category_id)"] } }
$out = Join-Path $PSScriptRoot 'channels.txt'
$rows | Sort-Object Name | Format-Table -AutoSize | Out-String -Width 300 | Set-Content -Encoding UTF8 $out
Write-Host "$(@($rows).Count) channels written to $out"
