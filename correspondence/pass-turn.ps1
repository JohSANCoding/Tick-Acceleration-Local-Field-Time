# The "call": hands the turn to the next agent in the fixed order CLAUDE -> GEMINI -> GPT -> CLAUDE.
# A reviewer marked absent in ROSTER.txt is skipped and its verdict is recorded as ABSENT.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From GEMINI -Verdict CHANGES
#
# Write your reply file first; wait-turn.ps1 tells you its exact name. This script refuses to pass
# the turn if it is not yours, if the reply file is missing or empty, or if a reviewer gives no verdict.
param(
    [Parameter(Mandatory = $true)][ValidateSet('CLAUDE', 'GEMINI', 'GPT')][string]$From,
    [ValidateSet('ALL_GOOD', 'CHANGES')][string]$Verdict,
    [string]$Unit,      # CLAUDE only: start a new work unit (round resets to 1)
    [switch]$Done       # CLAUDE only: close the project; nobody is called
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'turn-lib.ps1')

function Stop-WithError([string]$Message) { Write-Output "REFUSED: $Message"; exit 1 }

$turnPath = Join-Path $PSScriptRoot 'TURN.txt'
$t = Read-Turn $turnPath
$roster = Get-Roster $PSScriptRoot

if ($t.holder -eq 'DONE') { Stop-WithError 'the project is marked DONE.' }
if ($t.holder -ne $From) { Stop-WithError "it is not $From's turn. The turn is with $($t.holder)." }

$newSeq = [int]$t.seq + 1
$msgRel = Get-MessageName $newSeq $From
$msgPath = Join-Path $PSScriptRoot $msgRel
if (-not (Test-Path -LiteralPath $msgPath) -or (Get-Item -LiteralPath $msgPath).Length -eq 0) {
    Stop-WithError "write your reply to correspondence/$msgRel first."
}

if ($From -eq 'CLAUDE') {
    if ($Verdict) { Stop-WithError '-Verdict is for the reviewers (GEMINI, GPT).' }
    # Correspondence is limited: earlier messages must be archived when a unit closes or the cap is hit.
    $earlier = @(Get-ActiveMessages $PSScriptRoot | Where-Object { $_.FullName -ne (Get-Item -LiteralPath $msgPath).FullName }).Count
    $closing = $Done -or ($Unit -and $Unit -ne $t.unit)
    if ($closing -and $earlier -gt 0) {
        Stop-WithError "unit $($t.unit) is closing with $earlier message(s) still active. Update DECISIONS.md, run archive.ps1, then pass."
    }
    if ($earlier -ge $script:MaxActiveMessages) {
        Stop-WithError "$earlier messages are active (limit $($script:MaxActiveMessages)). Update DECISIONS.md, run archive.ps1, then pass."
    }
    if (-not $Done -and $roster['GEMINI'] -eq 'absent' -and $roster['GPT'] -eq 'absent') {
        Stop-WithError 'both reviewers are marked absent in ROSTER.txt. Nobody can review; set one to active first.'
    }
    if ($Unit -and $Unit -ne $t.unit) { $t.unit = $Unit; $t.round = 1 }
    else { $t.round = [int]$t.round + 1 }
    $t.roundstart = $newSeq
    $t.gemini = '-'
    $t.gpt = '-'
    if ($roster['GEMINI'] -eq 'absent') { $t.gemini = 'ABSENT' }
    if ($roster['GPT'] -eq 'absent') { $t.gpt = 'ABSENT' }
} else {
    if ($Unit -or $Done) { Stop-WithError '-Unit and -Done are for CLAUDE only.' }
    if (-not $Verdict) { Stop-WithError 'reviewers must pass -Verdict ALL_GOOD or -Verdict CHANGES.' }
    if ($From -eq 'GEMINI') {
        $t.gemini = $Verdict
        if ($roster['GPT'] -eq 'absent') { $t.gpt = 'ABSENT' }
    } else {
        $t.gpt = $Verdict
    }
}

$next = Get-NextHolder $From $roster
if ($Done) { $next = 'DONE' }
$skipped = ''
if (-not $Done -and $next -ne $script:TurnOrder[$From]) { $skipped = "$($script:TurnOrder[$From]) is absent and was skipped" }

$t.holder = $next
$t.seq = $newSeq
$t.updated = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ssK')
Write-Turn $turnPath $t

$verdictText = '-'
if ($Verdict) { $verdictText = $Verdict }
$logLine = "$($t.updated)  seq=$newSeq  $From -> $next  unit=$($t.unit) round=$($t.round)  verdict=$verdictText  $msgRel"
if ($skipped) { $logLine += "  ($skipped)" }
Add-Content -LiteralPath (Join-Path $PSScriptRoot 'LOG.txt') -Value $logLine -Encoding utf8

if ($Done) {
    Write-Output "Project closed at seq $newSeq."
} else {
    $note = ''
    if ($skipped) { $note = " $skipped." }
    Write-Output "Turn passed to $next (seq $newSeq).$note Run wait-turn.ps1 -Agent $From to be called again."
}
exit 0
