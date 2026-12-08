$ErrorActionPreference = "Stop"
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PythonExe = Join-Path $ProjectDir ".venv\Scripts\python.exe"
$ServerPy = Join-Path $ProjectDir "server.py"

if (-not (Test-Path $PythonExe)) {
    Write-Host "Creating virtual environment..."
    python -m venv (Join-Path $ProjectDir ".venv")
    & $PythonExe -m pip install -r (Join-Path $ProjectDir "requirements.txt")
}

$ConfigPath = Join-Path $ProjectDir "config.json"
$Port = 8765
if (Test-Path $ConfigPath) {
    try {
        $Cfg = Get-Content $ConfigPath -Raw | ConvertFrom-Json
        if ($Cfg.port) { $Port = [int]$Cfg.port }
    } catch {}
}

# Open the laptop dashboard after a short delay so the server is listening.
Start-Job -ScriptBlock {
    param($TargetPort)
    Start-Sleep -Seconds 2
    Start-Process "http://127.0.0.1:$TargetPort"
} -ArgumentList $Port | Out-Null

& $PythonExe $ServerPy @args
