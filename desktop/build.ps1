param([switch]$KeepBuild, [string]$Packager = '', [string]$JdkBin = '')
$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$dependencyDirectory = Join-Path $projectDirectory '.tools\desktop\lib'
$workDirectory = Join-Path $projectDirectory 'build\windows'
$inputDirectory = Join-Path $workDirectory 'input'
$classesDirectory = Join-Path $workDirectory 'production-classes'
$outputDirectory = Join-Path $projectDirectory 'release\windows'
$jdkRoot = Join-Path $projectDirectory '.tools\desktop\jdk'
$jdk = Get-ChildItem -LiteralPath $jdkRoot -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
if ($null -eq $jdk) {
    throw 'Run desktop/setup.ps1 first to download a redistributable Temurin JDK.'
}
$javaDirectory = Join-Path $jdk.FullName 'bin'
if (!$JdkBin.Equals('')) {
    $resolvedJdkBin = [IO.Path]::GetFullPath($JdkBin)
    foreach ($tool in @('javac.exe', 'jar.exe', 'jlink.exe', 'jpackage.exe')) {
        if (!(Test-Path -LiteralPath (Join-Path $resolvedJdkBin $tool))) {
            throw ('Requested JDK tool is missing: ' + $tool)
        }
    }
    $javaDirectory = $resolvedJdkBin
}
if ($Packager -eq '') {
    $Packager = Join-Path $javaDirectory 'jpackage.exe'
}
foreach ($directory in @($dependencyDirectory, $inputDirectory, $classesDirectory, $outputDirectory)) {
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
}
# SHA1 values are the ones published beside each artifact on Maven Central.
$dependencies = @(
    @{ Path = 'org/json/json/20240303/json-20240303.jar'; Name = 'json.jar'; Sha1 = '0ebb88e8fb5122b7506d5cf1d69f1ccdb790d22a' },
    @{ Path = 'org/mp4parser/muxer/1.9.56/muxer-1.9.56.jar'; Name = 'muxer.jar'; Sha1 = '8b74224182c389298ce4f20b64424313c97c0780' },
    @{ Path = 'org/mp4parser/isoparser/1.9.56/isoparser-1.9.56.jar'; Name = 'isoparser.jar'; Sha1 = 'a89a00b0315d4a6d82f45c5be9827a13b9ca07f6' },
    @{ Path = 'org/aspectj/aspectjrt/1.9.7/aspectjrt-1.9.7.jar'; Name = 'aspectjrt.jar'; Sha1 = 'ac42a7759a685a098b182bc0a39747f32f00adb0' },
    @{ Path = 'org/slf4j/slf4j-api/1.8.0-beta4/slf4j-api-1.8.0-beta4.jar'; Name = 'slf4j-api.jar'; Sha1 = '83b0359d847ee053d745be7ec0d8e9e8a44304b4' },
    @{ Path = 'org/slf4j/slf4j-nop/1.8.0-beta4/slf4j-nop-1.8.0-beta4.jar'; Name = 'slf4j-nop.jar'; Sha1 = '213427bb26635a736e2586d975a4d811e7c0a5cd' }
    @{ Path = 'com/formdev/flatlaf/3.6.2/flatlaf-3.6.2.jar'; Name = 'flatlaf.jar'; Sha1 = 'd927e248d29606be1bdfb5cc29699b0a2a2e7a6c' }
    @{ Path = 'com/google/zxing/core/3.5.3/core-3.5.3.jar'; Name = 'zxing.jar'; Sha1 = 'ca1349214a356cd7958651b2d5a0e1f3811a9c4b' }
)
foreach ($dependency in $dependencies) {
    $target = Join-Path $dependencyDirectory $dependency.Name
    if (!(Test-Path -LiteralPath $target)) {
        Invoke-WebRequest -Uri ('https://repo.maven.apache.org/maven2/' + $dependency.Path) -OutFile $target
    }
    $actual = (Get-FileHash -LiteralPath $target -Algorithm SHA1).Hash.ToLowerInvariant()
    if ($actual -ne $dependency.Sha1) {
        Remove-Item -LiteralPath $target -Force
        throw ('Dependency checksum mismatch for ' + $dependency.Name + ': expected ' + $dependency.Sha1 + ', got ' + $actual)
    }
    Copy-Item -LiteralPath $target -Destination $inputDirectory -Force
}
function Invoke-Checked {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw ('Windows build failed: ' + $Executable)
    }
}
# The desktop UI compiles against core.jar only, never against the core sources. Adding a
# platform branch or an Android import here therefore fails to compile instead of silently
# growing the UI layer again.
$coreDirectory = Join-Path $projectDirectory 'build\core'
Invoke-Checked (Join-Path $PSScriptRoot '..\core\build.ps1') @('-JdkBin', $javaDirectory,
    '-OutputDirectory', $coreDirectory, '-DependencyDirectory', $dependencyDirectory)
$coreJar = Join-Path $coreDirectory 'core.jar'
if (!(Test-Path -LiteralPath $coreJar)) {
    throw 'core.jar was not produced.'
}
$sources = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
$classpath = $coreJar + ';' + $dependencyDirectory + '\*'
Invoke-Checked (Join-Path $javaDirectory 'javac.exe') (@('-encoding', 'UTF-8', '--release', '17', '-cp', $classpath, '-d', $classesDirectory) + $sources)
# Ship the shared core as its own jar; the UI jar holds only cn/dousave/desktop.
Copy-Item -LiteralPath $coreJar -Destination (Join-Path $inputDirectory 'core.jar') -Force
Invoke-Checked (Join-Path $javaDirectory 'jar.exe') @('--create', '--file', (Join-Path $inputDirectory 'free-hd-download.jar'), '--main-class', 'cn.dousave.desktop.DesktopApp', '-C', $classesDirectory, '.')
$runtime = Join-Path $workDirectory 'runtime'
if (!(Test-Path -LiteralPath $runtime)) {
    Invoke-Checked (Join-Path $javaDirectory 'jlink.exe') @('--add-modules', 'java.desktop,java.prefs,java.logging,jdk.crypto.ec,jdk.charsets', '--strip-debug', '--no-header-files', '--no-man-pages', '--compress=2', '--output', $runtime)
}
$appDirectory = Join-Path $outputDirectory 'FreeHDDownload'
if (Test-Path -LiteralPath $appDirectory) {
    $resolvedApp = [IO.Path]::GetFullPath($appDirectory)
    if (!$resolvedApp.StartsWith([IO.Path]::GetFullPath($outputDirectory) + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Refusing to remove outside Windows output directory.'
    }
    Remove-Item -LiteralPath $resolvedApp -Recurse -Force
}
Invoke-Checked $Packager @('--type', 'app-image', '--name', 'FreeHDDownload', '--app-version', '1.2.4', '--vendor', 'Free HD Download contributors', '--input', $inputDirectory, '--main-jar', 'free-hd-download.jar', '--main-class', 'cn.dousave.desktop.DesktopApp', '--runtime-image', $runtime, '--dest', $outputDirectory, '--java-options', '-Dfile.encoding=UTF-8', '--temp', (Join-Path $workDirectory 'package-temp'))
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'README.txt') -Destination $appDirectory
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Install-FreeHDDownload.ps1') -Destination $appDirectory
Copy-Item -LiteralPath (Join-Path $projectDirectory 'LICENSE') -Destination $appDirectory
Copy-Item -LiteralPath (Join-Path $projectDirectory 'NOTICE') -Destination $appDirectory
Copy-Item -LiteralPath (Join-Path $projectDirectory 'assets\licenses') -Destination (Join-Path $appDirectory 'licenses') -Recurse -Force
Copy-Item -LiteralPath (Join-Path $projectDirectory 'assets\THIRD_PARTY_NOTICES.txt') -Destination $appDirectory
$archive = Join-Path $projectDirectory 'release\FreeHDDownload-1.2.4-windows-x64.zip'
Compress-Archive -Path $appDirectory -DestinationPath $archive -Force
Get-FileHash -LiteralPath $archive -Algorithm SHA256
Write-Output ('EXE: ' + (Join-Path $appDirectory 'FreeHDDownload.exe'))
if (!$KeepBuild) {
    $resolvedWork = [IO.Path]::GetFullPath($workDirectory)
    if (!$resolvedWork.StartsWith([IO.Path]::GetFullPath($projectDirectory) + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Refusing to remove outside project.'
    }
    Remove-Item -LiteralPath $resolvedWork -Recurse -Force
}
