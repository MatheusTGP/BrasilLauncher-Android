//! Paridade das receitas: 6.000 grades (2×2 e 3×3, metade montada a partir de receitas reais) contra `sl.a(lm)` do jogo original.
use mcr_core::inventory::ItemStack;
use mcr_v1_0::recipes::{craft, Grid};

#[test]
fn crafting_matches_the_original_crafting_manager() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/recipes.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem fixture ({}): rode tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let (mut total, mut hits) = (0, 0);
    for (n, line) in text.lines().enumerate() {
        let (left, right) = line.split_once(" => ").expect("linha");
        let mut parts = left.split(' ');
        let width: usize = parts.next().unwrap().parse().unwrap();
        let cells: Vec<Option<ItemStack>> = parts
            .map(|c| {
                (c != "-").then(|| {
                    let (id, dmg) = c.split_once(':').unwrap();
                    ItemStack::new(id.parse().unwrap(), 1, dmg.parse().unwrap())
                })
            })
            .collect();
        let expected = (right != "none").then(|| {
            let v: Vec<i32> = right.split(':').map(|x| x.parse().unwrap()).collect();
            ItemStack::new(v[0] as u16, v[1], v[2])
        });
        let got = craft(&Grid { width, cells: &cells });
        assert_eq!(got, expected, "grade {n}: {line}");
        total += 1;
        hits += expected.is_some() as i32;
    }
    eprintln!("{total} grades idênticas, {hits} com resultado");
    assert!(total >= 5000 && hits > 1500);
}
