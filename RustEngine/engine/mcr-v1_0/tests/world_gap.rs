//! Medidor de paridade do mundo COMPLETO do 1.0: carrega os chunks na mesma ordem do oráculo (`WorldOracle`), o que dispara a
//! população, e compara os blocos finais dos chunks do miolo. Mostra quanto falta (e o quê), sem falhar enquanto a população
//! não está toda portada. Fixture: `.local/fixtures/world_nofeatures.txt`.
use mcr_v1_0::world::World;

fn unhex(s: &str) -> Vec<u8> {
    (0..s.len() / 2).map(|i| u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).unwrap()).collect()
}

#[test]
fn how_far_is_the_full_world() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/world_nofeatures.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; medidor ignorado", path.display());
        return;
    };
    let mut worlds: std::collections::HashMap<i64, World> = Default::default();
    let (mut same, mut total) = (0usize, 0usize);
    let mut by_block = std::collections::BTreeMap::<(u8, u8), usize>::new();
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        let (seed, cx, cz): (i64, i32, i32) = (f[0].parse().unwrap(), f[1].parse().unwrap(), f[2].parse().unwrap());
        let world = worlds.entry(seed).or_insert_with(|| {
            let mut w = World::new(seed);
            for x in -1..=4 {
                for z in -1..=4 {
                    w.load(x, z);
                }
            }
            w
        });
        let ours = &world.chunk(cx, cz).unwrap().blocks;
        let theirs = unhex(f[4]);
        if std::env::var("PRINT_DIFFS").is_ok() {
            for (i, (a, b)) in ours.iter().zip(&theirs).enumerate() {
                if a != b {
                    eprintln!("diff seed {seed} chunk {cx},{cz} mundo=({},{},{}) nós {a} original {b}", cx * 16 + (i >> 11) as i32, i & 127, cz * 16 + ((i >> 7) & 15) as i32);
                }
            }
        }
        for (a, b) in ours.iter().zip(&theirs) {
            total += 1;
            if a == b {
                same += 1;
            } else {
                *by_block.entry((*a, *b)).or_default() += 1;
            }
        }
    }
    let mut top: Vec<_> = by_block.into_iter().collect();
    top.sort_by_key(|(_, n)| std::cmp::Reverse(*n));
    eprintln!("{:.3}% dos blocos já são iguais ao mundo original completo ({} de {})", same as f64 * 100.0 / total as f64, same, total);
    for ((ours, theirs), n) in top.iter().take(14) {
        eprintln!("  nós {ours:>3} → original {theirs:>3}: {n} blocos");
    }
    // Trava de regressão: o mundo completo (sem estruturas) é idêntico ao original.
    assert_eq!(same, total, "o mundo ficou diferente do original: {same} de {total}");
}
