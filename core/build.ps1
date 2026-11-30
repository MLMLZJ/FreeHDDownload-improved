param(
    [string]$JdkBin = '',
    [string]$OutputDirectory = '',
    [string]$DependencyDirectory = ''
)
$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot

if ($JdkBin -eq '') {
    $jdk = Get-ChildItem -LiteralPath (Join-Path $projectDirectory '.tools\desktop\jdk') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -eq $jdk) {
        throw 'Pass -JdkBin or run desktop/setup.ps1 first.'
    }
    $JdkBin = Join-Path $jdk.FullName 'bin'
}
if ($OutputDirectory -eq '') {
    $OutputDirectory = Join-Path $projectDirectory 'build\core'
}
if ($DependencyDirectory -eq '') {
    $DependencyDirectory = Join-Path $projectDirectory '.tools\desktop\lib'
}
foreach ($tool in @('javac.exe', 'jar.exe')) {
    if (!(Test-Path -LiteralPath (Join-Path $JdkBin $tool))) {
        throw ('Missing JDK tool: ' + $tool)
    }
}
$json = Join-Path $DependencyDirectory 'json.jar'
if (!(Test-Path -LiteralPath $json)) {
    throw ('Missing dependency ' + $json + ' (run desktop/build.ps1 once to fetch it).')
}

# The shared core never touches Android or the desktop UI toolkit. If a file listed here starts
# importing android.* or javax.swing.*, the -cp below (only json.jar) makes javac fail, which is
# exactly the boundary P3 is meant to enforce.
$coreNames = @(
    'ShareLink', 'VideoInfo', 'HttpClient', 'HttpClientTransport', 'NetworkPolicy',
    'DouyinSigner', 'VideoResolver', 'ResolveContext', 'Platform', 'Platforms',
    'PlatformProfile', 'DouyinPlatform', 'XiaohongshuPlatform', 'BilibiliPlatform', 'BiliLogin',
    'ImageMedia', 'MediaTransfer', 'DownloadPlan', 'ThumbnailLoader'
)
$sources = @()
foreach ($name in $coreNames) {
    $sources += Join-Path $projectDirectory ('src\cn\dousave\app\' + $name + '.java')
}
$classes = Join-Path $OutputDirectory 'classes'
$archive = Join-Path $OutputDirectory 'core.jar'
if (Test-Path -LiteralPath $classes) {
    Remove-Item -LiteralPath $classes -Recurse -Force
}
New-Item -ItemType Directory -Path $classes -Force | Out-Null
& (Join-Path $JdkBin 'javac.exe') (@('-encoding', 'UTF-8', '--release', '17', '-cp', $json, '-d', $classes) + $sources)
if ($LASTEXITCODE -ne 0) {
    throw 'Core compilation failed (do not add Android or Swing imports to the shared core).'
}
$assets = Join-Path $projectDirectory 'assets'
& (Join-Path $JdkBin 'jar.exe') @('--create', '--file', $archive, '-C', $classes, '.', '-C', $projectDirectory, 'assets')
if ($LASTEXITCODE -ne 0) {
    throw 'Core jar packaging failed.'
}
Write-Output ('Core jar: ' + $archive)
