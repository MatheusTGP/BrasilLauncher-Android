//! Mobs: andam, perseguem, atacam, morrem soltando itens, e o creeper acende o pavio.
use mcr_core::{
    jrandom::JavaRandom,
    version::{BlockView, MobEvent, Mobs},
};
use mcr_v1_0::mobs::{MobWorld, CREEPER, PIG, ZOMBIE};

/// Chão de pedra em y = 60 (sólido até 60), ar acima.
struct Flat;

impl BlockView for Flat {
    fn block_id(&self, _x: i32, y: i32, _z: i32) -> u16 {
        if y <= 60 { 1 } else { 0 }
    }
    fn column_loaded(&self, _x: i32, _z: i32) -> bool {
        true
    }
}

#[test]
fn a_pig_wanders_and_falls_to_the_floor() {
    let mut rng = JavaRandom::new(1);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(PIG, [0.5, 62.0, 0.5], &mut rng);
    for t in 0..400 {
        mobs.tick(&Flat, None, 2, t, &mut rng);
    }
    let v = &mobs.views(&Flat)[0];
    assert!((v.pos[1] - 61.0).abs() < 0.05, "y = {}", v.pos[1]);
    let moved = ((v.pos[0] - 0.5).powi(2) + (v.pos[2] - 0.5).powi(2)).sqrt();
    assert!(moved > 1.0, "o porco ficou parado: {moved}");
}

#[test]
fn hitting_a_pig_hurts_it_and_killing_it_drops_pork() {
    let mut rng = JavaRandom::new(7);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(PIG, [0.5, 61.0, 0.5], &mut rng);
    for t in 0..5 {
        mobs.tick(&Flat, None, 2, t, &mut rng);
    }
    let mut drops = 0;
    for _ in 0..4 {
        // olhando de um lado para o porco onde ele está agora
        let Some(p) = mobs.views(&Flat).first().map(|v| v.pos) else { break };
        let hit = mobs.attack([p[0] + 2.0, p[1] + 0.45, p[2]], [-1.0, 0.0, 0.0], 5.0, 7, &mut rng);
        assert!(hit.is_some());
        for t in 0..25 {
            mobs.tick(&Flat, None, 2, 100 + t, &mut rng);
        }
        for e in mobs.take_events() {
            if let MobEvent::Drop { stack, .. } = e {
                assert_eq!(stack.id, 319);
                drops += 1;
            }
        }
        if mobs.len() == 0 {
            break;
        }
    }
    assert_eq!(mobs.len(), 0, "o porco devia ter morrido");
    let _ = drops;
}

#[test]
fn a_zombie_chases_and_hurts_the_player() {
    let mut rng = JavaRandom::new(3);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(ZOMBIE, [8.5, 61.0, 0.5], &mut rng);
    let mut hurt = 0;
    // a noite (tempo 14000) para o zumbi não queimar
    for t in 0..400 {
        mobs.tick(&Flat, Some([0.5, 61.0, 0.5]), 2, 14000 + t, &mut rng);
        for e in mobs.take_events() {
            if let MobEvent::HurtPlayer { amount, .. } = e {
                assert_eq!(amount, 4);
                hurt += 1;
            }
        }
    }
    assert!(hurt >= 1, "o zumbi não chegou no jogador");
}

#[test]
fn a_creeper_lights_the_fuse_and_explodes() {
    let mut rng = JavaRandom::new(5);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(CREEPER, [4.5, 61.0, 0.5], &mut rng);
    let id = mobs.views(&Flat)[0].id;
    let mut exploded = false;
    for t in 0..300 {
        mobs.tick(&Flat, Some([0.5, 61.0, 0.5]), 2, 14000 + t, &mut rng);
        for e in mobs.take_events() {
            if matches!(e, MobEvent::Explode { .. }) {
                exploded = true;
            }
        }
    }
    assert!(exploded);
    assert!(mobs.views(&Flat).iter().all(|v| v.id != id), "o creeper devia ter sumido");
}

/// Chão de pedra e uma parede alta de 21 blocos de largura entre o zumbi e o jogador.
struct Wall;

impl BlockView for Wall {
    fn block_id(&self, x: i32, y: i32, z: i32) -> u16 {
        if y <= 60 || (x == 4 && (-10..=10).contains(&z) && y <= 64) { 1 } else { 0 }
    }
    fn column_loaded(&self, _x: i32, _z: i32) -> bool {
        true
    }
}

#[test]
fn a_zombie_walks_around_a_wall_to_reach_the_player() {
    let mut rng = JavaRandom::new(11);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(ZOMBIE, [8.5, 61.0, 0.5], &mut rng);
    let mut hurt = 0;
    for t in 0..900 {
        mobs.tick(&Wall, Some([0.5, 61.0, 0.5]), 2, 14000 + t, &mut rng);
        for e in mobs.take_events() {
            if matches!(e, MobEvent::HurtPlayer { .. }) {
                hurt += 1;
            }
        }
    }
    assert!(hurt >= 1, "o zumbi não contornou a parede");
}

#[test]
fn a_player_arrow_hurts_a_pig_and_gives_xp() {
    let mut rng = JavaRandom::new(21);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(PIG, [10.5, 61.0, 0.5], &mut rng);
    let mut xp = 0;
    for _ in 0..6 {
        // uma flecha de força total vindo da esquerda, na altura e na linha do porco
        let Some(p) = mobs.views(&Flat).first().map(|v| v.pos) else { break };
        mobs.shoot([p[0] - 6.0, p[1] + 0.45, p[2]], [3.0, 0.0, 0.0], &mut rng);
        for t in 0..20 {
            mobs.tick(&Flat, None, 2, 1000 + t, &mut rng);
            for e in mobs.take_events() {
                if let MobEvent::Xp { amount, .. } = e {
                    xp += amount;
                }
            }
        }
        if xp > 0 {
            break;
        }
        for t in 0..20 {
            mobs.tick(&Flat, None, 2, 2000 + t, &mut rng);
        }
    }
    assert!(xp >= 1, "a flecha não matou o porco");
}

#[test]
fn primed_tnt_explodes_after_four_seconds() {
    let mut rng = JavaRandom::new(2);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(mcr_v1_0::mobs::TNT, [0.5, 62.0, 0.5], &mut rng);
    let mut at = None;
    for t in 0..100 {
        mobs.tick(&Flat, None, 2, t, &mut rng);
        for e in mobs.take_events() {
            if matches!(e, MobEvent::Explode { power, .. } if power == 4.0) {
                at = Some(t);
            }
        }
    }
    assert_eq!(at, Some(79), "a dinamite devia explodir no tique 80");
    assert_eq!(mobs.len(), 0);
}

#[test]
fn an_enderman_is_calm_until_hit() {
    use mcr_v1_0::mobs::ENDERMAN;
    let mut rng = JavaRandom::new(5);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(ENDERMAN, [6.5, 61.0, 0.5], &mut rng);
    let player = [0.5, 61.0, 0.5];
    let mut hurt = 0;
    for t in 0..200 {
        mobs.tick(&Flat, Some(player), 2, 14000 + t, &mut rng);
        hurt += mobs.take_events().iter().filter(|e| matches!(e, MobEvent::HurtPlayer { .. })).count();
    }
    assert_eq!(hurt, 0, "sem provocar, o enderman não ataca");
    let p = mobs.views(&Flat)[0].pos;
    assert!(mobs.attack([p[0] + 2.0, p[1] + 1.5, p[2]], [-1.0, 0.0, 0.0], 5.0, 1, &mut rng).is_some());
    for t in 0..400 {
        mobs.tick(&Flat, Some(player), 2, 14200 + t, &mut rng);
        for e in mobs.take_events() {
            if let MobEvent::HurtPlayer { amount, .. } = e {
                assert_eq!(amount, 7);
                hurt += 1;
            }
        }
    }
    assert!(hurt > 0, "provocado, o enderman devia bater");
}

#[test]
fn a_big_slime_splits_when_killed() {
    use mcr_v1_0::mobs::{SLIME1, SLIME2};
    let mut rng = JavaRandom::new(9);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(SLIME2, [0.5, 61.0, 0.5], &mut rng);
    for t in 0..3 {
        mobs.tick(&Flat, None, 2, t, &mut rng);
    }
    let p = mobs.views(&Flat)[0].pos;
    assert!(mobs.attack([p[0] + 3.0, p[1] + 0.5, p[2]], [-1.0, 0.0, 0.0], 6.0, 20, &mut rng).is_some());
    for t in 0..30 {
        mobs.tick(&Flat, None, 2, 10 + t, &mut rng);
    }
    let views = mobs.views(&Flat);
    assert!(views.len() >= 2, "devia ter virado slimes menores: {}", views.len());
    assert!(views.iter().all(|v| v.kind == SLIME1));
}

/// Um tanque: pedra até y = 60 e água de 61 a 70.
struct Pool;

impl BlockView for Pool {
    fn block_id(&self, _x: i32, y: i32, _z: i32) -> u16 {
        if y <= 60 { 1 } else if y <= 70 { 9 } else { 0 }
    }
    fn column_loaded(&self, _x: i32, _z: i32) -> bool {
        true
    }
}

#[test]
fn a_squid_swims_without_sinking_or_leaving_the_water() {
    use mcr_v1_0::mobs::SQUID;
    let mut rng = JavaRandom::new(11);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(SQUID, [0.5, 65.0, 0.5], &mut rng);
    for t in 0..600 {
        mobs.tick(&Pool, None, 2, t, &mut rng);
        let v = &mobs.views(&Pool)[0];
        assert!(v.pos[1] > 61.0 && v.pos[1] < 71.0, "a lula saiu da água: y = {}", v.pos[1]);
    }
    let v = &mobs.views(&Pool)[0];
    let moved = ((v.pos[0] - 0.5).powi(2) + (v.pos[2] - 0.5).powi(2)).sqrt();
    assert!(moved > 1.0, "a lula ficou parada: {moved}");
}

#[test]
fn a_wolf_only_bites_after_being_hit() {
    use mcr_v1_0::mobs::WOLF;
    let mut rng = JavaRandom::new(13);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(WOLF, [5.5, 61.0, 0.5], &mut rng);
    let player = [0.5, 61.0, 0.5];
    let mut bites = 0;
    for t in 0..200 {
        mobs.tick(&Flat, Some(player), 2, 14000 + t, &mut rng);
        bites += mobs.take_events().iter().filter(|e| matches!(e, MobEvent::HurtPlayer { .. })).count();
    }
    assert_eq!(bites, 0, "o lobo selvagem não ataca sozinho");
    let p = mobs.views(&Flat)[0].pos;
    assert!(mobs.attack([p[0] + 2.0, p[1] + 0.4, p[2]], [-1.0, 0.0, 0.0], 5.0, 1, &mut rng).is_some());
    for t in 0..400 {
        mobs.tick(&Flat, Some(player), 2, 14300 + t, &mut rng);
        for e in mobs.take_events() {
            if let MobEvent::HurtPlayer { amount, .. } = e {
                assert_eq!(amount, 2, "`aik.a(ia, float)`: o selvagem morde 2");
                bites += 1;
            }
        }
    }
    assert!(bites > 0, "provocado, o lobo devia morder");
}

#[test]
fn shears_take_wool_once_and_a_bucket_milks_a_cow() {
    use mcr_v1_0::mobs::{COW, SHEEP};
    let mut rng = JavaRandom::new(17);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(SHEEP, [0.5, 61.0, 0.5], &mut rng);
    mobs.spawn_kind(COW, [10.5, 61.0, 0.5], &mut rng);
    for t in 0..3 {
        mobs.tick(&Flat, None, 2, t, &mut rng);
    }
    let sheep = mobs.views(&Flat).iter().find(|v| v.kind == SHEEP).unwrap().pos;
    let stack = |id| Some(mcr_core::inventory::ItemStack::new(id, 1, 0));
    let aim = |p: [f64; 3]| ([p[0] + 2.0, p[1] + 0.6, p[2]], [-1.0, 0.0, 0.0]);
    let (eye, look) = aim(sheep);
    assert!(mobs.interact(eye, look, 4.0, stack(359), &mut rng).is_some_and(|u| u.wear));
    let wool: i32 = mobs.take_events().iter().filter_map(|e| if let MobEvent::Drop { stack, .. } = e { Some(stack.count) } else { None }).sum();
    assert!((1..=3).contains(&wool), "lã: {wool}");
    assert!(mobs.interact(eye, look, 4.0, stack(359), &mut rng).is_none(), "a ovelha tosquiada não dá mais lã");
    assert_eq!(mobs.views(&Flat).iter().find(|v| v.kind == SHEEP).unwrap().extra as i32 / 16, 1);
    let cow = mobs.views(&Flat).iter().find(|v| v.kind == COW).unwrap().pos;
    let (eye, look) = aim(cow);
    let u = mobs.interact(eye, look, 4.0, stack(325), &mut rng).unwrap();
    assert_eq!(u.replace_held.map(|s| s.id), Some(335));
}

#[test]
fn a_bone_tames_a_wolf_that_then_sits_and_stands() {
    use mcr_core::inventory::ItemStack;
    use mcr_v1_0::mobs::WOLF;
    let mut rng = JavaRandom::new(21);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(WOLF, [2.5, 61.0, 0.5], &mut rng);
    let eye = [0.5, 61.4, 0.5];
    let mut bones = 0;
    let mut hearts = 0;
    while mobs.views(&Flat)[0].extra as i32 & 4 == 0 {
        let u = mobs.interact(eye, [1.0, 0.0, 0.0], 5.0, Some(ItemStack::new(352, 1, 0)), &mut rng).expect("o osso devia ser usado");
        assert!(u.consume);
        bones += 1;
        assert!(bones < 60, "o lobo nunca foi domado");
        hearts += mobs.take_events().iter().filter(|e| matches!(e, MobEvent::Puff { heart: true, .. })).count();
    }
    assert_eq!(hearts, 7, "domar solta sete corações");
    let bits = mobs.views(&Flat)[0].extra as i32;
    assert!(bits & 1 != 0, "o lobo domado começa sentado");
    assert_eq!(bits >> 3, 20, "domado, a vida vai a 20");
    // a mão vazia o faz levantar; levantado, segue o dono que se afasta
    assert!(mobs.interact(eye, [1.0, 0.0, 0.0], 5.0, None, &mut rng).is_some());
    assert_eq!(mobs.views(&Flat)[0].extra as i32 & 1, 0);
    let owner = [14.5, 61.0, 0.5];
    for t in 0..200 {
        mobs.tick(&Flat, Some(owner), 2, 6000 + t, &mut rng);
        assert!(!mobs.take_events().iter().any(|e| matches!(e, MobEvent::HurtPlayer { .. })), "o domado não morde o dono");
    }
    let p = mobs.views(&Flat)[0].pos;
    assert!((p[0] - owner[0]).abs() < 6.0, "o lobo devia seguir o dono: x = {}", p[0]);
}

/// Grama até y 60 e uma parede de grama em x = 2 (o enderman pega da altura dos pés para cima).
struct Lawn;

impl BlockView for Lawn {
    fn block_id(&self, x: i32, y: i32, _z: i32) -> u16 {
        if x == 2 && (61..=63).contains(&y) {
            return 2;
        }
        match y {
            ..=59 => 1,
            60 => 2,
            _ => 0,
        }
    }
    fn column_loaded(&self, _x: i32, _z: i32) -> bool {
        true
    }
    fn light(&self, _x: i32, _y: i32, _z: i32) -> (u8, u8) {
        (0, 0)
    }
}

#[test]
fn an_enderman_picks_up_grass_and_gets_angry_when_stared_at() {
    use mcr_v1_0::mobs::ENDERMAN;
    let mut rng = JavaRandom::new(5);
    let mut mobs = MobWorld::new(1);
    mobs.spawn_kind(ENDERMAN, [0.5, 61.0, 0.5], &mut rng);
    let mut took = None;
    for t in 0..2000 {
        mobs.tick(&Lawn, None, 2, 18000 + t, &mut rng);
        for e in mobs.take_events() {
            if let MobEvent::SetBlock { pos, id: 0, .. } = e {
                took.get_or_insert(pos);
            }
        }
        if took.is_some() {
            break;
        }
    }
    let pos = took.expect("o enderman nunca pegou um bloco");
    assert!(pos[0] == 2 && pos[1] >= 61, "pega a grama da parede: {pos:?}");
    assert_eq!(mobs.views(&Lawn)[0].extra as i32 & 0xFFFF, 2 * 16, "carrega a grama");
    // encarado de 10 blocos por mais de 5 tiques, fica bravo (boca aberta)
    let p = mobs.views(&Lawn)[0].pos;
    let eye = [p[0] - 10.0, p[1] + 1.45 - 0.12, p[2]];
    for t in 0..8 {
        mobs.set_player_view(eye, [1.0, 0.0, 0.0], false);
        mobs.tick(&Lawn, Some([eye[0], eye[1] - 1.62, eye[2]]), 2, 20000 + t, &mut rng);
        mobs.take_events();
    }
    assert!(mobs.views(&Lawn)[0].extra as i32 >= 65536, "encarado, o enderman devia se zangar");
}
