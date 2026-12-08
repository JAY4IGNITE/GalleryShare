$ErrorActionPreference = "Stop"
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PythonExe = Join-Path $ProjectDir ".venv\Scripts\python.exe"

if (-not (Test-Path $PythonExe)) {
    throw "Virtual environment not found at $PythonExe. Run .\start.ps1 first."
}

Push-Location $ProjectDir
try {
    & $PythonExe -m PyInstaller `
        --noconfirm `
        --clean `
        --onefile `
        --noconsole `
        --name "GalleryMobile" `
        --icon "static\app.ico" `
        --add-data "static;static" `
        desktop_app.py

    Write-Host ""
    Write-Host "Build complete: $(Join-Path $ProjectDir 'dist\GalleryMobile.exe')"
} finally {
    Pop-Location
}
