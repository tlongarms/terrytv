# Reads the field codes of the TerryTV problems form and saves them to tools\problem-ids.properties.
$form = '1FAIpQLSeoaewyTQcmBLAAYNnHazgKw-7aEa7XE9_nADXnp8L_cTrMPA'
$html = (Invoke-WebRequest "https://docs.google.com/forms/d/e/$form/viewform" -UseBasicParsing).Content
$out = @("form=$form")
foreach ($q in 'Device', 'Version', 'Title', 'Error', 'Servers', 'Model') {
  $m = [regex]::Match($html, '\[\d+,"' + $q + '",(?:null|"[^"]*"),\d+,\[\[(\d+),')
  if ($m.Success) { $out += "$q=entry.$($m.Groups[1].Value)"; Write-Host "$q -> entry.$($m.Groups[1].Value)" }
  else { Write-Host "$q -> NOT FOUND" }
}
$out | Set-Content -Encoding UTF8 (Join-Path $PSScriptRoot 'problem-ids.properties')
