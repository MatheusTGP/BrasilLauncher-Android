//! Redstone: alavanca liga o pó, o pó abre a porta, a tocha inverte, o botão solta sozinho.
use mcr_v1_0::world::World;

fn world() -> World {
    let mut w = World::new(777);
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
    // a geração deixa ticks agendados (água acordada pelo gelo, fontes...): o teste começa com a agenda vazia
    w.clear_scheduled();
    w
}

fn run(w: &mut World, ticks: i64) {
    for _ in 0..ticks {
        w.time += 1;
        w.run_scheduled();
    }
}

#[test]
fn lever_powers_wire_that_opens_a_door() {
    let mut w = world();
    // alavanca na parede de um bloco, fio em linha, porta no fim
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(41, 64, 40, 69, 1); // presa ao bloco a oeste
    for x in 42..=48 {
        w.set_block_meta_notify(x, 64, 40, 55, 0);
    }
    w.set_block_meta_notify(49, 64, 40, 64, 0);
    w.set_block_meta_notify(49, 65, 40, 64, 8);
    run(&mut w, 5);
    assert_eq!(w.meta(42, 64, 40), 0, "sem alavanca ligada, o fio fica apagado");
    assert_eq!(w.meta(49, 64, 40) & 4, 0);
    // liga
    w.set_block_meta_notify(41, 64, 40, 69, 1 | 8);
    run(&mut w, 5);
    assert_eq!(w.meta(42, 64, 40), 15);
    assert_eq!(w.meta(48, 64, 40), 9, "cai 1 por bloco");
    assert_ne!(w.meta(49, 64, 40) & 4, 0, "a porta devia abrir");
    // desliga
    w.set_block_meta_notify(41, 64, 40, 69, 1);
    run(&mut w, 5);
    assert_eq!(w.meta(48, 64, 40), 0);
    assert_eq!(w.meta(49, 64, 40) & 4, 0, "a porta devia fechar");
}

#[test]
fn button_releases_after_twenty_ticks() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(41, 64, 40, 77, 1 | 8);
    w.schedule_tick(41, 64, 40, 77, 20);
    run(&mut w, 10);
    assert_eq!(w.meta(41, 64, 40) & 8, 8);
    run(&mut w, 15);
    assert_eq!(w.meta(41, 64, 40) & 8, 0);
}

#[test]
fn lever_ignites_tnt_through_wire() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(41, 64, 40, 69, 1);
    w.set_block_meta_notify(42, 64, 40, 55, 0);
    w.set_block_meta_notify(43, 64, 40, 46, 0);
    w.set_block_meta_notify(41, 64, 40, 69, 1 | 8);
    assert_eq!(w.block(43, 64, 40), 0);
    assert_eq!(w.primed.len(), 1);
}

#[test]
fn torch_inverts_its_block() {
    let mut w = world();
    // bloco com tocha de redstone na lateral, alavanca ligando o bloco
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(41, 64, 40, 76, 1); // tocha acesa presa ao bloco 40
    run(&mut w, 5);
    assert_eq!(w.block(41, 64, 40), 76, "sem energia no bloco a tocha fica acesa");
    // alavanca no mesmo bloco (face norte) energiza o bloco
    w.set_block_meta_notify(40, 64, 39, 69, 4 | 8); // presa ao bloco a sul (z+1) = 40,64,40
    run(&mut w, 5);
    assert_eq!(w.block(41, 64, 40), 75, "bloco energizado apaga a tocha");
    w.set_block_meta_notify(40, 64, 39, 69, 4);
    run(&mut w, 5);
    assert_eq!(w.block(41, 64, 40), 76);
}

#[test]
fn piston_pushes_a_block_and_sticky_pulls_it_back() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    // pistão pegajoso voltado para leste (5), um bloco de terra na frente, alavanca ao lado
    w.set_block_meta_notify(41, 64, 40, 29, 5);
    w.set_block_meta_notify(42, 64, 40, 3, 0);
    w.set_block_meta_hooked(39, 64, 39, 1, 0);
    w.set_block_meta_notify(41, 64, 39, 55, 0);
    w.set_block_meta_notify(40, 64, 39, 69, 1 | 8);
    run(&mut w, 3);
    assert_eq!(w.block(42, 64, 40), 34, "a cabeça ocupa a frente");
    assert_eq!(w.block(43, 64, 40), 3, "o bloco foi empurrado");
    assert_eq!(w.meta(41, 64, 40) & 8, 8);
    w.set_block_meta_notify(40, 64, 39, 69, 1);
    run(&mut w, 3);
    assert_eq!(w.block(42, 64, 40), 3, "o pistão pegajoso puxou o bloco de volta");
    assert_eq!(w.block(43, 64, 40), 0);
}

#[test]
fn repeater_delays_and_passes_power() {
    let mut w = world();
    w.set_block_meta_hooked(40, 63, 40, 1, 0);
    // repetidor com entrada a oeste (meta 1): oeste (39) -> leste (41)
    w.set_block_meta_hooked(38, 64, 40, 1, 0);
    w.set_block_meta_notify(39, 64, 40, 55, 0);
    w.set_block_meta_notify(37, 64, 40, 69, 2 | 8);
    w.set_block_meta_notify(40, 64, 40, 93, 1);
    w.set_block_meta_notify(41, 64, 40, 55, 0);
    run(&mut w, 1);
    assert_eq!(w.block(40, 64, 40), 93, "ainda não ligou");
    run(&mut w, 4);
    assert_eq!(w.block(40, 64, 40), 94);
    assert_eq!(w.meta(41, 64, 40), 15);
}

#[test]
fn pressure_plate_powers_wire_while_stepped_on() {
    let mut w = world();
    w.set_block_meta_notify(40, 64, 40, 72, 0); // placa de madeira
    w.set_block_meta_notify(41, 64, 40, 55, 0);
    w.set_block_meta_notify(42, 64, 40, 55, 0);
    w.entities = vec![[40.5, 64.0, 40.5, 1.0]]; // um item em cima
    w.plates_tick();
    assert_eq!(w.meta(40, 64, 40), 1);
    assert_eq!(w.meta(42, 64, 40), 14);
    w.entities.clear();
    w.plates_tick();
    assert_eq!(w.meta(40, 64, 40), 0);
    assert_eq!(w.meta(42, 64, 40), 0);
    // a de pedra ignora itens
    w.set_block_meta_notify(40, 64, 40, 70, 0);
    w.entities = vec![[40.5, 64.0, 40.5, 1.0]];
    w.plates_tick();
    assert_eq!(w.meta(40, 64, 40), 0);
    w.entities = vec![[40.5, 64.0, 40.5, 0.0]];
    w.plates_tick();
    assert_eq!(w.meta(40, 64, 40), 1);
}

#[test]
fn bone_meal_grows_wheat_and_spreads_grass() {
    let mut w = world();
    w.set_block_meta_hooked(40, 63, 40, 60, 7);
    w.set_block_meta_hooked(40, 64, 40, 59, 0);
    assert!(w.bone_meal(40, 64, 40));
    assert!(w.meta(40, 64, 40) >= 2);
    for _ in 0..4 {
        w.bone_meal(40, 64, 40);
    }
    assert_eq!(w.meta(40, 64, 40), 7);
    assert!(!w.bone_meal(40, 64, 40), "trigo maduro não usa o osso");
    // um campo de grama
    for x in 44..=56 {
        for z in 36..=44 {
            w.set_block_meta_hooked(x, 63, z, 2, 0);
        }
    }
    assert!(w.bone_meal(50, 63, 40));
    let plants = (44..=56).flat_map(|x| (36..=44).map(move |z| (x, z))).filter(|&(x, z)| matches!(w.block(x, 64, z), 31 | 37 | 38)).count();
    assert!(plants > 5, "devia nascer grama alta: {plants}");
}

#[test]
fn a_sign_falls_when_its_support_goes_and_keeps_its_text() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(40, 65, 40, 63, 4);
    w.signs.insert((40, 65, 40), ["Ola".into(), "".into(), "".into(), "".into()]);
    run(&mut w, 2);
    assert_eq!(w.block(40, 65, 40), 63, "apoiada, a placa fica");
    w.set_block_notify(40, 64, 40, 0);
    assert_eq!(w.block(40, 65, 40), 0, "sem o bloco de baixo a placa cai");
    assert_eq!(w.broken.last().map(|b| b.3), Some(63));
    // na parede: meta 2 está presa ao bloco a sul (z+1)
    w.set_block_meta_hooked(50, 64, 41, 1, 0);
    w.set_block_meta_notify(50, 64, 40, 68, 2);
    assert_eq!(w.block(50, 64, 40), 68);
    w.set_block_notify(50, 64, 41, 0);
    assert_eq!(w.block(50, 64, 40), 0);
}

#[test]
fn a_powered_note_block_and_door_make_sounds_once() {
    let mut w = world();
    w.set_block_meta_hooked(40, 64, 40, 1, 0);
    w.set_block_meta_notify(41, 64, 40, 69, 1);
    w.set_block_meta_notify(42, 64, 40, 55, 0);
    w.set_block_meta_notify(43, 64, 40, 25, 7);
    w.sounds.clear();
    w.set_block_meta_notify(41, 64, 40, 69, 1 | 8);
    let notes: Vec<_> = w.sounds.iter().filter(|s| s.0.starts_with("note.")).collect();
    assert_eq!(notes.len(), 1, "o bloco musical toca uma vez ao ligar");
    assert_eq!(notes[0].0, "note.bd", "sobre pedra o timbre é o bumbo");
    w.set_block_meta_notify(41, 64, 40, 69, 1);
    w.set_block_meta_notify(41, 64, 40, 69, 1 | 8);
    assert_eq!(w.sounds.iter().filter(|s| s.0.starts_with("note.")).count(), 2, "e de novo ao religar");
}
