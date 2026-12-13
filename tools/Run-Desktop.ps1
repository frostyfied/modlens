# Builds the desktop app from this checkout, then starts it, so a double-click always runs the newest code.
# The console closes once the app starts; it stays open only to show a build or start-up error.
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot

try {
    $lib = Join-Path $repo 'desktop\build\install\desktop\lib'
    $javaw = if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\javaw.exe'))) {
        Join-Path $env:JAVA_HOME 'bin\javaw.exe'
    } else {
        (Get-Command javaw -ErrorAction Stop).Source
    }
    $running = Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'" |
        Where-Object { $_.CommandLine -match 'com\.modlens\.desktop\.ModlensDesktopApp' }

    if ($running) {
        # The open app locks its JAR files, so rebuilding now would fail. Starting it again only brings
        # the open window to the front (the app allows one copy at a time).
        Write-Host 'ModLens is already open, so it was brought to the front instead of rebuilt.' -ForegroundColor Yellow
        Write-Host 'To load the newest build, close ModLens and double-click this shortcut again.'
    } else {
        Write-Host 'Building the ModLens desktop app...'
        Push-Location -LiteralPath $repo
        try {
            & .\gradlew.bat ':desktop:installDist' --console=plain -q
            if ($LASTEXITCODE -ne 0) { throw "The Gradle build failed with exit code $LASTEXITCODE." }
        } finally {
            Pop-Location
        }
    }

    # javaw has no console window of its own, so nothing is left open behind the app.
    Start-Process -FilePath $javaw -WorkingDirectory $repo `
        -ArgumentList @('-cp', "`"$lib\*`"", 'com.modlens.desktop.ModlensDesktopApp')
    if ($running) { Start-Sleep -Seconds 5 }
} catch {
    Write-Host $_ -ForegroundColor Red
    Read-Host 'Press Enter to close'
    exit 1
}
