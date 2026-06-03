<#
.SYNOPSIS
  Wattson Phase 0 one-shot: set up ef-ble-reverse on Windows and capture the
  EcoFlow BLE handshake from both devices, with no manual setup.

.DESCRIPTION
  Ensures a Python 3.10-3.12 interpreter (upstream ef-ble-reverse pins
  bleak==0.22.2, which requires Python <3.13, so a newer Python like 3.14 will
  NOT work), clones/updates ef-ble-reverse, builds its venv with that 3.12,
  generates the login key, then runs phase0_capture.py to scan + capture every
  EcoFlow device. All output (raw logs, summary, gitignored secrets) is written
  straight into the WSL repo's tools/phase0/captures-raw/.

  Run from Windows PowerShell:
    powershell -ExecutionPolicy Bypass -File "\\wsl.localhost\Ubuntu\home\tim\wattson\tools\phase0\windows\Invoke-Phase0Capture.ps1"
  It prompts for the User ID; pass -UserId <id> to skip the prompt.
#>
[CmdletBinding()]
param(
    [string]$UserId,
    [string]$RepoUrl = "https://github.com/rabits/ef-ble-reverse.git",
    [string]$WorkDir = (Join-Path $env:USERPROFILE "wattson-phase0"),
    [string]$OutDir = "\\wsl.localhost\Ubuntu\home\tim\wattson\tools\phase0\captures-raw",
    [double]$CaptureSeconds = 90
)

$ErrorActionPreference = "Stop"

# Returns @{ Exe = <path-or-'py'>; Args = @(...) } for a usable Python 3.10-3.12,
# or $null. ef-ble-reverse's bleak==0.22.2 pin needs Python <3.13.
function Find-CompatiblePython {
    $directPaths = @(
        "$env:USERPROFILE\scoop\apps\python312\current\python.exe",
        "$env:USERPROFILE\scoop\apps\python311\current\python.exe",
        "$env:USERPROFILE\scoop\apps\python310\current\python.exe",
        "$env:LOCALAPPDATA\Programs\Python\Python312\python.exe",
        "$env:LOCALAPPDATA\Programs\Python\Python311\python.exe",
        "$env:LOCALAPPDATA\Programs\Python\Python310\python.exe"
    )
    foreach ($path in $directPaths) {
        if (Test-Path $path) { return @{ Exe = $path; Args = @() } }
    }
    if (Get-Command py -ErrorAction SilentlyContinue) {
        foreach ($version in @("3.12", "3.11", "3.10")) {
            try {
                if ((& py "-$version" -c "print('ok')" 2>$null) -eq "ok") {
                    return @{ Exe = "py"; Args = @("-$version") }
                }
            } catch { }
        }
    }
    return $null
}

Write-Host "== Wattson Phase 0 one-shot capture ==" -ForegroundColor Cyan

# 1. Ensure a Python 3.10-3.12 interpreter for the venv.
$python = Find-CompatiblePython
if (-not $python) {
    Write-Host "No Python 3.10-3.12 found (bleak needs <3.13). Installing 3.12..." -ForegroundColor Yellow
    if (Get-Command winget -ErrorAction SilentlyContinue) {
        winget install -e --id Python.Python.3.12 --accept-source-agreements --accept-package-agreements
    } elseif (Get-Command scoop -ErrorAction SilentlyContinue) {
        scoop bucket add versions 2>$null
        scoop install python312
    } else {
        throw "No winget or scoop available. Install Python 3.12 manually and re-run."
    }
    $env:Path = [Environment]::GetEnvironmentVariable("Path", "User") + ";" + [Environment]::GetEnvironmentVariable("Path", "Machine")
    $python = Find-CompatiblePython
    if (-not $python) { throw "Python 3.12 still not found after install. Open a NEW terminal and re-run." }
}
$pythonVersion = & $python.Exe @($python.Args) --version
Write-Host "Build Python: $pythonVersion"

# 2. User ID (prompted unless passed via -UserId).
if (-not $UserId) { $UserId = Read-Host "Paste your EcoFlow User ID" }

# 3. Clone or update ef-ble-reverse on the local Windows disk.
New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null
$RepoDir = Join-Path $WorkDir "ef-ble-reverse"
if (Test-Path (Join-Path $RepoDir ".git")) {
    Write-Host "Updating ef-ble-reverse..."
    git -C $RepoDir pull --ff-only
} else {
    Write-Host "Cloning ef-ble-reverse..."
    git clone $RepoUrl $RepoDir
}

# 4. Build the venv with the 3.12 interpreter, rebuilding if an existing venv is
#    the wrong Python version (e.g. a previous 3.14 run).
$VenvDir = Join-Path $RepoDir ".venv"
$VenvPython = Join-Path $VenvDir "Scripts\python.exe"
$venvIsCompatible = $false
if (Test-Path $VenvPython) {
    $tooNew = & $VenvPython -c "import sys; print(sys.version_info[:2] >= (3, 13))" 2>$null
    if ($tooNew -eq "False") { $venvIsCompatible = $true }
}
if (-not $venvIsCompatible) {
    if (Test-Path $VenvDir) { Write-Host "Removing incompatible venv..."; Remove-Item -Recurse -Force $VenvDir }
    & $python.Exe @($python.Args) -m venv $VenvDir
}
& $VenvPython -m pip install --quiet --upgrade pip
& $VenvPython -m pip install --quiet -r (Join-Path $RepoDir "requirements.txt")
Write-Host ("venv Python: " + (& $VenvPython --version))

# 5. Generate the device-auth login key.
Push-Location $RepoDir
try { & $VenvPython (Join-Path $RepoDir "util\login_key_gen.py") } finally { Pop-Location }

# 6. One manual gate: the official app must release the BLE link.
Write-Host ""
Write-Host "IMPORTANT: close the official EcoFlow app on ALL phones/tablets now," -ForegroundColor Yellow
Write-Host "and make sure both devices are powered on and in range." -ForegroundColor Yellow
Read-Host "Press Enter when ready to scan + capture"

# 7. Scan + capture every EcoFlow device, writing back into the WSL repo.
$Orchestrator = Join-Path $PSScriptRoot "phase0_capture.py"
& $VenvPython $Orchestrator --repo-dir $RepoDir --out $OutDir --user-id $UserId --capture-seconds $CaptureSeconds

Write-Host ""
Write-Host "All done. Output written to: $OutDir" -ForegroundColor Green
