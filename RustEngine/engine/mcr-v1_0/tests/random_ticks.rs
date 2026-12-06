//! Ticks aleatórios: folhas secam sem tronco, grama se espalha pela terra com luz e morre sob um bloco, plantações crescem.
use mcr_v1_0::world::World;

fn world() -> World {
    let mut w = World::new(12345);
    for x in 0..=5 {
        for z in 0..=5 {
            w.load(x, z);
        }
    }
    // o `ry.w` (sorteio dos ticks) também é gasto pela geração (lava das fontes, itens soltos): semente fixa para o teste não
    // depender dela
    w.rng = mcr_core::jrandom::JavaRandom::new(0);
    // chão de pedra plano e ar por cima, numa região em volta de (40, 40)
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

#[test]
fn leaves_without_a_log_decay_and_leaves_with_one_stay() {
    let mut w = world();
    // duas árvores pequenas: uma com tronco que vamos tirar, outra intacta
    for (cx, remove) in [(34, true), (46, false)] {
        for y in 64..=66 {
            w.set_block_meta_hooked(cx, y, 40, 17, 0);
        }
        for dx in -2..=2 {
            for dz in -2..=2 {
                for y in 66..=68 {
                    if w.block(cx + dx, y, 40 + dz) == 0 {
                        w.set_block_meta_hooked(cx + dx, y, 40 + dz, 18, 0);
                    }
                }
            }
        }
        if remove {
            for y in 64..=66 {
                w.set_block_notify(cx, y, 40, 0); // quebrar o tronco marca as folhas
            }
        }
    }
    let count = |w: &mut World, cx: i32| (-3..=3).flat_map(|dx| (-3..=3).flat_map(move |dz| (64..=69).map(move |y| (dx, y, dz)))).filter(|&(dx, y, dz)| w.block(cx + dx, y, 40 + dz) == 18).count();
    let (before_a, before_b) = (count(&mut w, 34), count(&mut w, 46));
    assert!(before_a > 40 && before_b > 40);
    for t in 0..35000 {
        w.time = 1000 + t;
        w.tick_chunks((2, 2));
    }
    assert_eq!(count(&mut w, 34), 0, "as folhas sem tronco têm de secar");
    assert!(count(&mut w, 46) > 0, "as folhas com tronco ficam");
}

#[test]
fn grass_spreads_to_lit_dirt_and_dies_under_a_roof() {
    let mut w = world();
    // uma faixa de terra com um canteiro de grama no meio e um teto de pedra sobre um trecho
    for x in 36..=44 {
        w.set_block_meta_hooked(x, 63, 40, 3, 0);
    }
    w.set_block_meta_hooked(40, 63, 40, 2, 0);
    for x in 36..=38 {
        w.set_block_meta_hooked(x, 64, 40, 1, 0);
        w.set_block_meta_hooked(x, 65, 40, 1, 0);
    }
    w.set_block_meta_hooked(37, 63, 40, 2, 0); // grama no escuro, sob a pedra
    // é sorteio: com 60.000 tiques a grama alcança a terra iluminada com folga
    for t in 0..60000 {
        w.time = 1000 + t;
        w.tick_chunks((2, 2));
    }
    let lit_grass = (39..=44).filter(|&x| w.block(x, 63, 40) == 2).count();
    assert!(lit_grass >= 2, "a grama deve ter se espalhado, só {lit_grass} de 6");
    assert_eq!(w.block(37, 63, 40), 3, "a grama sob a pedra vira terra");
}

