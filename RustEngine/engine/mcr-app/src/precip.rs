//! A chuva e a neve que caem em volta da câmera (`adt.g(float)`): uma faixa vertical por coluna a até 5 (gráficos rápidos) ou 10 blocos
//! (detalhados) de distância, do chão visível para cima, com a textura `environment/rain.png` ou `snow.png` rolando para baixo.
use std::collections::HashMap;

use glam::Vec3;
use mcr_core::{block::BlockRegistry, mesh::Vertex, world::World};
use mcr_render::EntityDraw;

/// A altura da precipitação (`ry.f(x, z)`): em cima do primeiro bloco que segura (sólido ou líquido), de cima para baixo.
fn top(world: &World, registry: &BlockRegistry, x: i32, z: i32) -> i32 {
    for y in (0..128).rev() {
        let id = world.block(x, y, z);
        if id != 0 && (matches!(id, 8..=11) || registry.get(id).is_some_and(|i| i.solid)) {
            return y + 1;
        }
    }
    0
}

/// `rain`: intensidade interpolada (0 a 1); `ticks`: tiques de jogo; `fancy`: raio 10 em vez de 5. `climate`: por chunk, 256 valores
/// (0 sem chuva, 1 chuva, 2 neve).
#[allow(clippy::too_many_arguments)]
pub fn build(world: &World, registry: &BlockRegistry, climate: &HashMap<(i32, i32), Vec<u8>>, cam: Vec3, partial: f32, ticks: i64, rain: f32, fancy: bool, rain_tex: Option<usize>, snow_tex: Option<usize>, light: [f32; 2]) -> Vec<EntityDraw> {
    if rain <= 0.0 {
        return Vec::new();
    }
    let r = if fancy { 10 } else { 5 };
    let (px, py, pz) = (cam.x.floor() as i32, cam.y.floor() as i32, cam.z.floor() as i32);
    let (mut rain_v, mut snow_v): (Vec<Vertex>, Vec<Vertex>) = (Vec::new(), Vec::new());
    for z in pz - r..=pz + r {
        for x in px - r..=px + r {
            let Some(c) = climate.get(&(x.div_euclid(16), z.div_euclid(16))) else { continue };
            let kind = c[((z.rem_euclid(16)) * 16 + x.rem_euclid(16)) as usize];
            if kind == 0 {
                continue;
            }
            let h = top(world, registry, x, z);
            let (mut y0, mut y1) = (py - r, py + r);
            y0 = y0.max(h);
            y1 = y1.max(h);
            if y0 == y1 {
                continue;
            }
            let (dx, dz) = (x as f32 + 0.5 - cam.x, z as f32 + 0.5 - cam.z);
            let dist = (dx * dx + dz * dz).sqrt();
            let alpha = (((1.0 - (dist / r as f32).powi(2)) * 0.5 + 0.5) * rain).clamp(0.0, 1.0);
            // a faixa fica de frente para a câmera (perpendicular à linha até ela)
            let (nx, nz) = if dist > 1.0e-4 { (-dz / dist, dx / dist) } else { (1.0, 0.0) };
            let (cx, cz) = (x as f32 + 0.5, z as f32 + 0.5);
            let hash = ((x.wrapping_mul(x).wrapping_mul(3121)).wrapping_add(x.wrapping_mul(45238971)).wrapping_add(z.wrapping_mul(z).wrapping_mul(418711)).wrapping_add(z.wrapping_mul(13761))) as i64;
            let color = [alpha, alpha, alpha];
            let (a, b) = ([cx - nx * 0.5, cz - nz * 0.5], [cx + nx * 0.5, cz + nz * 0.5]);
            if kind == 1 {
                let phase = (((ticks.wrapping_mul(3121) + hash) & 31) as f32 + partial) / 32.0;
                let scroll = -phase * (3.0 + (hash & 7) as f32 * 0.1);
                let (v0, v1) = (y0 as f32 * 0.25 + scroll, y1 as f32 * 0.25 + scroll);
                rain_v.push(Vertex { pos: [a[0], y0 as f32, a[1]], uv: [0.0, v1], color, light });
                rain_v.push(Vertex { pos: [b[0], y0 as f32, b[1]], uv: [1.0, v1], color, light });
                rain_v.push(Vertex { pos: [b[0], y1 as f32, b[1]], uv: [1.0, v0], color, light });
                rain_v.push(Vertex { pos: [a[0], y1 as f32, a[1]], uv: [0.0, v0], color, light });
            } else {
                // neve: cai devagar e balança de lado
                let t = ((ticks & 511) as f32 + partial) / 512.0;
                let sway = (((ticks.wrapping_add(hash) & 63) as f32 + partial) / 64.0 * std::f32::consts::TAU).sin() * 0.05;
                let (v0, v1) = (y0 as f32 * 0.25 + t * 1.5, y1 as f32 * 0.25 + t * 1.5);
                let u = (hash & 31) as f32 / 32.0 + sway;
                snow_v.push(Vertex { pos: [a[0], y0 as f32, a[1]], uv: [u, v1], color, light });
                snow_v.push(Vertex { pos: [b[0], y0 as f32, b[1]], uv: [u + 1.0, v1], color, light });
                snow_v.push(Vertex { pos: [b[0], y1 as f32, b[1]], uv: [u + 1.0, v0], color, light });
                snow_v.push(Vertex { pos: [a[0], y1 as f32, a[1]], uv: [u, v0], color, light });
            }
        }
    }
    let mut out = Vec::new();
    if let (Some(tex), false) = (rain_tex, rain_v.is_empty()) {
        out.push(EntityDraw { tex: tex | mcr_render::TRANSLUCENT, vertices: rain_v });
    }
    if let (Some(tex), false) = (snow_tex, snow_v.is_empty()) {
        out.push(EntityDraw { tex: tex | mcr_render::TRANSLUCENT, vertices: snow_v });
    }
    out
}

/// O desenho de um raio (`ahr`/`xv`): uma linha torta do céu até o chão, em segmentos com desvios sorteados.
pub fn bolt(pos: [f32; 3], seed: u32, atlas_white: [f32; 4]) -> Vec<Vertex> {
    let mut v = Vec::new();
    let mut state = seed.wrapping_mul(2654435761).wrapping_add(12345);
    let mut rnd = || {
        state = state.wrapping_mul(1664525).wrapping_add(1013904223);
        ((state >> 16) as f32 / 65535.0) - 0.5
    };
    let top = 128.0f32.max(pos[1] + 80.0);
    let (mut x, mut z) = (pos[0] + 0.5, pos[2] + 0.5);
    let mut y = top;
    let uv = [atlas_white[0], atlas_white[1]];
    while y > pos[1] {
        let ny = (y - 6.0 - rnd().abs() * 6.0).max(pos[1]);
        let (nx, nz) = (x + rnd() * 5.0, z + rnd() * 5.0);
        let (nx, nz) = if ny <= pos[1] { (pos[0] + 0.5, pos[2] + 0.5) } else { (nx, nz) };
        for w in [0.15f32, 0.4] {
            let color = if w < 0.2 { [1.0, 1.0, 1.0] } else { [0.6, 0.6, 1.0] };
            let (dx, dz) = (1.0f32, 0.0f32);
            for (ax, az) in [(dx, dz), (0.0, 1.0)] {
                v.push(Vertex { pos: [x - ax * w, y, z - az * w], uv, color, light: [15.0, 15.0] });
                v.push(Vertex { pos: [x + ax * w, y, z + az * w], uv, color, light: [15.0, 15.0] });
                v.push(Vertex { pos: [nx + ax * w, ny, nz + az * w], uv, color, light: [15.0, 15.0] });
                v.push(Vertex { pos: [nx - ax * w, ny, nz - az * w], uv, color, light: [15.0, 15.0] });
            }
        }
        x = nx;
        z = nz;
        y = ny;
    }
    v
}
