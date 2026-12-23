# Prepares a TerryTV release for the "TerryTV updates" Google Drive folder (v0.5).
# Build first in Android Studio: Build Variants "debug" (your TerryTV) and "familyPublish"
# (family app with no login inside), each with Build APK(s). Then run:
#   powershell -ExecutionPolicy Bypass -File tools\publish.ps1
# -Notes: optional one line for the update message. -FamilyNotes: a different line for the family
# copies, for releases with features they don't have; left out, they get -Notes.
param([string]$Notes = '', [string]$FamilyNotes = '')
if (-not $FamilyNotes) { $FamilyNotes = $Notes }
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$out = Join-Path $root 'publish'
$idsFile = Join-Path $PSScriptRoot 'drive-ids.properties'
New-Item -ItemType Directory -Force -Path $out | Out-Null

if (-not (Test-Path $idsFile)) {
@"
# Drive file ids of the two APKs in the TerryTV updates folder (from each file's share link:
# https://drive.google.com/file/d/THIS_PART/view). Fill in once after the first upload.
main=
family=
# Provider address the family apps should use. Change it here when the provider moves.
server=http://paulphoenix.uk
"@ | Set-Content -Encoding UTF8 $idsFile
}
$ids = Get-Content $idsFile -Raw | ConvertFrom-StringData

function Read-Build($variant) {
  $dir = Join-Path $root "app\build\outputs\apk\$variant"
  $meta = Get-Content (Join-Path $dir 'output-metadata.json') -Raw | ConvertFrom-Json
  $el = $meta.elements[0]
  return @{ code = [int]$el.versionCode; name = [string]$el.versionName; apk = (Join-Path $dir $el.outputFile); id = $meta.applicationId }
}

$main = Read-Build 'debug'
$fam = Read-Build 'familyPublish'
if ($fam.id -ne 'uk.terry.terrytv.family') { throw "familyPublish build looks wrong ($($fam.id))" }
Copy-Item $main.apk (Join-Path $out 'terrytv.apk') -Force
Copy-Item $fam.apk (Join-Path $out 'terrytv-family.apk') -Force

$json = [ordered]@{
  note = 'TerryTV update and server file. Replace with Manage versions so the link never changes.'
  server = $ids.server
  apps = [ordered]@{
    'uk.terry.terrytv' = [ordered]@{ versionCode = $main.code; versionName = $main.name; apk = $ids.main; notes = $Notes }
    'uk.terry.terrytv.family' = [ordered]@{ versionCode = $fam.code; versionName = $fam.name; apk = $ids.family; notes = $FamilyNotes }
  }
}
$json | ConvertTo-Json -Depth 5 | Set-Content -Encoding UTF8 (Join-Path $out 'terrytv.json')

Write-Host ""
Write-Host "Ready in $out :"
Write-Host "  terrytv.apk         $($main.name) ($($main.code))"
Write-Host "  terrytv-family.apk  $($fam.name) ($($fam.code))"
Write-Host "  terrytv.json"
if (-not $ids.main -or -not $ids.family) {
  Write-Host ""
  Write-Host "FIRST TIME: upload the two APKs to the Drive folder, share each as 'Anyone with the link',"
  Write-Host "put their ids in tools\drive-ids.properties, then run this script again."
} else {
  Write-Host ""
  Write-Host "In Drive, for each of the 3 files: right-click > File information > Manage versions > Upload new version."
  Write-Host "Upload terrytv.json last. TerryTV apps pick the update up within 12 hours, or at once from Settings > Check for updates."
}
Start-Process explorer.exe $out
