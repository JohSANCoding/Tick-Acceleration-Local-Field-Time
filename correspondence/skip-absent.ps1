# Moves the turn past a reviewer who holds it but cannot answer (for example, out of quota).
# Two deliberate steps: first mark the reviewer absent in ROSTER.txt, then run this.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\skip-absent.ps1
#
# For Claude or the user. The absent reviewer's verdict is recorded as ABSENT, the message number
# does not change, and the next active agent is called. Refuses if the holder is marked active.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'turn-lib.ps1')

function Stop-WithError([string]$Message) { Write-Output "REFUSED: $Message"; exit 1 }

$turnPath = Join-Path $PSScriptRoot 'TURN.txt'
$t = Read-Turn $turnPath
$roster = Get-Roster $PSScriptRoot
$holder = $t.holder

if ($holder -ne 'GEMINI' -and $holder -ne 'GPT') { Stop-WithError "the turn is with $holder. Only a reviewer's turn can be skipped." }
if ($roster[$holder] -ne 'absent') { Stop-WithError "$holder is marked active. Set $holder=absent in correspondence\ROSTER.txt first." }

if ($holder -eq 'GEMINI') { $t.gemini = 'ABSENT' } else { $t.gpt = 'ABSENT' }
$next = Get-NextHolder $holder $roster
if ($next -eq 'GPT' -and $roster['GPT'] -eq 'absent') { $t.gpt = 'ABSENT' }
$t.holder = $next
$t.updated = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ssK')
Write-Turn $turnPath $t

$logLine = "$($t.updated)  seq=$($t.seq)  $holder skipped (absent) -> $next  unit=$($t.unit) round=$($t.round)"
Add-Content -LiteralPath (Join-Path $PSScriptRoot 'LOG.txt') -Value $logLine -Encoding utf8
Write-Output "$holder skipped as absent. The turn is now with $next (seq $($t.seq))."
exit 0
