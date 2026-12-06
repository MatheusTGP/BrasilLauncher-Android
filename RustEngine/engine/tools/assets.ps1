# Baixa os sons e as músicas do 1.0 dos servidores oficiais da Mojang (índice de recursos "pre-1.6"), conferindo o SHA-1 de cada arquivo.
# Os arquivos ficam em .local/assets (ignorado pelo git): o motor não distribui nenhum recurso do Minecraft.
$ErrorActionPreference = 'Stop'
$engine = Split-Path $PSScriptRoot -Parent
$root = Join-Path $engine '.local\assets'
New-Item -ItemType Directory $root -Force | Out-Null

$manifest = Invoke-RestMethod 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
$version = Invoke-RestMethod (($manifest.versions | Where-Object id -eq '1.0').url)
$indexFile = Join-Path $root "$($version.assetIndex.id).json"
Invoke-WebRequest $version.assetIndex.url -OutFile $indexFile
$index = Get-Content $indexFile -Raw | ConvertFrom-Json

$wanted = $index.objects.PSObject.Properties | Where-Object { $_.Name -match '^(sound|newsound|music|newmusic)/' }
Write-Host "baixando $($wanted.Count) arquivos de som e música..."
$wanted | ForEach-Object -Parallel {
    $hash = $_.Value.hash
    $dest = Join-Path $using:root $_.Name
    if (-not (Test-Path $dest)) {
        New-Item -ItemType Directory (Split-Path $dest) -Force | Out-Null
        Invoke-WebRequest "https://resources.download.minecraft.net/$($hash.Substring(0, 2))/$hash" -OutFile $dest
        if ((Get-FileHash $dest -Algorithm SHA1).Hash.ToLower() -ne $hash) {
            Remove-Item $dest
            throw "SHA-1 não confere: $($_.Name)"
        }
    }
} -ThrottleLimit 8
Write-Host 'Sons prontos em' $root
