# Looks for other versions of a show in the family catalogue, and what format each episode is in.
# Uses the login in preset.properties; never prints it.
param([string[]]$Names = @('Nocturne', 'MobLand'))
$p = @{}; Get-Content (Join-Path $PSScriptRoot '..\preset.properties') | ? { $_ -match '^\s*([^#=]+)=(.*)$' } | % { $p[$matches[1].Trim()] = $matches[2].Trim() }
$base = "$($p.server.TrimEnd('/'))/player_api.php?username=$([uri]::EscapeDataString($p.user))&password=$([uri]::EscapeDataString($p.pass))"
trap { Write-Host ("ERROR: " + ($_.Exception.Message -replace [regex]::Escape($p.pass), '***')); exit 1 }
$cats = @{}; Invoke-RestMethod "$base&action=get_series_categories" | % { $_ } | % { $cats["$($_.category_id)"] = $_.category_name }
$all = Invoke-RestMethod "$base&action=get_series" -TimeoutSec 180 | % { $_ }
foreach ($n in $Names) {
  Write-Host "`n=== $n ==="
  $hits = $all | ? { $_.name -like "*$n*" }
  if (-not $hits) { Write-Host "  no series found"; continue }
  foreach ($s in $hits) {
    Write-Host ("  [{0}] {1}   (category: {2})" -f $s.series_id, $s.name, $cats["$($s.category_id)"])
    $info = Invoke-RestMethod "$base&action=get_series_info&series_id=$($s.series_id)" -TimeoutSec 60
    $eps = $info.episodes.PSObject.Properties | % { $_.Value } | % { $_ } | select -First 3
    foreach ($e in $eps) {
      $v = $e.info.video
      Write-Host ("      S{0}E{1} {2}: .{3}  {4} {5}x{6} {7}" -f $e.season, $e.episode_num, $e.title, $e.container_extension, $v.codec_name, $v.width, $v.height, $v.profile)
    }
  }
}
# Films with the same names
$films = Invoke-RestMethod "$base&action=get_vod_streams" -TimeoutSec 180 | % { $_ }
foreach ($n in $Names) { $films | ? { $_.name -like "*$n*" } | % { Write-Host ("  film: {0}" -f $_.name) } }
