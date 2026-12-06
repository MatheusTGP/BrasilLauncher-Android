//! Paridade das vilas e fortalezas (e do mundo com TODAS as estruturas) contra o 1.0 original (`oracle/StructureOracle.java`,
//! fixture `.local/fixtures/structures.txt`):
//! - traçado: os inícios registrados numa grade de chunks, na ordem do `HashMap` do original, com cada peça (classe, caixa,
//!   orientação, profundidade);
//! - mundo: um `World` com "Generate Structures" carregado em volta de uma vila e de uma fortaleza; blocos e metadados.
use mcr_v1_0::{
    stronghold::Strongholds,
    structure::BBox,
    village::Villages,
    world::World,
};

fn fixture() -> Option<String> {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/structures.txt");
    match std::fs::read_to_string(&path) {
        Ok(t) => Some(t),
        Err(_) => {
            eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
            None
        }
    }
}

fn bx(b: &BBox) -> String {
    format!("{},{},{},{},{},{}", b.x0, b.y0, b.z0, b.x1, b.y1, b.z1)
}

fn unhex(s: &str) -> Vec<u8> {
    (0..s.len() / 2).map(|i| u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).unwrap()).collect()
}

fn seeds(text: &str) -> Vec<i64> {
    let mut out = Vec::new();
    for line in text.lines().filter(|l| l.starts_with("L ")) {
        let seed: i64 = line.split(' ').nth(2).unwrap().parse().unwrap();
        if !out.contains(&seed) {
            out.push(seed);
        }
    }
    out
}

#[test]
fn village_and_stronghold_layouts_match_original() {
    let Some(text) = fixture() else { return };
    let mut checked = 0;
    for seed in seeds(&text) {
        let mut w = World::new(seed);
        let mut villages = Villages::default();
        let mut strongholds = Strongholds::default();
        let mut x = -64;
        while x <= 64 {
            let mut z = -64;
            while z <= 64 {
                villages.register(seed, x, z, &w.terrain, &mut w.rng);
                strongholds.register(seed, x, z, &w.terrain);
                z += 4;
            }
            x += 4;
        }
        let mut ours: Vec<String> = Vec::new();
        for i in villages.starts.order() {
            let key = villages.starts.key_at(i);
            let s = villages.starts.get_at(i);
            let mut out = format!("L village {seed} {} {} {} {}", key as i32, (key >> 32) as i32, bx(&s.bb), s.valid as u8);
            for p in &s.pieces {
                out += &format!(" {}:{}:{}:{}", p.class_name(), bx(&p.frame.bb), p.frame.orient, p.depth);
            }
            ours.push(out);
        }
        for i in strongholds.map.starts.order() {
            let key = strongholds.map.starts.key_at(i);
            let s = strongholds.map.starts.get_at(i);
            let mut out = format!("L stronghold {seed} {} {} {} 1", key as i32, (key >> 32) as i32, bx(&s.bb));
            for (k, p) in s.pieces.iter().enumerate() {
                out += &format!(" {}:{}:{}:{}", p.class_name(k), bx(&p.frame.bb), p.frame.orient, p.depth);
            }
            ours.push(out);
        }
        let theirs: Vec<&str> = text.lines().filter(|l| l.starts_with("L ") && l.split(' ').nth(2) == Some(&seed.to_string())).collect();
        assert_eq!(ours.len(), theirs.len(), "semente {seed}: número de estruturas");
        for (a, b) in ours.iter().zip(&theirs) {
            assert_eq!(a, b, "semente {seed}");
            checked += 1;
        }
    }
    eprintln!("{checked} vilas e fortalezas com o traçado idêntico ao original");
    assert!(checked > 0);
}

#[test]
fn world_with_all_structures_matches_original() {
    let Some(text) = fixture() else { return };
    let mut world: Option<World> = None;
    let (mut same, mut total, mut meta_same) = (0usize, 0usize, 0usize);
    let mut structure_blocks = 0usize;
    let mut by_block = std::collections::BTreeMap::<(u8, u8), usize>::new();
    let mut by_meta = std::collections::BTreeMap::<(u8, u8, u8), usize>::new();
    let mut by_chunk = std::collections::BTreeMap::<(i64, i32, i32), usize>::new();
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        match f[0] {
            "W" => {
                let seed: i64 = f[1].parse().unwrap();
                let (x0, z0, x1, z1): (i32, i32, i32, i32) = (f[2].parse().unwrap(), f[3].parse().unwrap(), f[4].parse().unwrap(), f[5].parse().unwrap());
                let mut w = World::new(seed);
                w.structures = true;
                for x in x0..=x1 {
                    for z in z0..=z1 {
                        w.load(x, z);
                    }
                }
                world = Some(w);
            }
            "C" => {
                let w = world.as_ref().unwrap();
                let seed: i64 = f[1].parse().unwrap();
                let (cx, cz): (i32, i32) = (f[2].parse().unwrap(), f[3].parse().unwrap());
                let c = w.chunk(cx, cz).unwrap();
                let (blocks, meta) = (unhex(f[4]), unhex(f[5]));
                for i in 0..blocks.len() {
                    total += 1;
                    let (a, b) = (c.blocks[i], blocks[i]);
                    if matches!(b, 98 | 97 | 47 | 64 | 71 | 101 | 102 | 120 | 53 | 59 | 60) {
                        structure_blocks += 1;
                    }
                    let (ma, mb) = (c.meta.get(i >> 11, i & 127, (i >> 7) & 15), (meta[i >> 1] >> ((i & 1) * 4)) & 15);
                    if a == b {
                        same += 1;
                        if ma == mb {
                            meta_same += 1;
                        } else {
                            *by_meta.entry((b, ma, mb)).or_default() += 1;
                        }
                    } else {
                        *by_block.entry((a, b)).or_default() += 1;
                        *by_chunk.entry((seed, cx, cz)).or_default() += 1;
                        if std::env::var("PRINT_DIFFS").is_ok() {
                            eprintln!("diff chunk {cx},{cz} ({},{},{}) nós {a} original {b} meta {ma} {mb}", cx * 16 + (i >> 11) as i32, i & 127, cz * 16 + ((i >> 7) & 15) as i32);
                        }
                    }
                }
            }
            _ => {}
        }
    }
    let mut top: Vec<_> = by_block.into_iter().collect();
    top.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
    let mut topm: Vec<_> = by_meta.into_iter().collect();
    topm.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
    let mut topc: Vec<_> = by_chunk.into_iter().collect();
    topc.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
    eprintln!("blocos de vila/fortaleza no original: {structure_blocks}");
    eprintln!("{:.4}% dos blocos iguais ({same} de {total}); metadado igual em {meta_same} deles", same as f64 * 100.0 / total as f64);
    for ((a, b), n) in top.iter().take(14) {
        eprintln!("  bloco: nós {a:>3} → original {b:>3}: {n}");
    }
    for ((id, a, b), n) in topm.iter().take(10) {
        eprintln!("  metadado do bloco {id}: nós {a} → original {b}: {n}");
    }
    for ((s, x, z), n) in topc.iter().take(if std::env::var("ALL_CHUNKS").is_ok() { 10000 } else { 6 }) {
        eprintln!("  chunk {s} {x},{z}: {n}");
    }
    assert!(structure_blocks > 1000, "as janelas do oráculo não pegaram estrutura nenhuma");
    // Sobram ~41 blocos de água (0,0002%) em duas cascatas de fontes dentro de cavernas, com o sorteio idêntico; trava em 60.
    assert!(total - same <= 60, "blocos diferentes do original: {}", total - same);
    assert!(same - meta_same <= 30, "metadados diferentes do original: {}", same - meta_same);
}
