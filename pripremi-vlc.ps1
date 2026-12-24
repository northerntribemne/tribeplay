# Puni vlc-runtime\windows\vlc fajlovima iz instaliranog VLC-a (64-bit). VLC se ne čuva u repozitoriju.
# Provjereno sa verzijom 3.0.23: https://www.videolan.org/vlc/
param([string]$Vlc = "$env:ProgramFiles\VideoLAN\VLC", [string]$Dest = '')
$ErrorActionPreference = 'Stop'
if (-not $Dest) { $Dest = Join-Path $PSScriptRoot 'vlc-runtime\windows\vlc' }
if (-not (Test-Path (Join-Path $Vlc 'libvlc.dll'))) { throw "Nema VLC-a u $Vlc. Instaliraj 64-bitni VLC ili zadaj putanju: -Vlc <folder>" }
if (Test-Path $Dest) { throw "Folder već postoji: $Dest. Skloni ga ako praviš novi." }
New-Item -ItemType Directory -Force (Join-Path $Dest 'plugins') | Out-Null
'libvlc.dll', 'libvlccore.dll', 'COPYING.txt', 'README.txt' | ForEach-Object { Copy-Item (Join-Path $Vlc $_) $Dest }
# plejeru ne trebaju VLC-ov prozor, snimanje, emitovanje ni vizuelizacije
$skip = 'access_output', 'control', 'gui', 'lua', 'meta_engine', 'mux', 'services_discovery', 'stream_out', 'video_splitter', 'visualization'
Get-ChildItem (Join-Path $Vlc 'plugins') | Where-Object { $_.Name -notin $skip } | Copy-Item -Destination (Join-Path $Dest 'plugins') -Recurse
Write-Host ("VLC {0} spreman: {1}" -f (Get-Item (Join-Path $Dest 'libvlc.dll')).VersionInfo.FileVersion, $Dest) -ForegroundColor Green
