//! Paridade dos líquidos: cenários de água e lava rodados no `ry` original (ticks agendados de verdade) contra `World::run_scheduled`
//! do Rust. A cada tique, as células que mudaram (id e metadado) numa região em volta têm de ser exatamente as do original.
use std::collections::BTreeSet;

use mcr_v1_0::world::World;

const R: i32 = 14;
const Y0: i32 = 58;
const Y1: i32 = 78;

fn snapshot(w: &mut World, ox: i32, oz: i32) -> Vec<(i32, i32, i32, u8, u8)> {
    let mut v = Vec::new();
    for x in -R..=R {
        for y in Y0..=Y1 {
            for z in -R..=R {
                v.push((ox + x, y, oz + z, w.block(ox + x, y, oz + z), w.meta(ox + x, y, oz + z)));
            }
        }
    }
    v
}

#[test]
fn fluids_match_the_original_tick_by_tick() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/fluids.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem fixture ({}): rode tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut w = World::new(12345);
    for x in 0..=5 {
        for z in 0..=5 {
            w.load(x, z);
        }
    }
    let (mut ox, mut oz) = (0, 0);
    let mut before: Vec<(i32, i32, i32, u8, u8)> = Vec::new();
    let mut expected: BTreeSet<(i32, i32, i32, u8, u8)> = BTreeSet::new();
    let mut remaining_ticks = 0;
    let (mut ticks_total, mut changes_total, mut scenarios) = (0, 0, 0);
    for (n, line) in text.lines().enumerate() {
        let p: Vec<&str> = line.split_whitespace().collect();
        let num = |i: usize| p[i].parse::<i64>().unwrap();
        match p[0] {
            "Z" => {
                scenarios += 1;
                w.rng = mcr_core::jrandom::JavaRandom::new(num(1));
                ox = num(2) as i32;
                oz = num(3) as i32;
            }
            "F" => {
                for x in num(1) as i32..=num(4) as i32 {
                    for y in num(2) as i32..=num(5) as i32 {
                        for z in num(3) as i32..=num(6) as i32 {
                            w.set_block_meta_hooked(x, y, z, num(7) as u8, 0);
                        }
                    }
                }
            }
            "B" => {
                w.set_block_meta_hooked(num(1) as i32, num(2) as i32, num(3) as i32, num(4) as u8, num(5) as u8);
            }
            "G" => {
                w.set_block_notify(num(1) as i32, num(2) as i32, num(3) as i32, num(4) as u8);
            }
            "M" => {
                w.set_block_meta_notify(num(1) as i32, num(2) as i32, num(3) as i32, num(4) as u8, num(5) as u8);
            }
            "C" => {
                w.clear_scheduled();
                w.time = 1000;
                before = snapshot(&mut w, ox, oz);
            }
            "T" => {
                remaining_ticks = num(1);
            }
            "R" => {
                expected.insert((num(1) as i32, num(2) as i32, num(3) as i32, num(4) as u8, num(5) as u8));
            }
            "E" => {
                assert!(remaining_ticks > 0, "linha {n}");
                remaining_ticks -= 1;
                w.time += 1;
                w.run_scheduled();
                let after = snapshot(&mut w, ox, oz);
                let actual: BTreeSet<_> = after.iter().zip(before.iter()).filter(|(a, b)| a != b).map(|(a, _)| *a).collect();
                assert_eq!(actual, expected, "cenário {scenarios}, linha {n}: células mudadas diferentes do original");
                changes_total += actual.len();
                ticks_total += 1;
                before = after;
                expected.clear();
            }
            _ => panic!("linha desconhecida: {line}"),
        }
    }
    eprintln!("{scenarios} cenários, {ticks_total} tiques, {changes_total} mudanças idênticas");
    assert!(scenarios >= 9 && changes_total > 100);
}
