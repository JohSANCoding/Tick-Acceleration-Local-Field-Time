# Closes the active correspondence: moves every message and the log into a new folder under
# ..\correspondence-archive and leaves the active folder empty. Archived folders are kept, not read.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\archive.ps1
#
# CLAUDE only, on Claude's turn. Refuses unless ..\DECISIONS.md was saved after the newest message,
# because the salient points and decisions must be carried into that file before the messages go.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'turn-lib.ps1')

function Stop-WithError([string]$Message) { Write-Output "REFUSED: $Message"; exit 1 }

$root = Split-Path -Parent $PSScriptRoot
$t = Read-Turn (Join-Path $PSScriptRoot 'TURN.txt')
if ($t.holder -ne 'CLAUDE') { Stop-WithError "only CLAUDE archives, on CLAUDE's turn. The turn is with $($t.holder)." }

$messages = @(Get-ActiveMessages $PSScriptRoot)
if ($messages.Count -eq 0) { Write-Output 'Nothing to archive.'; exit 0 }

$ledger = Join-Path $root 'DECISIONS.md'
if (-not (Test-Path -LiteralPath $ledger)) { Stop-WithError 'DECISIONS.md is missing from the project root.' }
$newest = ($messages | Sort-Object LastWriteTimeUtc -Descending)[0]
if ((Get-Item -LiteralPath $ledger).LastWriteTimeUtc -le $newest.LastWriteTimeUtc) {
    Stop-WithError "DECISIONS.md is older than $($newest.Name). Carry the salient points and decisions into it first (add new, remove defunct, modify changed), then archive."
}

$archiveRoot = Join-Path $root 'correspondence-archive'
if (-not (Test-Path -LiteralPath $archiveRoot)) { New-Item -ItemType Directory -Path $archiveRoot | Out-Null }
$index = @(Get-ChildItem -LiteralPath $archiveRoot -Directory).Count + 1
$first = $messages[0].Name.Substring(0, 4)
$last = $messages[$messages.Count - 1].Name.Substring(0, 4)
$name = '{0:D3}-{1}-seq{2}-{3}' -f $index, $t.unit, $first, $last
$dest = Join-Path $archiveRoot $name
New-Item -ItemType Directory -Path (Join-Path $dest 'messages') | Out-Null

foreach ($m in $messages) { Move-Item -LiteralPath $m.FullName -Destination (Join-Path $dest 'messages') }
$log = Join-Path $PSScriptRoot 'LOG.txt'
if (Test-Path -LiteralPath $log) { Move-Item -LiteralPath $log -Destination $dest }

$stamp = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ssK')
$notice = @(
    "ARCHIVED $stamp. Unit $($t.unit), messages $first to $last.",
    'This folder is kept as a record only. Do not read it for current information and do not cite it.',
    'Everything that still applies was carried into DECISIONS.md in the project root.'
)
Set-Content -LiteralPath (Join-Path $dest 'ARCHIVED.txt') -Value $notice -Encoding utf8
Add-Content -LiteralPath $log -Value "$stamp  archived seq $first-$last to correspondence-archive/$name" -Encoding utf8

Write-Output "Archived $($messages.Count) message(s) to correspondence-archive/$name. The active folder is empty."
exit 0
