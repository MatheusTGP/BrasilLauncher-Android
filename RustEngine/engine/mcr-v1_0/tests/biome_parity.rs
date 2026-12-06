//! Paridade das camadas de biomas com `jx.a(seed)` do Minecraft 1.0 original.
//! Casos de `.local/fixtures/biomes.txt` (oracle/BiomeOracle.java); sem o arquivo o teste é ignorado.
use mcr_v1_0::genlayer;

#[test]
fn biome_layers_match_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/biomes.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut cases = 0;
    for line in text.lines() {
        let f: Vec<i64> = line.split(' ').map(|s| s.parse().unwrap()).collect();
        let (seed, layer, x, z, w, h) = (f[0], f[1], f[2] as i32, f[3] as i32, f[4] as i32, f[5] as i32);
        let layers = genlayer::build(seed);
        let node = match layer {
            0 => &layers.generation,
            1 => &layers.block,
            2 => &layers.temperature,
            _ => &layers.rainfall,
        };
        let got = node.lock().unwrap().get(x, z, w, h);
        let expected: Vec<i32> = f[6..].iter().map(|v| *v as i32).collect();
        assert_eq!(&got[..expected.len()], &expected[..], "seed {seed} camada {layer} janela {x},{z} {w}x{h}");
        cases += 1;
    }
    assert!(cases > 0);
    eprintln!("{cases} casos de biomas idênticos ao jogo original");
}
