//! Cronômetro (não é teste de paridade): quanto custa gerar chunks. Rode com `cargo test --release -p mcr-v1_0 --test bench_gen -- --nocapture`.
use mcr_v1_0::world::World;
use std::time::Instant;

#[test]
fn time_chunk_generation() {
    let mut w = World::new(12345);
    let t = Instant::now();
    for x in 0..12 {
        for z in 0..12 {
            w.load(x, z);
        }
    }
    let total = t.elapsed();
    eprintln!("144 chunks (com população dos vizinhos): {:.0} ms no total, {:.1} ms por chunk", total.as_secs_f64() * 1000.0, total.as_secs_f64() * 1000.0 / 144.0);
    let t = Instant::now();
    for x in 0..12 {
        w.load(x, 12);
    }
    eprintln!("mais uma fileira de 12 chunks (andando): {:.0} ms", t.elapsed().as_secs_f64() * 1000.0);
}

#[test]
fn time_meshing() {
    use mcr_core::{mesh::mesh_chunk, version::GameVersion, world::World as CoreWorld};
    let v = mcr_v1_0::V1_0;
    let registry = v.registry();
    let atlas = v.build_atlas(None);
    let mut world = CoreWorld::new(v.world_height(), v.generator(12345));
    let t = Instant::now();
    for x in -1..=6 {
        for z in -1..=6 {
            world.ensure(x, z);
        }
    }
    eprintln!("64 chunks gerados pelo app: {:.0} ms", t.elapsed().as_secs_f64() * 1000.0);
    let t = Instant::now();
    let mut quads = 0;
    for x in 0..6 {
        for z in 0..6 {
            let m = mesh_chunk(&world, x, z, &registry, &atlas, true);
            quads += (m.opaque.indices.len() + m.translucent.indices.len()) / 6;
        }
    }
    let ms = t.elapsed().as_secs_f64() * 1000.0;
    eprintln!("36 malhas: {ms:.0} ms no total, {:.1} ms por chunk ({} faces)", ms / 36.0, quads);
}
