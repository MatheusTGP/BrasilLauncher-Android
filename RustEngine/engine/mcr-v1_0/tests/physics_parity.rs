//! Paridade da física do jogador com um ser vivo (`nq`) de verdade do Minecraft 1.0 num mundo de verdade.
//! Fixture: `.local/fixtures/physics.txt` (oracle/PhysicsOracle.java): 72 roteiros × 80 tiques, comparados bit a bit
//! (posição, velocidade, flags e distância de queda a cada tique).
use mcr_v1_0::{physics::Player, world::World};

fn bits(s: &str) -> u64 {
    u64::from_str_radix(s, 16).unwrap()
}

#[test]
fn player_physics_matches_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/physics.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut worlds: std::collections::HashMap<i64, World> = Default::default();
    let mut player: Option<Player> = None;
    let mut mode = 0;
    let mut world_seed = 0i64;
    let (mut tick, mut scenarios, mut ticks_checked) = (0, 0, 0);
    let mut first_bad: Option<String> = None;
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        if f[0] == "S" {
            world_seed = f[1].parse().unwrap();
            worlds.entry(world_seed).or_insert_with(|| {
                let mut w = World::new(world_seed);
                for x in -1..=4 {
                    for z in -1..=4 {
                        w.load(x, z);
                    }
                }
                w
            });
            let (x, y, z) = (f64::from_bits(bits(f[2])), f64::from_bits(bits(f[3])), f64::from_bits(bits(f[4])));
            let mut p = Player::new(x, y, z);
            p.yaw = f32::from_bits(f[5].parse::<i32>().unwrap() as u32);
            mode = f[6].parse().unwrap();
            player = Some(p);
            tick = 0;
            scenarios += 1;
            continue;
        }
        let world = &worlds[&world_seed];
        let p = player.as_mut().unwrap();
        let (strafe, forward, jump, sneak, sprint) = match mode {
            1 => (0.0, 1.0, false, false, false),
            2 => (0.0, 1.0, true, false, false),
            3 => (0.0, 1.0, true, false, true),
            4 => (1.0, 1.0, false, false, false),
            5 => (0.0, 0.3, false, true, false),
            _ => (0.0, 0.0, false, false, false),
        };
        p.strafe = strafe;
        p.forward = forward;
        p.jumping = jump;
        p.sneaking = sneak;
        p.sprinting = sprint;
        p.tick(world);
        tick += 1;
        let want = [bits(f[1]), bits(f[2]), bits(f[3]), bits(f[4]), bits(f[5]), bits(f[6])];
        let got = [p.x.to_bits(), p.y.to_bits(), p.z.to_bits(), p.vx.to_bits(), p.vy.to_bits(), p.vz.to_bits()];
        let flags = format!("{}{}{}", p.on_ground as u8, p.hit_wall as u8, p.hit_vertical as u8);
        let fall = p.fall_distance.to_bits() as i32;
        if std::env::var("PHYS_DEBUG").is_ok() && mode == 3 && world_seed == 12345 && tick <= 15 {
            eprintln!("t{tick}: nós y={:.6} vy={:.6} vx={:.6} vz={:.6} g={} | orig y={:.6} vy={:.6} vx={:.6} vz={:.6}", p.y, p.vy, p.vx, p.vz, p.on_ground, f64::from_bits(want[1]), f64::from_bits(want[4]), f64::from_bits(want[3]), f64::from_bits(want[5]));
        }
        let ok = want == got && flags == f[7] && fall == f[8].parse::<i32>().unwrap();
        ticks_checked += 1;
        if !ok && first_bad.is_none() {
            first_bad = Some(format!(
                "semente {world_seed}, modo {mode}, tique {tick}: nós pos=({}, {}, {}) vel=({}, {}, {}) flags={flags} queda={}; original pos=({}, {}, {}) vel=({}, {}, {}) flags={} queda={}",
                p.x, p.y, p.z, p.vx, p.vy, p.vz, p.fall_distance,
                f64::from_bits(want[0]), f64::from_bits(want[1]), f64::from_bits(want[2]), f64::from_bits(want[3]), f64::from_bits(want[4]), f64::from_bits(want[5]),
                f[7], f32::from_bits(f[8].parse::<i32>().unwrap() as u32)
            ));
        }
    }
    eprintln!("{scenarios} roteiros, {ticks_checked} tiques comparados");
    if let Some(bad) = first_bad {
        panic!("primeira divergência: {bad}");
    }
}
