$ErrorActionPreference = "Stop"
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$PythonExe = Join-Path $ProjectDir ".venv\Scripts\python.exe"
$StaticDir = Join-Path $ProjectDir "static"
$WorkDir = Join-Path $env:TEMP "GalleryMobile-build"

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
        --icon (Join-Path $StaticDir "app.ico") `
        --workpath $WorkDir `
        --specpath $WorkDir `
        --add-data "$StaticDir;static" `
        desktop_app.py

    if ($LASTEXITCODE -ne 0) {
        throw "PyInstaller exited with code $LASTEXITCODE"
    }

    Write-Host ""
    Write-Host "Build complete: $(Join-Path $ProjectDir 'dist\GalleryMobile.exe')"
} finally {
    if (Test-Path $WorkDir) {
        Remove-Item -Recurse -Force $WorkDir -ErrorAction SilentlyContinue
    }
    Pop-Location
}
