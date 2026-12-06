//! Paridade do raio de seleção com `ry.a(fb, fb, false, false)` do 1.0 original num mundo real (8.000 segmentos).
//! Fixture: `.local/fixtures/raycast.txt` (oracle/RaycastOracle.java).
use mcr_v1_0::{interact::raycast, world::World};

fn f(s: &str) -> f64 {
    f64::from_bits(u64::from_str_radix(s, 16).unwrap())
}

#[test]
fn raycast_matches_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/raycast.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut worlds: std::collections::HashMap<i64, World> = Default::default();
    let (mut cases, mut hits) = (0, 0);
    for line in text.lines() {
        let p: Vec<&str> = line.split(' ').collect();
        let seed: i64 = p[0].parse().unwrap();
        let world = worlds.entry(seed).or_insert_with(|| {
            let mut w = World::new(seed);
            for x in -1..=4 {
                for z in -1..=4 {
                    w.load(x, z);
                }
            }
            w
        });
        let from = [f(p[1]), f(p[2]), f(p[3])];
        let to = [f(p[4]), f(p[5]), f(p[6])];
        let got = raycast(&*world, from, to);
        if p[7] == "N" {
            if let Some(h) = got {
                use mcr_v1_0::physics::BlockSource;
                panic!("caso {cases}: o original não acertou nada, nós acertamos {h:?}: bloco {} meta {}", world.block_at(h.x, h.y, h.z), world.meta_at(h.x, h.y, h.z));
            }
        } else {
            let want = (p[8].parse::<i32>().unwrap(), p[9].parse::<i32>().unwrap(), p[10].parse::<i32>().unwrap(), p[11].parse::<u8>().unwrap());
            let h = got.unwrap_or_else(|| panic!("caso {cases}: o original acertou {want:?}, nós não"));
            assert_eq!((h.x, h.y, h.z, h.face), want, "caso {cases}");
            let point = [f(p[12]), f(p[13]), f(p[14])];
            for i in 0..3 {
                assert_eq!(h.point[i].to_bits(), point[i].to_bits(), "caso {cases}: ponto {i}");
            }
            hits += 1;
        }
        cases += 1;
    }
    eprintln!("{cases} raios idênticos ao original ({hits} acertos)");
    assert!(hits > 1000, "poucos acertos para validar");
}
