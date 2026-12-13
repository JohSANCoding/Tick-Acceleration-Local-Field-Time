# The "hook": blocks until TURN.txt names this agent, then prints what it has been called to do.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\wait-turn.ps1 -Agent GEMINI
#
# Exit 0 = it is your turn (or the project is finished). Exit 2 = timed out, still waiting: run it again.
param(
    [Parameter(Mandatory = $true)][ValidateSet('CLAUDE', 'GEMINI', 'GPT')][string]$Agent,
    [int]$TimeoutSeconds = 540,
    [int]$PollSeconds = 3
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'turn-lib.ps1')

$turnPath = Join-Path $PSScriptRoot 'TURN.txt'
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)

while ($true) {
    $t = Read-Turn $turnPath

    if ($t.holder -eq 'DONE') {
        Write-Output "PROJECT DONE. Claude closed the loop at seq $($t.seq). Nothing further is expected from $Agent."
        exit 0
    }

    if ($t.holder -eq $Agent) {
        $seq = [int]$t.seq
        $reply = Get-MessageName ($seq + 1) $Agent
        $next = $script:TurnOrder[$Agent]

        Write-Output "=== YOUR TURN: $Agent ==="
        Write-Output "unit=$($t.unit)  round=$($t.round)  seq=$seq  gemini=$($t.gemini)  gpt=$($t.gpt)"
        Write-Output ''
        Write-Output 'Messages in this round (read all of them, oldest first):'
        $start = [int]$t.roundstart
        Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'messages') -Filter '*.md' |
            Where-Object { $_.Name -match '^(\d{4})-' -and [int]$matches[1] -ge $start -and [int]$matches[1] -le $seq } |
            Sort-Object Name |
            ForEach-Object { Write-Output "  correspondence/messages/$($_.Name)" }
        Write-Output ''
        Write-Output "Write your reply to:  correspondence/$reply"
        if ($Agent -eq 'CLAUDE') {
            $active = @(Get-ActiveMessages $PSScriptRoot).Count
            if ($t.gemini -eq 'ALL_GOOD' -and $t.gpt -eq 'ALL_GOOD') {
                Write-Output "Both reviewers returned ALL_GOOD: unit $($t.unit) can close. Update DECISIONS.md, run archive.ps1, then start the next unit with -Unit."
            } elseif ($active -ge $script:MaxActiveMessages) {
                Write-Output "$active messages are active (limit $($script:MaxActiveMessages)). Update DECISIONS.md and run archive.ps1 before passing."
            }
            Write-Output "Then call $next with:  powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From CLAUDE [-Unit <id>] [-Done]"
        } else {
            Write-Output "Then call $next with:  powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From $Agent -Verdict ALL_GOOD   (or -Verdict CHANGES)"
        }
        exit 0
    }

    if ((Get-Date) -ge $deadline) {
        Write-Output "STILL WAITING: the turn is with $($t.holder) (unit=$($t.unit) round=$($t.round) seq=$($t.seq)). Run this command again."
        exit 2
    }
    Start-Sleep -Seconds $PollSeconds
}
