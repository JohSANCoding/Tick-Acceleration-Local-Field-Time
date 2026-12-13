# Runs the git that ships with GitHub Desktop (git is not on PATH on this machine).
# The app folder is versioned and changes on update, so the newest one is looked up each time.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\git.ps1 status
$apps = Get-ChildItem -LiteralPath (Join-Path $env:LOCALAPPDATA 'GitHubDesktop') -Directory -Filter 'app-*' -ErrorAction SilentlyContinue |
    Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'resources\app\git\cmd\git.exe') } |
    Sort-Object { [version]($_.Name -replace '^app-', '') } -Descending
if (-not $apps) { Write-Output 'git.ps1: no GitHub Desktop git found under %LOCALAPPDATA%\GitHubDesktop'; exit 127 }
& (Join-Path @($apps)[0].FullName 'resources\app\git\cmd\git.exe') @args
exit $LASTEXITCODE
