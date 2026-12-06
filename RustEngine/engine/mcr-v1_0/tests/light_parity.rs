//! Paridade do mapa de alturas e da luz do céu inicial de um chunk com `zx.c()` do 1.0 original (sem população).
//! Casos de `.local/fixtures/light_init.txt` (oracle/LightOracle.java).
use mcr_v1_0::light::initial_light;

fn unhex(s: &str) -> Vec<u8> {
    (0..s.len() / 2).map(|i| u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).unwrap()).collect()
}

#[test]
fn initial_light_matches_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/light_init.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut cases = 0;
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        let blocks = unhex(f[3]);
        let heights = unhex(f[4]);
        let sky = unhex(f[5]);
        let got = initial_light(&blocks);
        assert_eq!(&got.height_map[..], &heights[..], "mapa de alturas: {} {} {}", f[0], f[1], f[2]);
        assert!(got.sky.0 == sky, "luz do céu: {} {} {}", f[0], f[1], f[2]);
        cases += 1;
    }
    assert!(cases > 0);
    eprintln!("{cases} chunks com mapa de alturas e luz do céu idênticos ao original");
}
