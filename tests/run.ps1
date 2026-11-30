$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$javaDirectory = 'C:\Users\Regan\AppData\Local\Temp\fhd_work\jdk_extracted\jdk-17.0.21.1+2\bin'
$testDirectory = Join-Path $projectDirectory 'build\tests'
$dependency = Join-Path $projectDirectory '.tools\json.jar'
New-Item -ItemType Directory -Path $testDirectory -Force | Out-Null
New-Item -ItemType Directory -Path (Split-Path -Parent $dependency) -Force | Out-Null
if (!(Test-Path -LiteralPath $dependency)) {
    Invoke-WebRequest -Uri 'https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar' -OutFile $dependency
}
# Build (or reuse) the shared core jar, then compile the tests against it. This keeps the
# tests honest: they see exactly the class surface the UIs are allowed to use.
$coreDirectory = Join-Path $projectDirectory 'build\core'
& (Join-Path $projectDirectory 'core\build.ps1') -JdkBin $javaDirectory -OutputDirectory $coreDirectory -DependencyDirectory (Split-Path -Parent $dependency)
if ($LASTEXITCODE -ne 0) {
    throw 'Core jar build failed.'
}
$coreJar = Join-Path $coreDirectory 'core.jar'
$sources = @(
    (Join-Path $PSScriptRoot 'CoreTest.java'),
    (Join-Path $PSScriptRoot 'ResolveProbe.java')
)
& (Join-Path $javaDirectory 'javac.exe') -encoding UTF-8 -cp ($coreJar + ';' + $dependency) -d $testDirectory @sources
if ($LASTEXITCODE -ne 0) {
    throw 'Core test compilation failed.'
}
& (Join-Path $javaDirectory 'java.exe') '-Dfile.encoding=UTF-8' -cp ($testDirectory + ';' + $coreJar + ';' + $dependency) cn.dousave.app.CoreTest (Join-Path $PSScriptRoot 'fixture.json')
if ($LASTEXITCODE -ne 0) {
    throw 'Core checks failed.'
}
$resolvedTests = [System.IO.Path]::GetFullPath($testDirectory)
$resolvedProject = [System.IO.Path]::GetFullPath($projectDirectory) + [System.IO.Path]::DirectorySeparatorChar
if (!$resolvedTests.StartsWith($resolvedProject, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw 'Refusing to remove files outside this project.'
}
Remove-Item -LiteralPath $resolvedTests -Recurse -Force
