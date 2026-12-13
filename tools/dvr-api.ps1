# Reads Dispatcharr's own API description (DVR parts) and your current recordings, for TerryTV's recording feature.
# Asks for your Dispatcharr WEB login (the one for the Dispatcharr page). Nothing is saved; the password is never printed.
param([string]$Server = 'http://192.168.1.3:9191')
$user = Read-Host 'Dispatcharr web username'
$sec = Read-Host 'Dispatcharr web password' -AsSecureString
$pass = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
trap { Write-Host ("ERROR: " + ($_.Exception.Message -replace [regex]::Escape($pass), '***')); exit 1 }
$tok = Invoke-RestMethod "$Server/api/accounts/token/" -Method Post -ContentType 'application/json' -Body (@{ username = $user; password = $pass } | ConvertTo-Json)
$h = @{ Authorization = "Bearer $($tok.access)" }
Write-Host 'Signed in.'
$schema = $null
foreach ($u in "$Server/api/schema/?format=json", "$Server/api/swagger/?format=openapi", "$Server/api/schema/") {
  try { $schema = Invoke-RestMethod $u -Headers $h -TimeoutSec 60; if ($schema.paths) { Write-Host "API description from $u"; break } } catch { }
}
if ($schema -and $schema.paths) {
  $keep = [ordered]@{}
  foreach ($p in $schema.paths.PSObject.Properties) { if ($p.Name -match 'record|series-rule|dvr|catchup|accounts/token|api-key') { $keep[$p.Name] = $p.Value } }
  $out = [ordered]@{ paths = $keep; schemas = ($schema.components.schemas.PSObject.Properties | ? { $_.Name -match 'Record|Series|Rule|DVR|Recurring' } | % { @{ $_.Name = $_.Value } }) }
  $out | ConvertTo-Json -Depth 30 | Set-Content -Encoding UTF8 (Join-Path $PSScriptRoot 'dvr-api.json')
  Write-Host "$($keep.Count) DVR endpoints written to tools\dvr-api.json"
} else { Write-Host 'Could not read the API description.' }
$rec = Invoke-RestMethod "$Server/api/channels/recordings/" -Headers $h -TimeoutSec 60
($rec | ConvertTo-Json -Depth 20) -replace [regex]::Escape($pass), '***' | Set-Content -Encoding UTF8 (Join-Path $PSScriptRoot 'recordings.json')
Write-Host 'Current recordings written to tools\recordings.json'
