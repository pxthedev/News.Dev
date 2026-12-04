[CmdletBinding()]
param(
    [ValidatePattern('^[a-z0-9]([a-z0-9-]*[a-z0-9])?$')]
    [string]$Subdomain = 'appnewsai',
    [switch]$IncludeLocalEnv,
    # Build web do Flutter (flutter build web --base-href /app/), servido em /app/ como PWA.
    [string]$WebDir
)

$ErrorActionPreference = 'Stop'
$backend = Split-Path -Parent $PSScriptRoot
if (-not $WebDir) { $WebDir = Join-Path (Split-Path -Parent $backend) 'radar/build/web' }
$envFile = Join-Path $backend '.env'
if ($IncludeLocalEnv -and -not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    throw 'backend/.env não encontrado.'
}

Push-Location $backend
try {
    & mvn -q -DskipTests '-Dbackend.jar.name=radar-api-discloud' package
    if ($LASTEXITCODE -ne 0) { throw 'Falha ao compilar o backend.' }
} finally { Pop-Location }

$jarPath = Join-Path $backend 'target/radar-api-discloud.jar'
$outputDir = Join-Path (Split-Path -Parent $backend) 'artifacts/discloud'
New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
$zipName = if ($IncludeLocalEnv) { 'NewsHertz-discloud-privado.zip' } else { 'NewsHertz-discloud.zip' }
$outputPath = Join-Path $outputDir $zipName
$config = (Get-Content -Raw -LiteralPath (Join-Path $backend 'discloud.config')) -replace '(?m)^ID=[^\r\n]*', "ID=$Subdomain"

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open($outputPath, [IO.Compression.ZipArchiveMode]::Update)
try {
    foreach ($entry in @($archive.Entries)) { $entry.Delete() }
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $jarPath, 'app.jar') | Out-Null
    $writer = [IO.StreamWriter]::new($archive.CreateEntry('discloud.config').Open())
    try { $writer.Write($config) } finally { $writer.Dispose() }
    if (Test-Path -LiteralPath (Join-Path $WebDir 'index.html') -PathType Leaf) {
        $webRoot = (Resolve-Path -LiteralPath $WebDir).Path.TrimEnd('\', '/')
        foreach ($file in Get-ChildItem -LiteralPath $webRoot -Recurse -File) {
            $relative = $file.FullName.Substring($webRoot.Length + 1).Replace('\', '/')
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $file.FullName, "web/$relative") | Out-Null
        }
    } else {
        Write-Warning "Sem build web em ${WebDir}: o pacote vai sem o PWA (/app/)."
    }
    if ($IncludeLocalEnv) {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $envFile, '.env') | Out-Null
    }
} finally { $archive.Dispose() }
Write-Output "Pacote gerado: $outputPath"
