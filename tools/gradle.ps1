# Runs the project's Gradle wrapper on a Java 21 runtime (the machine default may be a newer Java
# that Gradle 8.14.3 cannot run on). JAVA_HOME is set for this process and Gradle only.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 build
#
# Java 21 is taken from LOCALTIME_JAVA_HOME if set, otherwise the newest Eclipse JustJ 21 runtime
# under %USERPROFILE%\.p2\pool\plugins.
$root = Split-Path -Parent $PSScriptRoot

if ($env:LOCALTIME_JAVA_HOME) {
    $javaHome = $env:LOCALTIME_JAVA_HOME
} else {
    $candidates = Get-Item -Path (Join-Path $env:USERPROFILE '.p2\pool\plugins\org.eclipse.justj.openjdk.hotspot.jre.full.win32.x86_64_21.*\jre') -ErrorAction SilentlyContinue |
        Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin\java.exe') } |
        Sort-Object { $n = $_.Parent.Name; if ($n -match '_(21\.\d+\.\d+)') { [version]$Matches[1] } else { [version]'0.0' } }, { $_.Parent.Name } -Descending
    if (-not $candidates) { Write-Output 'gradle.ps1: no Java 21 found; set LOCALTIME_JAVA_HOME to a Java 21 home'; exit 127 }
    $javaHome = @($candidates)[0].FullName
}
if (-not (Test-Path -LiteralPath (Join-Path $javaHome 'bin\java.exe'))) { Write-Output "gradle.ps1: no bin\java.exe under $javaHome"; exit 127 }

$env:JAVA_HOME = $javaHome
Push-Location -LiteralPath $root
try {
    & (Join-Path $root 'gradlew.bat') @args
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $code
