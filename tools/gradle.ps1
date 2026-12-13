# Runs the project's Gradle wrapper on a Java 25 JDK (Minecraft 26.1 needs Java 25; the machine default may
# be another Java). JAVA_HOME is set for this process and Gradle only.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\gradle.ps1 build
#
# The JDK is taken from LOCALTIME_JAVA_HOME if set, otherwise the newest jdk-25* under C:\Program Files\Java.
$root = Split-Path -Parent $PSScriptRoot

if ($env:LOCALTIME_JAVA_HOME) {
    $javaHome = $env:LOCALTIME_JAVA_HOME
} else {
    $candidates = Get-Item -Path 'C:\Program Files\Java\jdk-25*' -ErrorAction SilentlyContinue |
        Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'bin\javac.exe') } |
        Sort-Object Name -Descending
    if (-not $candidates) { Write-Output 'gradle.ps1: no Java 25 JDK found; set LOCALTIME_JAVA_HOME to a Java 25 JDK home'; exit 127 }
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
