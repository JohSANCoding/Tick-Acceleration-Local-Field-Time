# Shared helpers for wait-turn.ps1 and pass-turn.ps1. Windows PowerShell 5.1 compatible.

$script:TurnOrder = @{ 'CLAUDE' = 'GEMINI'; 'GEMINI' = 'GPT'; 'GPT' = 'CLAUDE' }

# The active folder may hold at most this many messages (four full rounds) before Claude must archive.
$script:MaxActiveMessages = 12

function Get-ActiveMessages {
    param([string]$Folder)
    $dir = Join-Path $Folder 'messages'
    if (-not (Test-Path -LiteralPath $dir)) { return @() }
    return @(Get-ChildItem -LiteralPath $dir -Filter '*.md' | Where-Object { $_.Name -match '^\d{4}-' } | Sort-Object Name)
}

# Which reviewers are in the rotation. ROSTER.txt holds lines "GEMINI=active|absent" and "GPT=active|absent".
# A missing file or line means active. CLAUDE is always active.
function Get-Roster {
    param([string]$Folder)
    $roster = @{ 'GEMINI' = 'active'; 'GPT' = 'active' }
    $path = Join-Path $Folder 'ROSTER.txt'
    if (Test-Path -LiteralPath $path) {
        foreach ($line in [System.IO.File]::ReadAllLines($path)) {
            if ($line -match '^\s*(GEMINI|GPT)\s*=\s*(active|absent)\s*$') { $roster[$matches[1].ToUpper()] = $matches[2].ToLower() }
        }
    }
    return $roster
}

# The next agent after $From in the fixed order, skipping reviewers marked absent.
function Get-NextHolder {
    param([string]$From, [hashtable]$Roster)
    $next = $script:TurnOrder[$From]
    while ($next -ne 'CLAUDE' -and $Roster[$next] -eq 'absent') { $next = $script:TurnOrder[$next] }
    return $next
}

function Read-Turn {
    param([string]$Path)
    # Retry: another agent may be replacing the file at this instant.
    for ($i = 0; $i -lt 20; $i++) {
        try {
            $t = @{}
            foreach ($line in [System.IO.File]::ReadAllLines($Path)) {
                if ($line -match '^\s*([A-Za-z]+)\s*=\s*(.*)$') { $t[$matches[1]] = $matches[2].Trim() }
            }
            if ($t.ContainsKey('holder') -and $t.ContainsKey('seq')) { return $t }
        } catch { }
        Start-Sleep -Milliseconds 300
    }
    throw "Cannot read a valid TURN.txt at $Path"
}

function Write-Turn {
    param([string]$Path, [hashtable]$Turn)
    $keys = 'holder', 'unit', 'round', 'seq', 'roundstart', 'gemini', 'gpt', 'updated'
    $text = (($keys | ForEach-Object { "$_=$($Turn[$_])" }) -join "`r`n") + "`r`n"
    $tmp = "$Path.tmp"
    $enc = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($tmp, $text, $enc)
    try {
        if (Test-Path -LiteralPath $Path) { [System.IO.File]::Replace($tmp, $Path, $null) }
        else { [System.IO.File]::Move($tmp, $Path) }
    } catch {
        [System.IO.File]::Copy($tmp, $Path, $true)
        [System.IO.File]::Delete($tmp)
    }
}

function Get-MessageName {
    param([int]$Seq, [string]$Agent)
    return ('messages/{0:D4}-{1}.md' -f $Seq, $Agent)
}
