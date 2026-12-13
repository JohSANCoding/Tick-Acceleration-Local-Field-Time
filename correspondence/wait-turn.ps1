# The "hook": blocks until TURN.txt names this agent, then prints what it has been called to do.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\wait-turn.ps1 -Agent GEMINI
#
# Exit 0 = it is your turn (or the project is finished). Exit 2 = timed out, still waiting: run it again.
# Exit 3 = only with -StallAgent: that agent has held the turn longer than -StallMinutes.
param(
    [Parameter(Mandatory = $true)][ValidateSet('CLAUDE', 'GEMINI', 'GPT')][string]$Agent,
    [int]$TimeoutSeconds = 540,
    [int]$PollSeconds = 3,
    [ValidateSet('GEMINI', 'GPT')][string]$StallAgent,
    [int]$StallMinutes = 20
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
        $next = Get-NextHolder $Agent (Get-Roster $PSScriptRoot)

        Write-Output "=== YOUR TURN: $Agent ==="
        Write-Output "unit=$($t.unit)  round=$($t.round)  seq=$seq  gemini=$($t.gemini)  gpt=$($t.gpt)"
        Write-Output ''
        Write-Output 'Messages in this round (read all of them, oldest first):'
        $start = [int]$t.roundstart
        Get-ActiveMessages $PSScriptRoot |
            Where-Object { $_.Name -match '^(\d{4})-' -and [int]$matches[1] -ge $start -and [int]$matches[1] -le $seq } |
            ForEach-Object { Write-Output "  correspondence/messages/$($_.Name)" }
        Write-Output ''
        if ($Agent -eq 'GPT' -and $t.gemini -eq 'ABSENT') {
            Write-Output 'GEMINI is absent this round, so there is no logic audit to read. Cover it yourself: audit the logic against Local-Time.md and the design rules in Collaboration.txt section 4, as well as your own review.'
        }
        if ($Agent -eq 'GEMINI' -and $t.gpt -eq 'ABSENT') {
            Write-Output 'GPT is absent this round. Cover its part as well: note optimizations and anything a code review would catch, in addition to your logic audit.'
        }
        Write-Output "Write your reply to:  correspondence/$reply"
        if ($Agent -eq 'CLAUDE') {
            $active = @(Get-ActiveMessages $PSScriptRoot).Count
            $present = @(@($t.gemini, $t.gpt) | Where-Object { $_ -ne 'ABSENT' })
            $allGood = ($present.Count -ge 1) -and (@($present | Where-Object { $_ -ne 'ALL_GOOD' }).Count -eq 0)
            if ($allGood) {
                Write-Output "Every reviewer present returned ALL_GOOD: unit $($t.unit) can close. Update DECISIONS.md, run archive.ps1, then start the next unit with -Unit."
                if ($t.gemini -eq 'ABSENT') { Write-Output "GEMINI was absent: record unit $($t.unit) in DECISIONS.md as not audited by Gemini." }
                if ($t.gpt -eq 'ABSENT') { Write-Output "GPT was absent: record unit $($t.unit) in DECISIONS.md as not reviewed by GPT." }
            } elseif ($active -ge $script:MaxActiveMessages) {
                Write-Output "$active messages are active (limit $($script:MaxActiveMessages)). Update DECISIONS.md and run archive.ps1 before passing."
            }
            Write-Output "Then call $next with:  powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From CLAUDE [-Unit <id>] [-Done]"
        } else {
            Write-Output "Then call $next with:  powershell -NoProfile -ExecutionPolicy Bypass -File correspondence\pass-turn.ps1 -From $Agent -Verdict ALL_GOOD   (or -Verdict CHANGES)"
        }
        exit 0
    }

    if ($StallAgent -and $t.holder -eq $StallAgent) {
        $since = [datetime]::MinValue
        if ([datetime]::TryParse($t.updated, [ref]$since)) {
            $minutes = [int]((Get-Date) - $since).TotalMinutes
            if ($minutes -ge $StallMinutes) {
                Write-Output "STALLED: the turn has been with $StallAgent for $minutes minutes (seq $($t.seq), since $($t.updated))."
                Write-Output "If $StallAgent cannot answer: set $StallAgent=absent in correspondence\ROSTER.txt, then run correspondence\skip-absent.ps1."
                exit 3
            }
        }
    }

    if ((Get-Date) -ge $deadline) {
        Write-Output "STILL WAITING: the turn is with $($t.holder) (unit=$($t.unit) round=$($t.round) seq=$($t.seq)). Run this command again."
        exit 2
    }
    Start-Sleep -Seconds $PollSeconds
}
