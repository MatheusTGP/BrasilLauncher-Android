//! Paridade do gerador de terreno com `xj` do Minecraft 1.0 original (etapas "terrain" e "surface").
//! Casos de `.local/fixtures/terrain.txt` (oracle/TerrainOracle.java); sem o arquivo o teste é ignorado.
use mcr_v1_0::terrain::Terrain;

fn unhex(s: &str) -> Vec<u8> {
    (0..s.len() / 2).map(|i| u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).unwrap()).collect()
}

fn first_diff(a: &[u8], b: &[u8]) -> String {
    match a.iter().zip(b).position(|(x, y)| x != y) {
        Some(i) => format!("primeira diferença em x={} z={} y={}: rust {} != original {}", i >> 11, (i >> 7) & 15, i & 127, a[i], b[i]),
        None => "iguais".into(),
    }
}

#[test]
fn terrain_and_surface_match_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/terrain.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut cases = 0;
    let (mut carved_caves, mut carved_ravines) = (0usize, 0usize);
    let mut generator: Option<(i64, Terrain)> = None;
    let mut work: Vec<u8> = Vec::new();
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        let (seed, cx, cz, stage): (i64, i32, i32, &str) = (f[0].parse().unwrap(), f[1].parse().unwrap(), f[2].parse().unwrap(), f[3]);
        if generator.as_ref().map(|g| g.0) != Some(seed) {
            generator = Some((seed, Terrain::new(seed)));
        }
        let terrain = &mut generator.as_mut().unwrap().1;
        let expected = unhex(f[4]);
        if stage == "terrain" {
            terrain.seed_chunk(cx, cz);
            work = terrain.shape(cx, cz);
        } else if stage == "surface" {
            let biomes = terrain.block_biomes(cx, cz);
            terrain.surface(cx, cz, &mut work, &biomes);
        } else if stage == "caves" {
            let before = work.clone();
            terrain.caves(seed, cx, cz, &mut work);
            carved_caves += before.iter().zip(&work).filter(|(a, b)| a != b).count();
        } else {
            let before = work.clone();
            terrain.ravines(seed, cx, cz, &mut work);
            carved_ravines += before.iter().zip(&work).filter(|(a, b)| a != b).count();
        }
        assert!(work == expected, "seed {seed} chunk {cx},{cz} etapa {stage}: {}", first_diff(&work, &expected));
        cases += 1;
    }
    assert!(cases > 0);
    eprintln!("{cases} etapas idênticas ao jogo original (blocos escavados: {carved_caves} por cavernas, {carved_ravines} por ravinas)");
    assert!(carved_caves > 0, "o teste não exercitou as cavernas");
}
