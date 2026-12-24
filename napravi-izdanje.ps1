# Pravi sve fajlove za GitHub izdanje u _izdanje\<verzija>. Verzija je u gradle.properties (tribeplay.version).
# Ako korisničko ime ima slova van engleske abecede, prije pokretanja postavi GRADLE_USER_HOME na folder bez njih.
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$v = (Select-String -Path (Join-Path $root 'gradle.properties') -Pattern '^tribeplay\.version=(.+)$').Matches[0].Groups[1].Value.Trim()
if (-not (Test-Path (Join-Path $root 'vlc-runtime\windows\vlc\libvlc.dll'))) { throw 'Prvo pokreni pripremi-vlc.ps1' }

Push-Location $root
try {
    & .\gradlew.bat :core:test :tv:assembleRelease :phone:assembleRelease :desktop:createDistributable :viewer:packageExe
    if ($LASTEXITCODE -ne 0) { throw "Gradle nije uspio (kod $LASTEXITCODE)" }
} finally { Pop-Location }
& (Join-Path $root 'INSTALER\napravi-instaler.ps1') -Version $v

$out = Join-Path $root "_izdanje\$v"
New-Item -ItemType Directory -Force $out | Out-Null
$files = [ordered]@{
    "TribePlay-Server-Windows-$v.exe" = "INSTALER\TribePlaySetup-$v.exe"
    "TribePlay-Plejer-Windows-$v.exe" = "viewer\build\compose\binaries\main\exe\TribePlayPlejer-$v.exe"
    "TribePlay-TV-$v.apk"             = 'tv\build\outputs\apk\release\tv-release.apk'
    "TribePlay-Server-Android-$v.apk" = 'phone\build\outputs\apk\release\phone-release.apk'
}
foreach ($n in $files.Keys) { Copy-Item (Join-Path $root $files[$n]) (Join-Path $out $n) -Force }
$sums = foreach ($n in $files.Keys) { '{0}  {1}' -f (Get-FileHash (Join-Path $out $n) -Algorithm SHA256).Hash.ToLower(), $n }
[IO.File]::WriteAllText((Join-Path $out 'SHA256.txt'), (($sums -join "`n") + "`n"))
Get-ChildItem $out | Format-Table Name, @{ n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } } -AutoSize
