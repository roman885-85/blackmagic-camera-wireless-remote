# Перевірка Windows-версії: запускає BMPCC Control.exe з адресою моста на $Seconds секунд, потім закриває.
param([string]$HostAddr = 'bmpcc.local', [int]$Seconds = 40)
$exe = 'C:\bmpcc-build\out\BMPCC Control\BMPCC Control.exe'
$p = Start-Process -FilePath $exe -ArgumentList @("--host=$HostAddr") -PassThru
Start-Sleep -Seconds $Seconds
"alive: $(-not $p.HasExited)"
if (-not $p.HasExited) { $p.CloseMainWindow() | Out-Null; Start-Sleep 3; if (-not $p.HasExited) { $p.Kill() } }
'closed'
