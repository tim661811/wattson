<#
.SYNOPSIS
  Wattson Phase 0 one-shot: set up ef-ble-reverse on Windows and capture the
  EcoFlow BLE handshake from both devices, with no manual setup.

.DESCRIPTION
  Ensures a real Python (installs via scoop/winget if only the Store stub is
  present), clones/updates ef-ble-reverse, builds its venv, generates the login
  key, then runs phase0_capture.py to scan + capture every EcoFlow device. All
  output (raw logs, summary, gitignored secrets) is written straight into the
  WSL repo's tools/phase0/captures-raw/ so the agent can scrub it in WSL.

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
    [double]$CaptureSeconds = 45
)

$ErrorActionPreference = "Stop"

function Get-RealPython {
    # The Microsoft Store python.exe alias prints nothing; only accept an
    # interpreter that actually runs code.
    $candidates = @("$env:USERPROFILE\scoop\shims\python.exe", "python", "py")
    foreach ($candidate in $candidates) {
        if (-not (Get-Command $candidate -ErrorAction SilentlyContinue)) { continue }
        try {
            if ((& $candidate -c "print('ok')" 2>$null) -eq "ok") { return $candidate }
        } catch { }
    }
    return $null
}

Write-Host "== Wattson Phase 0 one-shot capture ==" -ForegroundColor Cyan

# 1. Ensure a real Python interpreter.
$Py = Get-RealPython
if (-not $Py) {
    Write-Host "No real Python found (Store stub only). Installing..." -ForegroundColor Yellow
    if (Get-Command scoop -ErrorAction SilentlyContinue) {
        scoop install python
    } elseif (Get-Command winget -ErrorAction SilentlyContinue) {
        winget install -e --id Python.Python.3.12 --accept-source-agreements --accept-package-agreements
    } else {
        throw "No scoop or winget available. Install Python 3.11+ manually and re-run."
    }
    $env:Path = [Environment]::GetEnvironmentVariable("Path", "User") + ";" + [Environment]::GetEnvironmentVariable("Path", "Machine")
    $Py = Get-RealPython
    if (-not $Py) { throw "Python still not usable after install. Open a NEW terminal and re-run." }
}
Write-Host ("Python: " + (& $Py --version))

# 2. User ID (prompted, not stored on the command line unless you passed -UserId).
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

# 4. Build the venv and install upstream deps (bleak + protobuf).
$VenvPython = Join-Path $RepoDir ".venv\Scripts\python.exe"
if (-not (Test-Path $VenvPython)) { & $Py -m venv (Join-Path $RepoDir ".venv") }
& $VenvPython -m pip install --quiet --upgrade pip
& $VenvPython -m pip install --quiet -r (Join-Path $RepoDir "requirements.txt")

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
