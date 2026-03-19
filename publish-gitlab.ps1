param(
    [string]$CommitMessage = "",
    [string]$AdminRepoPath = "E:\ALL_Myproject\VSCode\_push_tmp_hr_admin_20260318",
    [string]$ServiceRepoPath = "E:\ALL_Myproject\VSCode\_push_tmp_hr_service_20260318"
)

$ErrorActionPreference = "Stop"

function Invoke-RobocopySync {
    param(
        [string]$Source,
        [string]$Destination,
        [string[]]$ExcludeDirs = @(),
        [string[]]$ExcludeFiles = @()
    )

    if (!(Test-Path $Destination)) {
        throw "Target path not found: $Destination"
    }

    $arguments = @($Source, $Destination, "/MIR", "/FFT", "/R:1", "/W:1", "/NFL", "/NDL", "/NJH", "/NJS", "/NP")
    if ($ExcludeDirs.Count -gt 0) {
        $arguments += "/XD"
        $arguments += $ExcludeDirs
    }
    if ($ExcludeFiles.Count -gt 0) {
        $arguments += "/XF"
        $arguments += $ExcludeFiles
    }

    & robocopy @arguments | Out-Null
    $exitCode = $LASTEXITCODE
    if ($exitCode -gt 7) {
        throw "robocopy failed, exitCode=$exitCode"
    }
}

function Publish-Repo {
    param(
        [string]$RepoPath,
        [string]$Message
    )

    Push-Location $RepoPath
    try {
        git add -A
        $status = git status --short
        if (-not $status) {
            Write-Host "[$RepoPath] no changes to commit"
            return
        }
        git commit -m $Message
        $branch = git branch --show-current
        git push origin $branch
        Write-Host "[$RepoPath] pushed to origin/$branch"
    }
    finally {
        Pop-Location
    }
}

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $CommitMessage) {
    $CommitMessage = "sync latest resume screening changes"
}

$frontendSource = Join-Path $root "frontend"
$backendSource = $root

Invoke-RobocopySync -Source $frontendSource -Destination $AdminRepoPath -ExcludeDirs @(
    ".git",
    "node_modules",
    "dist"
) -ExcludeFiles @(
    "package-lock.json.lck"
)

Invoke-RobocopySync -Source $backendSource -Destination $ServiceRepoPath -ExcludeDirs @(
    ".git",
    "frontend",
    "target",
    "logs",
    ".idea",
    ".vscode",
    "node_modules",
    "dist"
) -ExcludeFiles @(
    "hs_err_pid*.log",
    "AGENTS.md"
)

$serviceAgentFile = Join-Path $ServiceRepoPath "AGENTS.md"
if (Test-Path $serviceAgentFile) {
    Remove-Item $serviceAgentFile -Force
}

Publish-Repo -RepoPath $AdminRepoPath -Message $CommitMessage
Publish-Repo -RepoPath $ServiceRepoPath -Message $CommitMessage
