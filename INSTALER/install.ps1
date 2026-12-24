# Tribe Play — instalacija (pokreće je TribePlaySetup.exe iz privremenog foldera)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms

# prava administratora (Program Files, firewall, „Programi i funkcije")
$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin) {
    # -Wait: IExpress briše privremeni folder čim se ova skripta završi — mora sačekati instalaciju
    try { Start-Process powershell.exe -Verb RunAs -Wait -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`"" }
    catch { [System.Windows.Forms.MessageBox]::Show("Instalacija traži administratorska prava.`n`n$($_.Exception.Message)", 'Tribe Play', 'OK', 'Warning') | Out-Null }
    exit
}

# dnevnik instalacije (za slučaj greške)
$logDir = Join-Path $env:ProgramData 'TribePlay'
New-Item -ItemType Directory -Force $logDir | Out-Null
Start-Transcript -Path (Join-Path $logDir 'instalacija.log') -Append | Out-Null

try {
    $src     = Split-Path -Parent $PSCommandPath
    $zip     = Join-Path $src 'TribePlay.zip'
    $version = (Get-Content (Join-Path $src 'version.txt') -Raw).Trim()
    $dest    = Join-Path $env:ProgramFiles 'Tribe Play'
    $exe     = Join-Path $dest 'TribePlay.exe'
    $host.UI.RawUI.WindowTitle = "Tribe Play $version — instalacija"
    if (-not (Test-Path $zip)) { throw "Nema instalacionih fajlova u $src" }
    Write-Host "Tribe Play $version — instaliram u $dest" -ForegroundColor Yellow

    # 1) ugasi pokrenutu verziju (server drži fajlove)
    Get-Process TribePlay -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep -Milliseconds 800

    # 2) fajlovi aplikacije (podaci su u C:\ProgramData\TribePlay i ostaju)
    if (Test-Path $dest) { Remove-Item $dest -Recurse -Force }
    New-Item -ItemType Directory -Force $dest | Out-Null
    Write-Host 'Raspakujem fajlove…'
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::ExtractToDirectory($zip, $dest)
    Copy-Item (Join-Path $src 'uninstall.ps1') $dest -Force

    # 3) prečice (meni Start + radna površina, za sve korisnike)
    $sh = New-Object -ComObject WScript.Shell
    foreach ($lnkPath in @(
        (Join-Path ([Environment]::GetFolderPath('CommonStartMenu')) 'Programs\Tribe Play.lnk'),
        (Join-Path ([Environment]::GetFolderPath('CommonDesktopDirectory')) 'Tribe Play.lnk'))) {
        $l = $sh.CreateShortcut($lnkPath); $l.TargetPath = $exe; $l.WorkingDirectory = $dest; $l.IconLocation = "$exe,0"
        $l.Description = 'Tribe Play — media server'; $l.Save()
    }

    # 4) firewall: televizori i telefoni moraju da dođu do servera (HTTP 8696, otkrivanje UDP 8697, DLNA)
    Write-Host 'Podešavam firewall…'
    Get-NetFirewallRule -DisplayName 'Tribe Play*' -ErrorAction SilentlyContinue | Remove-NetFirewallRule
    New-NetFirewallRule -DisplayName 'Tribe Play (server)' -Direction Inbound -Program $exe -Action Allow -Profile Any | Out-Null
    New-NetFirewallRule -DisplayName 'Tribe Play (TCP 8696)' -Direction Inbound -Protocol TCP -LocalPort 8696 -Action Allow -Profile Any | Out-Null
    New-NetFirewallRule -DisplayName 'Tribe Play (UDP 8697, 1900)' -Direction Inbound -Protocol UDP -LocalPort 8697,1900 -Action Allow -Profile Any | Out-Null

    # 5) „Programi i funkcije" (deinstalacija)
    $key = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\TribePlay'
    New-Item -Path $key -Force | Out-Null
    $size = [int]((Get-ChildItem $dest -Recurse -File | Measure-Object Length -Sum).Sum / 1KB)
    $props = @{
        DisplayName = 'Tribe Play'; DisplayVersion = $version; Publisher = 'Tribe Play'; DisplayIcon = "$exe,0"
        InstallLocation = $dest; EstimatedSize = $size; NoModify = 1; NoRepair = 1
        UninstallString = "powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$dest\uninstall.ps1`""
    }
    foreach ($k in $props.Keys) {
        $t = if ($props[$k] -is [int]) { 'DWord' } else { 'String' }
        New-ItemProperty -Path $key -Name $k -Value $props[$k] -PropertyType $t -Force | Out-Null
    }

    # 6) pokreni (kao običan korisnik, ne kao administrator)
    Start-Process explorer.exe "`"$exe`""
    [System.Windows.Forms.MessageBox]::Show(
        "Tribe Play $version je instaliran u:`n$dest`n`nOtvara se ikonicom Tribe Play na radnoj površini ili iz menija Start.`nKad zatvoriš prozor, server radi dalje — ikonica je pored sata.`n`nPrvi put: dodaj foldere sa filmovima i TMDB ključ (Podešavanja).",
        'Tribe Play', 'OK', 'Information') | Out-Null
}
catch {
    [System.Windows.Forms.MessageBox]::Show("Instalacija nije uspjela:`n`n$($_.Exception.Message)`n`nDnevnik: C:\ProgramData\TribePlay\instalacija.log", 'Tribe Play', 'OK', 'Error') | Out-Null
    Stop-Transcript | Out-Null
    exit 1
}
Stop-Transcript | Out-Null
