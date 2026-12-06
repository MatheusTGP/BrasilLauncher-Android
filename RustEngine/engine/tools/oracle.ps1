# Prepara o ambiente de paridade do 1.0 na máquina do desenvolvedor (nada disso entra no repositório; .local/ é ignorado):
#   1. baixa o cliente 1.0 dos servidores oficiais da Mojang e confere o SHA-1 do manifesto;
#   2. baixa o decompilador Vineflower (hash fixado) e decompila o cliente em .local/minecraft/1.0/src (só para LER);
#   3. compila os oráculos Java (oracle/*.java) contra o jar original e gera os fixtures em .local/fixtures.
# Depois: cargo test -p mcr-core --test noise_parity
$ErrorActionPreference = 'Stop'
$engine = Split-Path $PSScriptRoot -Parent
$local = Join-Path $engine '.local'
$mc = Join-Path $local 'minecraft\1.0'
$tools = Join-Path $local 'tools'
$jdk = if ($env:MCR_JDK) { $env:MCR_JDK } else { Split-Path (Get-Command java).Source -Parent }
New-Item -ItemType Directory $mc, $tools, "$local\oracle", "$local\fixtures" -Force | Out-Null

if (-not (Test-Path "$mc\client.jar")) {
    $manifest = Invoke-RestMethod 'https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'
    $version = Invoke-RestMethod (($manifest.versions | Where-Object id -eq '1.0').url)
    Invoke-WebRequest $version.downloads.client.url -OutFile "$mc\client.jar"
    if ((Get-FileHash "$mc\client.jar" -Algorithm SHA1).Hash.ToLower() -ne $version.downloads.client.sha1) { throw 'SHA-1 do client.jar não confere' }
}

$vf = "$tools\vineflower.jar"
if (-not (Test-Path $vf)) {
    Invoke-WebRequest 'https://github.com/Vineflower/vineflower/releases/download/1.12.0/vineflower-1.12.0.jar' -OutFile $vf
    if ((Get-FileHash $vf -Algorithm SHA256).Hash.ToLower() -ne '1dfcfe974395734fa467ce620661c7623d05ba83670de0529b1fbd63ff548b9d') { throw 'SHA-256 do Vineflower não confere' }
}
if (-not (Test-Path "$mc\src")) {
    New-Item -ItemType Directory "$mc\src" | Out-Null
    & "$jdk\java.exe" -jar $vf -dgs=1 -hdc=0 "$mc\client.jar" "$mc\src"
}

& "$jdk\javac.exe" -nowarn -cp "$mc\client.jar" -d "$local\oracle" (Get-ChildItem "$engine\oracle\*.java").FullName
$cp = "$local\oracle;$mc\client.jar"
& "$jdk\java.exe" -cp $cp NoiseOracle "$local\fixtures\noise.txt"
& "$jdk\java.exe" -cp $cp BiomeOracle "$local\fixtures\biomes.txt"
& "$jdk\java.exe" -cp $cp TerrainOracle "$local\fixtures\terrain.txt"
& "$jdk\java.exe" -cp $cp LightOracle "$local\fixtures\light_init.txt"
& "$jdk\java.exe" -cp $cp MathOracle "$local\fixtures\sin_table.txt"
& "$jdk\java.exe" -cp $cp WorldOracle "$local\fixtures\world_nofeatures.txt" false
& "$jdk\java.exe" -cp $cp MineshaftOracle "$local\fixtures\mineshaft.txt"
& "$jdk\java.exe" -cp $cp StructureOracle "$local\fixtures\structures.txt"
# gera o código Rust da tabela de blocos (arquivo versionado; só números por id)
& "$jdk\java.exe" -cp $cp BlockDataOracle "$engine\mcr-v1_0\src\block_data.rs"
& "$jdk\java.exe" -cp $cp ItemDataOracle "$engine\mcr-v1_0\src\item_data.rs"
& "$jdk\java.exe" -cp $cp RecipeOracle "$engine\mcr-v1_0\src\recipe_data.rs" "$local\fixtures\recipes.txt"
& "$jdk\java.exe" -cp $cp FluidOracle "$local\fixtures\fluids.txt"
& "$jdk\java.exe" -cp $cp SmeltOracle "$engine\mcr-v1_0\src\smelt_data.rs"
& "$jdk\java.exe" -cp $cp HandOracle "$engine\mcr-v1_0\src\hand_data.rs"
Write-Host 'Fixtures prontos em' "$local\fixtures"

& "$jdk\java.exe" -cp $cp CreativeOracle "$engine\mcr-v1_0\src\creative_data.rs"
