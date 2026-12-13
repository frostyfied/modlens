[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [string] $InstancePath
)

$ErrorActionPreference = 'Stop'
$instance = Get-Item -LiteralPath $InstancePath
if (-not $instance.PSIsContainer -or -not (Test-Path -LiteralPath (Join-Path $instance.FullName 'instance.cfg') -PathType Leaf)) {
    throw "Select a Prism instance folder containing instance.cfg."
}

$pack = Get-Content -LiteralPath (Join-Path $instance.FullName 'mmc-pack.json') -Raw | ConvertFrom-Json
$minecraft = ($pack.components | Where-Object uid -eq 'net.minecraft').version
if ($minecraft -eq '1.20.1' -and $pack.components.uid -contains 'net.minecraftforge') {
    $module = 'forge'
    $archive = 'modlens-forge-1.20.1'
} elseif ($minecraft -eq '1.21.1' -and $pack.components.uid -contains 'net.neoforged') {
    $module = 'neoforge'
    $archive = 'modlens'
} else {
    throw "This updater supports Forge 1.20.1 and NeoForge 1.21.1."
}

$game = @('minecraft', '.minecraft') |
    ForEach-Object { Join-Path $instance.FullName $_ } |
    Where-Object { Test-Path -LiteralPath (Join-Path $_ 'mods') -PathType Container } |
    Select-Object -First 1
if (-not $game) {
    throw "No Minecraft mods folder found inside $($instance.FullName)."
}

function Assert-GameClosed {
    $sessionFile = Join-Path $game 'modlens-session.json'
    if (Test-Path -LiteralPath $sessionFile -PathType Leaf) {
        $session = Get-Content -LiteralPath $sessionFile -Raw | ConvertFrom-Json
        $process = Get-Process -Id $session.pid -ErrorAction SilentlyContinue
        if ($process -and $process.ProcessName -in @('java', 'javaw')) {
            throw "Close Minecraft in '$($instance.Name)' before updating ModLens."
        }
    }
}

Assert-GameClosed
$repo = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repo
try {
    & .\gradlew.bat ":${module}:build"
    if ($LASTEXITCODE -ne 0) { throw "The Gradle build failed with exit code $LASTEXITCODE." }
} finally {
    Pop-Location
}

$modVersion = Get-Content -LiteralPath (Join-Path $repo 'gradle.properties') |
    Where-Object { $_ -match '^mod_version=' } |
    ForEach-Object { ($_ -split '=', 2)[1].Trim() }
$jar = Get-Item -LiteralPath (Join-Path $repo "$module\build\libs\$archive-$modVersion.jar")
$mods = Join-Path $game 'mods'
$destination = Join-Path $mods $jar.Name
$otherJars = Get-ChildItem -LiteralPath $mods -File -Filter 'modlens-*.jar' |
    Where-Object { $_.Name -ne $jar.Name }
if ($otherJars) {
    throw "Remove or disable the other active ModLens JAR first ($($otherJars.Name -join ', '))."
}

Assert-GameClosed
$staged = Join-Path $mods ('.modlens-update-' + [guid]::NewGuid().ToString('N') + '.tmp')
try {
    Copy-Item -LiteralPath $jar.FullName -Destination $staged
    if (Test-Path -LiteralPath $destination -PathType Leaf) {
        [IO.File]::Replace($staged, $destination, [NullString]::Value)
    } else {
        [IO.File]::Move($staged, $destination)
    }
} finally {
    if (Test-Path -LiteralPath $staged -PathType Leaf) { Remove-Item -LiteralPath $staged }
}

Write-Host "Installed $($jar.Name) in $mods"
