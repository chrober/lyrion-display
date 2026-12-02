# Windows PowerShell 5.1 / PowerShell 7
[CmdletBinding()]
param(
    [string]$Adb = 'D:\Android\Sdk\platform-tools\adb.exe',
    [string]$Device = '192.168.1.45:5555',
    [string]$Server = 'http://192.168.1.111:9000',
    [string]$PlayerName = 'Wohnzimmer',
    [string]$PlayerId,
    [string]$Apk,
    [string]$ArtifactUrl,
    [long]$RunId = 46900877078,
    [switch]$Reference,
    [ValidateSet('Standard','Native')][string]$Variant = 'Standard',
    [switch]$SingleRun,
    [ValidateRange(1,60)][int]$Switches = 20,
    [ValidateRange(3,30)][int]$IntervalSeconds = 6,
    [string]$OutputDirectory = (Join-Path $PWD ('firetv-diagnosis-' + (Get-Date -Format yyyyMMdd-HHmmss)))
)
$ErrorActionPreference = 'Stop'
$Package = 'com.chrober.lmsmaterial.nowplaying'
function Rpc([string]$Player, [object[]]$Command) {
    $body = @{id=1;method='slim.request';params=@($Player,$Command)} | ConvertTo-Json -Depth 8 -Compress
    $r = Invoke-RestMethod -Uri "$Server/jsonrpc.js" -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 10
    if ($r.error) { throw ($r.error | ConvertTo-Json -Compress) }
    return $r.result
}
function DeviceCommand {
    & $Adb -s $Device @args
    if ($LASTEXITCODE -ne 0) { throw "ADB command failed: $args" }
}
function Save-Adb([string]$Name,[string[]]$Command) {
    & $Adb -s $Device @Command 2>&1 | Out-File (Join-Path $OutputDirectory $Name) -Encoding utf8
}
function AppPid {
    $p = & $Adb -s $Device shell pidof $Package 2>$null
    return (($p | Out-String).Trim())
}
function Mark([string]$Message) {
    $line = "$(Get-Date -Format o) $Message"
    Write-Host $line
    Add-Content -Path (Join-Path $OutputDirectory 'timeline.txt') -Value $line
}
if (!(Test-Path -LiteralPath $Adb)) { throw "ADB not found: $Adb" }
$players = @( (Rpc '' @('players',0,100)).players_loop )
if (!$PlayerId) {
    $playerMatches = @($players | Where-Object { $_.name -eq $PlayerName })
    if ($playerMatches.Count -ne 1) {
        $players | Select-Object name,playerid,connected | Format-Table | Out-Host
        throw "Expected exactly one player named '$PlayerName'. Specify -PlayerId explicitly."
    }
    $PlayerId = $playerMatches[0].playerid
}
if (!($players | Where-Object { $_.playerid -eq $PlayerId })) { throw 'Unknown player ID' }
if (!$SingleRun) {
    $root = $OutputDirectory
    if (!$Apk -and $ArtifactUrl) {
        $download = Join-Path ([System.IO.Path]::GetTempPath()) ('lyrion-diagnostic-' + [guid]::NewGuid())
        New-Item -ItemType Directory -Path $download | Out-Null
        Invoke-WebRequest -UseBasicParsing -Uri $ArtifactUrl -OutFile (Join-Path $download 'artifact.zip')
        Expand-Archive (Join-Path $download 'artifact.zip') (Join-Path $download 'apk')
        $files = @(Get-ChildItem (Join-Path $download 'apk') -Recurse -Filter '*.apk')
        if ($files.Count -ne 1) { throw 'Expected exactly one diagnostic APK' }
        $Apk = $files[0].FullName
    }
    if (!$Apk) {
        if (!(Get-Command gh -ErrorAction SilentlyContinue)) { throw 'GitHub CLI (gh) required for automatic download, or specify -Apk.' }
        $download = Join-Path ([System.IO.Path]::GetTempPath()) ('lyrion-diagnostic-' + [guid]::NewGuid())
        New-Item -ItemType Directory -Path $download | Out-Null
        & gh run download $RunId --repo chrober/lyrion-display --name lyrion-display-v0.5.2-signed-rc-FIREOS6-QA-ONLY --dir $download
        if ($LASTEXITCODE -ne 0) { throw 'Diagnostic artifact download failed. Check gh auth status.' }
        $files = @(Get-ChildItem $download -Recurse -Filter '*.apk')
        if ($files.Count -ne 1) { throw 'Expected exactly one diagnostic APK' }
        $Apk = $files[0].FullName
        $checksum = Get-Content -LiteralPath "$Apk.sha256" -TotalCount 1
        if ((Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash -ne ($checksum -split '\s+')[0]) { throw 'APK checksum mismatch' }
    }
    foreach ($testVariant in @('Standard','Native')) {
        $label = if ($testVariant -eq 'Native') { 'background-native' } else { 'background-standard' }
        & $PSCommandPath -Adb $Adb -Device $Device -Server $Server -PlayerId $PlayerId -Apk $(if ($testVariant -eq 'Standard') {$Apk}) -Switches ([Math]::Min(10,$Switches)) -IntervalSeconds $IntervalSeconds -OutputDirectory (Join-Path $root $label) -SingleRun -Variant $testVariant
    }
    Compress-Archive -Path (Join-Path $root '*') -DestinationPath "$root.zip" -Force
    Write-Host "Combined diagnostics: $root.zip"
    return
}
$initial = Rpc $PlayerId @('status','-',1)
$count = [int]$initial.playlist_tracks
if ($count -lt 2) { throw 'The selected player needs an existing playlist with at least two tracks, preferably from different albums.' }
$index = [int]$initial.playlist_cur_index
$tracks = @((Rpc $PlayerId @('status',0,[Math]::Min($count,500),'tags:alK')).playlist_loop)
$albums = @($tracks | Where-Object { $_.album } | Group-Object album | ForEach-Object { $_.Group[0] })
if ($albums.Count -lt 2) { throw 'Playlist must contain tracks from at least two different albums.' }
$targets = @($albums | ForEach-Object { [int]$_.'playlist index' })
$initialAlbum = ($tracks | Where-Object { [int]$_.'playlist index' -eq $index } | Select-Object -First 1).album
$targets = @($albums | Where-Object { $_.album -ne $initialAlbum } | ForEach-Object { [int]$_.'playlist index' }) + @($albums | Where-Object { $_.album -eq $initialAlbum } | ForEach-Object { [int]$_.'playlist index' })
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$OutputDirectory = (Resolve-Path $OutputDirectory).Path
& $Adb connect $Device | Out-Host
DeviceCommand get-state | Out-Host
if ($Apk) {
    if (!(Test-Path -LiteralPath $Apk)) { throw "APK not found: $Apk" }
    DeviceCommand install -r $Apk | Out-Host
}
Save-Adb 'device.txt' @('shell','getprop')
Save-Adb 'webview.txt' @('shell','dumpsys','webviewupdate')
Save-Adb 'packages.txt' @('shell','pm','list','packages','-f')
Save-Adb 'memory-before.txt' @('shell','cat','/proc/meminfo')
Save-Adb 'app-package.txt' @('shell','dumpsys','package',$Package)
$log = $null
$originalMode = [string]$initial.mode
try {
    # Preserve the existing log buffers; stream only new output.
    $log = Start-Process -FilePath $Adb -ArgumentList @('-s',$Device,'logcat','-b','all','-v','threadtime','-T','1') -RedirectStandardOutput (Join-Path $OutputDirectory 'logcat.txt') -RedirectStandardError (Join-Path $OutputDirectory 'logcat-stderr.txt') -PassThru -WindowStyle Hidden
    DeviceCommand shell am force-stop $Package
    $background = (-not $Reference.IsPresent).ToString().ToLowerInvariant()
    $animate = ($Variant -ne 'Native').ToString().ToLowerInvariant()
    DeviceCommand shell am start -n "$Package/.MainActivity" --ez diagnostic_background $background --ez diagnostic_animate $animate --es diagnostic_background_mode sync | Out-Host
    Mark "variant=$Variant background=$background animate=$animate"
    Start-Sleep -Seconds 8
    $baseline = AppPid
    if (!$baseline) { throw 'App did not start' }
    if ($log.HasExited) { throw 'Logcat capture failed; see logcat-stderr.txt' }
    Mark "baseline pid=$baseline playlist-index=$index switches=$Switches distinct-albums=$($albums.Count)"
    Save-Adb 'app-memory-before.txt' @('shell','dumpsys','meminfo',$Package)
    for ($i=1; $i -le $Switches; $i++) {
        $target = $targets[($i-1) % $targets.Count]
        Mark "switch=$i target-index=$target"
        $null = Rpc $PlayerId @('playlist','index',$target)
        $deadline = (Get-Date).AddSeconds($IntervalSeconds)
        do {
            Start-Sleep -Milliseconds 750
            $current = AppPid
            if (Select-String -Path (Join-Path $OutputDirectory 'logcat.txt') -Pattern 'LyrionRenderTrace.*renderer-gone' -Quiet) {
                Mark 'RENDERER EXIT'; $current = ''; break
            }
            if ($current -ne $baseline) {
                Mark "PROCESS EXIT OR RESTART: original=$baseline current=$current"
                break
            }
        } while ((Get-Date) -lt $deadline)
        if ($current -ne $baseline) { break }
        if (($i % 5) -eq 0) {
            Save-Adb "app-memory-$i.txt" @('shell','dumpsys','meminfo',$Package)
            Save-Adb "system-memory-$i.txt" @('shell','cat','/proc/meminfo')
        }
        if ($log.HasExited) { throw 'Logcat capture stopped unexpectedly' }
    }
    if ($Variant -ne 'Native' -and $current -eq $baseline -and !(Select-String -Path (Join-Path $OutputDirectory 'logcat.txt') -Pattern 'LyrionRenderTrace: artwork-ready' -Quiet)) {
        Mark 'INVALID TEST: no artwork readiness events observed'
    }
    Mark 'Switch loop finished'
} finally {
    try {
        Save-Adb 'crash-buffer.txt' @('logcat','-b','crash','-d','-v','threadtime')
        Save-Adb 'app-memory-after.txt' @('shell','dumpsys','meminfo',$Package)
        Save-Adb 'memory-after.txt' @('shell','cat','/proc/meminfo')
        Save-Adb 'activity-after.txt' @('shell','dumpsys','activity','activities')
    } finally {
        if ($log -and !$log.HasExited) { Stop-Process -Id $log.Id -Force -ErrorAction SilentlyContinue }
        try {
            $null = Rpc $PlayerId @('playlist','index',$index)
            if ($null -ne $initial.time) { $null = Rpc $PlayerId @('time',[int]$initial.time) }
            if ($originalMode -eq 'pause') { $null = Rpc $PlayerId @('pause',1) }
            elseif ($originalMode -eq 'stop') { $null = Rpc $PlayerId @('stop') }
        } catch { Write-Warning "Could not restore player state: $_" }
        & $Adb -s $Device shell am force-stop $Package | Out-Null
        & $Adb -s $Device shell am start -n "$Package/.MainActivity" | Out-Null
        $pattern = 'renderer-gone|EGL_BAD_ALLOC|GL_OUT_OF_MEMORY|SIGSEGV|SIGABRT|FATAL EXCEPTION|lowmemorykiller|lmkd|LyrionRenderTrace'
        Select-String -Path (Join-Path $OutputDirectory 'logcat.txt') -Pattern $pattern -ErrorAction SilentlyContinue | ForEach-Object { $_.Line } | Out-File (Join-Path $OutputDirectory 'diagnostic-summary.txt') -Encoding utf8
        $zip = "$OutputDirectory.zip"
        Compress-Archive -Path (Join-Path $OutputDirectory '*') -DestinationPath $zip -Force
        Write-Host "Diagnostics: $zip"
    }
}
