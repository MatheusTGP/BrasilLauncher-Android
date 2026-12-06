//! Paridade das minas abandonadas contra o 1.0 original (`oracle/MineshaftOracle.java`, fixture `.local/fixtures/mineshaft.txt`):
//! - traçado: os inícios registrados numa grade de chunks, na ordem do `HashMap` do original, com cada peça (classe, caixa,
//!   orientação, profundidade e campos);
//! - mundo: um `World` com estruturas (só minas) carregado na mesma ordem do oráculo em volta de uma mina; blocos e metadados.
use mcr_v1_0::{
    mineshaft::{Kind, Mineshafts},
    structure::BBox,
    world::World,
};

fn fixture() -> Option<String> {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/mineshaft.txt");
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

#[test]
fn mineshaft_layout_matches_original() {
    let Some(text) = fixture() else { return };
    let mut seeds: Vec<i64> = Vec::new();
    for line in text.lines().filter(|l| l.starts_with("L ")) {
        let seed: i64 = line.split(' ').nth(1).unwrap().parse().unwrap();
        if !seeds.contains(&seed) {
            seeds.push(seed);
        }
    }
    let mut checked = 0;
    for seed in seeds {
        let mut m = Mineshafts::default();
        let mut x = 70;
        while x <= 130 {
            let mut z = 70;
            while z <= 130 {
                m.register(seed, x, z);
                z += 3;
            }
            x += 3;
        }
        let ours: Vec<String> = m
            .starts
            .order()
            .into_iter()
            .map(|i| {
                let key = m.starts.key_at(i);
                let s = m.starts.get_at(i);
                let mut out = format!("L {seed} {} {} {}", key as i32, (key >> 32) as i32, bx(&s.bb));
                for p in &s.pieces {
                    let (class, extra) = match &p.kind {
                        Kind::Room { .. } => ("uk", "-".to_string()),
                        Kind::Corridor { rails, spiders, sections, .. } => ("aba", format!("{},{},{}", *rails as u8, *spiders as u8, sections)),
                        Kind::Crossing { dir, .. } => ("id", dir.to_string()),
                        Kind::Stairs => ("ra", "-".to_string()),
                    };
                    out += &format!(" {class}:{}:{}:{}:{extra}", bx(&p.frame.bb), p.frame.orient, p.depth);
                }
                out
            })
            .collect();
        let theirs: Vec<&str> = text.lines().filter(|l| l.starts_with(&format!("L {seed} "))).collect();
        assert_eq!(ours.len(), theirs.len(), "semente {seed}: número de minas");
        for (a, b) in ours.iter().zip(&theirs) {
            assert_eq!(a, b, "semente {seed}");
            checked += 1;
        }
    }
    eprintln!("{checked} minas com o traçado idêntico ao original");
    assert!(checked > 0);
}

#[test]
fn mineshaft_world_matches_original() {
    let Some(text) = fixture() else { return };
    let mut world: Option<World> = None;
    let (mut same, mut total, mut meta_same) = (0usize, 0usize, 0usize);
    let mut shaft_blocks = 0usize;
    let mut by_block = std::collections::BTreeMap::<(u8, u8), usize>::new();
    let mut by_meta = std::collections::BTreeMap::<(u8, u8, u8), usize>::new();
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        match f[0] {
            "W" => {
                let seed: i64 = f[1].parse().unwrap();
                let (x0, z0, x1, z1): (i32, i32, i32, i32) = (f[2].parse().unwrap(), f[3].parse().unwrap(), f[4].parse().unwrap(), f[5].parse().unwrap());
                let mut w = World::new(seed);
                w.structures = true;
                // o oráculo das minas desliga vilas e fortalezas (`MinesOnly`)
                let g = w.structure_gens.as_mut().unwrap();
                g.villages_on = false;
                g.strongholds_on = false;
                for x in x0..=x1 {
                    for z in z0..=z1 {
                        w.load(x, z);
                    }
                }
                world = Some(w);
            }
            "C" => {
                let w = world.as_ref().unwrap();
                let (cx, cz): (i32, i32) = (f[2].parse().unwrap(), f[3].parse().unwrap());
                let c = w.chunk(cx, cz).unwrap();
                let (blocks, meta) = (unhex(f[4]), unhex(f[5]));
                for i in 0..blocks.len() {
                    total += 1;
                    let (a, b) = (c.blocks[i], blocks[i]);
                    if matches!(b, 5 | 30 | 66 | 85) {
                        shaft_blocks += 1;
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
    eprintln!("blocos de mina no original (tábuas, teias, trilhos, cercas): {shaft_blocks}");
    eprintln!("{:.4}% dos blocos iguais ({same} de {total}); metadado igual em {meta_same} deles", same as f64 * 100.0 / total as f64);
    for ((a, b), n) in top.iter().take(12) {
        eprintln!("  bloco: nós {a:>3} → original {b:>3}: {n}");
    }
    for ((id, a, b), n) in topm.iter().take(12) {
        eprintln!("  metadado do bloco {id}: nós {a} → original {b}: {n}");
    }
    assert!(shaft_blocks > 1000, "a janela do oráculo não pegou mina nenhuma");
    // Sobram ~11 blocos de lava (0,0001%) em 3 chunks, numa cascata de fontes no modo de tique imediato; trava em 20.
    assert!(total - same <= 20, "blocos diferentes do original: {}", total - same);
    assert!(same - meta_same <= 40, "metadados diferentes do original: {}", same - meta_same);
}
