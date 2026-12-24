# Pravi TribePlaySetup-<verzija>.exe od izgrađene desktop aplikacije (gradlew :desktop:createDistributable).
# Bez dodatnih alata: zip + IExpress (dio Windowsa) + install.ps1.
param([string]$Version = '')
$ErrorActionPreference = 'Stop'
$root  = Split-Path -Parent $PSScriptRoot
$app   = Join-Path $root 'desktop\build\compose\binaries\main\app\TribePlay'
if (-not $Version) { $Version = (Select-String -Path (Join-Path $root 'gradle.properties') -Pattern '^tribeplay\.version=(.+)$').Matches[0].Groups[1].Value.Trim() }
$here  = $PSScriptRoot
$work  = Join-Path $here '_build'
$out   = Join-Path $here "TribePlaySetup-$Version.exe"
if (-not (Test-Path (Join-Path $app 'TribePlay.exe'))) { throw "Nema izgrađene aplikacije: $app" }

if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory $work | Out-Null
Write-Host 'Pakujem aplikaciju u zip…'
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory($app, (Join-Path $work 'TribePlay.zip'), 'Optimal', $false)
Copy-Item (Join-Path $here 'install.ps1'), (Join-Path $here 'uninstall.ps1') $work
Set-Content (Join-Path $work 'version.txt') $Version -Encoding ASCII
Set-Content (Join-Path $work 'install.cmd') '@powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0install.ps1"' -Encoding ASCII

# IExpress ne podnosi razmake u putanjama → privremeno slovo diska za radni folder
$drv = ('T','U','V','W','X','Y','Q','R' | Where-Object { -not (Test-Path "$($_):\") } | Select-Object -First 1) + ':'
subst $drv $work
$files = 'TribePlay.zip', 'install.ps1', 'uninstall.ps1', 'version.txt', 'install.cmd'
$sed = @"
[Version]
Class=IEXPRESS
SEDVersion=3
[Options]
PackagePurpose=InstallApp
ShowInstallProgramWindow=1
HideExtractAnimation=0
UseLongFileName=1
InsideCompressed=0
CAB_FixedSize=0
CAB_ResvCodeSigning=0
RebootMode=N
InstallPrompt=%InstallPrompt%
DisplayLicense=%DisplayLicense%
FinishMessage=%FinishMessage%
TargetName=%TargetName%
FriendlyName=%FriendlyName%
AppLaunched=%AppLaunched%
PostInstallCmd=%PostInstallCmd%
AdminQuietInstCmd=%AdminQuietInstCmd%
UserQuietInstCmd=%UserQuietInstCmd%
SourceFiles=SourceFiles
[Strings]
InstallPrompt=
DisplayLicense=
FinishMessage=
TargetName=$drv\TribePlaySetup.exe
FriendlyName=Tribe Play $Version
AppLaunched=cmd.exe /c install.cmd
PostInstallCmd=<None>
AdminQuietInstCmd=
UserQuietInstCmd=
$(($files | ForEach-Object -Begin { $i = 0 } -Process { "FILE$i=`"$_`""; $i++ }) -join "`r`n")
[SourceFiles]
SourceFiles0=$drv\
[SourceFiles0]
$(($files | ForEach-Object -Begin { $i = 0 } -Process { "%FILE$i%="; $i++ }) -join "`r`n")
"@
$sedPath = "$drv\tribeplay.sed"
Set-Content $sedPath $sed -Encoding ASCII
if (Test-Path $out) { Remove-Item $out -Force }
Write-Host 'Pravim instaler (IExpress)…'
# makecab radi u %TEMP% — „ć" u korisničkom imenu ga lomi
New-Item -ItemType Directory -Force "$drv\tmp" | Out-Null
$env:TEMP = "$drv\tmp"; $env:TMP = "$drv\tmp"
$p = Start-Process "$env:WINDIR\System32\iexpress.exe" -ArgumentList '/N', $sedPath -Wait -PassThru
$built = Join-Path $work 'TribePlaySetup.exe'
if (Test-Path $built) { Move-Item $built $out -Force }
subst $drv /D
if (-not (Test-Path $out)) { throw "IExpress nije napravio instaler (kod $($p.ExitCode))" }
Remove-Item $work -Recurse -Force
Write-Host ("Gotovo: $out  ({0:N0} MB)" -f ((Get-Item $out).Length / 1MB)) -ForegroundColor Green

