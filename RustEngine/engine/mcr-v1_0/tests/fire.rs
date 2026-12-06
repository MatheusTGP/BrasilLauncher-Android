//! Fogo: queima madeira, se espalha pelas vizinhas e acaba; sem combustível apaga sozinho.
use mcr_v1_0::world::World;

fn world() -> World {
    let mut w = World::new(12345);
    for x in 0..=5 {
        for z in 0..=5 {
            w.load(x, z);
        }
    }
    for x in 28..=52 {
        for z in 28..=52 {
            for y in 50..=63 {
                w.set_block_meta_hooked(x, y, z, 1, 0);
            }
            for y in 64..=127 {
                w.set_block_meta_hooked(x, y, z, 0, 0);
            }
        }
    }
    w
}

fn run(w: &mut World, ticks: i64) {
    for t in 1..=ticks {
        w.time += 1;
        let _ = t;
        w.run_scheduled();
    }
}

#[test]
fn fire_on_bare_stone_goes_out() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 51, 0);
    run(&mut w, 4000);
    assert_eq!(w.block(40, 64, 40), 0, "o fogo sem combustível devia apagar");
}

#[test]
fn fire_burns_a_wooden_hut_down() {
    let mut w = world();
    // uma parede de tábuas 5×3 em cima da pedra
    for x in 38..=42 {
        for y in 64..=66 {
            w.set_block_meta_hooked(x, y, 40, 5, 0);
        }
    }
    w.set_block_meta_hooked(40, 64, 39, 51, 0);
    run(&mut w, 8000);
    let planks: usize = (38..=42).flat_map(|x| (64..=66).map(move |y| (x, y))).filter(|&(x, y)| w.block(x, y, 40) == 5).count();
    assert!(planks < 15, "o fogo não queimou nada: {planks} tábuas sobraram");
}
