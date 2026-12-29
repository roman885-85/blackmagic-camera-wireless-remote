# Windows-версія BMPCC Control: тека з "BMPCC Control.exe" і власним Java, з файлів, підготовлених на Mac
# (./gradlew winInput -Ptarget=windows і JDK для Windows у desktop/build/win/jdk.zip). Запуск у Windows:
#   powershell -ExecutionPolicy Bypass -File \\Mac\Home\...\clients\app\tools\win-package.ps1
# Результат: desktop/build/win/BMPCC-Control-<версія>-windows-x64.zip (на Mac).
$ErrorActionPreference = 'Stop'
$ver = '2.2.19'
$src = (Resolve-Path "$PSScriptRoot\..\desktop").ProviderPath
$w = 'C:\bmpcc-build'
New-Item -ItemType Directory -Force $w | Out-Null
if (-not (Test-Path "$w\jdk\bin\jpackage.exe")) {
  Copy-Item "$src\build\win\jdk.zip" "$w\jdk.zip" -Force
  Remove-Item "$w\jdk-x", "$w\jdk" -Recurse -Force -ErrorAction SilentlyContinue
  Expand-Archive "$w\jdk.zip" "$w\jdk-x" -Force
  Move-Item (Get-ChildItem "$w\jdk-x" | Select-Object -First 1).FullName "$w\jdk"
}
Remove-Item "$w\input", "$w\rt", "$w\out" -Recurse -Force -ErrorAction SilentlyContinue
Copy-Item "$src\build\win\input" "$w\input" -Recurse
Copy-Item "$src\icons\icon.ico" "$w\icon.ico" -Force
& "$w\jdk\bin\jlink.exe" --add-modules java.base,java.desktop,java.logging,java.prefs,jdk.unsupported `
  --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output "$w\rt"
if ($LASTEXITCODE -ne 0) { throw "jlink failed" }
$jar = (Get-ChildItem "$w\input\bmpcc-control-desktop*.jar" | Select-Object -First 1).Name
& "$w\jdk\bin\jpackage.exe" --type app-image --name 'BMPCC Control' --input "$w\input" --main-jar $jar `
  --main-class ua.bmpcc.control.desktop.MainKt --runtime-image "$w\rt" --icon "$w\icon.ico" `
  --app-version $ver --vendor 'BMPCC Bridge' --description 'Blackmagic camera control via BMPCC Bridge' `
  --java-options '-Dfile.encoding=UTF-8' --dest "$w\out"
if ($LASTEXITCODE -ne 0) { throw "jpackage failed" }
$zip = "$w\BMPCC-Control-$ver-windows-x64.zip"
Remove-Item $zip -Force -ErrorAction SilentlyContinue
Compress-Archive "$w\out\BMPCC Control" $zip
Copy-Item $zip "$src\build\win\" -Force
"exe: $(Test-Path "$w\out\BMPCC Control\BMPCC Control.exe")"
"zip: {0:N1} MB" -f ((Get-Item $zip).Length / 1MB)
