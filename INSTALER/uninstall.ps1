# Tribe Play — deinstalacija (iz „Programi i funkcije")
Add-Type -AssemblyName System.Windows.Forms
$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin) {
    Start-Process powershell.exe -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`""
    exit
}
$dest = Join-Path $env:ProgramFiles 'Tribe Play'
$data = Join-Path $env:ProgramData 'TribePlay'

$ok = [System.Windows.Forms.MessageBox]::Show('Ukloniti Tribe Play sa ovog računara?', 'Tribe Play', 'YesNo', 'Question')
if ($ok -ne 'Yes') { exit }
$wipe = [System.Windows.Forms.MessageBox]::Show(
    "Obrisati i podatke (biblioteka, plakati, napredak gledanja)?`n`nFilmovi na disku se NE diraju.`n`nNe = podaci ostaju za ponovnu instalaciju.",
    'Tribe Play', 'YesNo', 'Question')

Get-Process TribePlay -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 800
Remove-Item (Join-Path ([Environment]::GetFolderPath('CommonStartMenu')) 'Programs\Tribe Play.lnk') -Force -ErrorAction SilentlyContinue
Remove-Item (Join-Path ([Environment]::GetFolderPath('CommonDesktopDirectory')) 'Tribe Play.lnk') -Force -ErrorAction SilentlyContinue
Get-NetFirewallRule -DisplayName 'Tribe Play*' -ErrorAction SilentlyContinue | Remove-NetFirewallRule
Remove-Item 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\TribePlay' -Recurse -Force -ErrorAction SilentlyContinue
Remove-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run' -Name 'TribePlay' -ErrorAction SilentlyContinue
if ($wipe -eq 'Yes') { Remove-Item $data -Recurse -Force -ErrorAction SilentlyContinue }
# folder programa se briše poslije izlaska (ova skripta je u njemu)
Start-Process cmd.exe -ArgumentList "/c timeout /t 2 >nul & rmdir /s /q `"$dest`"" -WindowStyle Hidden
[System.Windows.Forms.MessageBox]::Show('Tribe Play je uklonjen.', 'Tribe Play', 'OK', 'Information') | Out-Null
