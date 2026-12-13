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
