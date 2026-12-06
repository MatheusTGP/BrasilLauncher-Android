//! As partículas de quebrar blocos do 1.0: `f` (EffectRenderer), `wc` (EntityFX) e `mp` (EntityDiggingFX). Ao quebrar um bloco saem 4×4×4
//! pedacinhos da textura dele; ao bater num bloco sai um pedacinho por tique. Cada pedaço é um quadrado que olha para a câmera com um
//! recorte de 4×4 pixels (de 16×16) da textura de baixo do bloco.
use glam::Vec3;
use mcr_core::{
    assets::Atlas,
    block::{BlockRegistry, Tint},
    jrandom::JavaRandom,
    mesh::Vertex,
    version::{BlockView, GameVersion},
};
use mcr_render::EntityDraw;

const MAX_PARTICLES: usize = 4000;

struct Particle {
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    /// A caixa (lado 0,2 × escala), `wc.a(0.2F, 0.2F)`.
    size: f32,
    /// `wc.f`: o tamanho de desenho.
    scale: f32,
    /// `wc.b`, `wc.c`: onde, dentro do tile, fica o recorte (0 a 3 em quartos de tile).
    sub: [f32; 2],
    tile: u16,
    age: i32,
    life: i32,
    /// `wc.g`: o quanto a gravidade pesa (`yy.bY`).
    gravity: f32,
    color: [f32; 3],
    on_ground: bool,
}

pub struct Particles {
    list: Vec<Particle>,
    rng: JavaRandom,
}

impl Default for Particles {
    fn default() -> Self {
        Self { list: Vec::new(), rng: JavaRandom::new(0x9A27_1C3D) }
    }
}

impl Particles {
    pub fn clear(&mut self) {
        self.list.clear();
    }

    /// `wc.<init>` + `mp.<init>`: uma partícula de bloco em `pos` com a velocidade inicial `v0`.
    #[allow(clippy::too_many_arguments)]
    fn make(&mut self, pos: [f64; 3], v0: [f64; 3], block: u16, meta: u8, cell: [i32; 3], registry: &BlockRegistry) -> Particle {
        let r = &mut self.rng;
        let mut v = [0.0f64; 3];
        for i in 0..3 {
            v[i] = v0[i] + ((r.next_double() * 2.0 - 1.0) as f32 * 0.4f32) as f64;
        }
        let speed = ((r.next_double() + r.next_double() + 1.0) as f32) * 0.15f32;
        let len = ((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) as f32).sqrt().max(1.0e-6);
        let vel = [
            (v[0] as f32 / len * speed * 0.4f32) as f64,
            (v[1] as f32 / len * speed * 0.4f32 + 0.1f32) as f64,
            (v[2] as f32 / len * speed * 0.4f32) as f64,
        ];
        let sub = [r.next_float() * 3.0, r.next_float() * 3.0];
        let scale = (r.next_float() * 0.5 + 0.5) * 2.0;
        let life = (4.0 / (r.next_float() * 0.9 + 0.1)) as i32;
        // `mp`: cor 0,6 vezes a cor do bloco (o bloco de grama não tinge), gravidade do bloco e metade do tamanho
        let mut color = [0.6f32; 3];
        if matches!(block, 31 | 106) || block == 18 {
            // texturas cinzentas que o jogo tinge (`yy.d(kq, x, y, z)`): grama alta e trepadeira com a cor da grama, folhas com a da folhagem
            let t: [f32; 3] = if block == 18 { [0.28, 0.71, 0.09] } else { [0.57, 0.74, 0.35] };
            if !(block == 31 && meta == 0) {
                color = [0.6 * t[0], 0.6 * t[1], 0.6 * t[2]];
            }
        } else if block != 2 {
            if let Some(info) = registry.get(block) {
                let tint = match (info.tint_top, info.tint_side) {
                    (Tint::Foliage, _) | (_, Tint::Foliage) => Some([0.28, 0.71, 0.09]),
                    (Tint::Grass, _) | (_, Tint::Grass) => Some([0.57, 0.74, 0.35]),
                    _ => None,
                };
                if let Some(t) = tint {
                    color = [0.6 * t[0], 0.6 * t[1], 0.6 * t[2]];
                }
            }
        }
        let _ = cell;
        Particle { pos, prev: pos, vel, size: 0.2, scale: scale / 2.0, sub, tile: registry.tile(block, 1, meta), age: 0, life, gravity: 1.0, color, on_ground: false }
    }

    /// `f.a(x, y, z, id, meta)`: o bloco se quebrou, saem 64 pedaços.
    pub fn block_broken(&mut self, cell: [i32; 3], block: u16, meta: u8, registry: &BlockRegistry) {
        if block == 0 {
            return;
        }
        for i in 0..4 {
            for j in 0..4 {
                for k in 0..4 {
                    let (px, py, pz) = (cell[0] as f64 + (i as f64 + 0.5) / 4.0, cell[1] as f64 + (j as f64 + 0.5) / 4.0, cell[2] as f64 + (k as f64 + 0.5) / 4.0);
                    // o original sorteia uma face (`nextInt(6)`) que o construtor nem usa; mantém a ordem dos sorteios
                    let _ = self.rng.next_int_bound(6);
                    let p = self.make([px, py, pz], [px - cell[0] as f64 - 0.5, py - cell[1] as f64 - 0.5, pz - cell[2] as f64 - 0.5], block, meta, cell, registry);
                    self.push(p);
                }
            }
        }
    }

    /// `f.a(x, y, z, face)`: bater num bloco solta um pedacinho na face atingida (mais lento e menor).
    pub fn block_hit(&mut self, cell: [i32; 3], face: u8, block: u16, meta: u8, bounds: [f64; 6], registry: &BlockRegistry) {
        if block == 0 {
            return;
        }
        let e = 0.1f64;
        let r = &mut self.rng;
        let mut x = cell[0] as f64 + r.next_double() * (bounds[3] - bounds[0] - e * 2.0) + e + bounds[0];
        let mut y = cell[1] as f64 + r.next_double() * (bounds[4] - bounds[1] - e * 2.0) + e + bounds[1];
        let mut z = cell[2] as f64 + r.next_double() * (bounds[5] - bounds[2] - e * 2.0) + e + bounds[2];
        match face {
            0 => y = cell[1] as f64 + bounds[1] - e,
            1 => y = cell[1] as f64 + bounds[4] + e,
            2 => z = cell[2] as f64 + bounds[2] - e,
            3 => z = cell[2] as f64 + bounds[5] + e,
            4 => x = cell[0] as f64 + bounds[0] - e,
            _ => x = cell[0] as f64 + bounds[3] + e,
        }
        let mut p = self.make([x, y, z], [0.0; 3], block, meta, cell, registry);
        // `.d(0.2F).e(0.6F)`
        p.vel[0] *= 0.2f32 as f64;
        p.vel[1] = ((p.vel[1] as f32 - 0.1) * 0.2 + 0.1) as f64;
        p.vel[2] *= 0.2f32 as f64;
        p.size *= 0.6;
        p.scale *= 0.6;
        self.push(p);
    }

    fn push(&mut self, p: Particle) {
        if self.list.len() >= MAX_PARTICLES {
            self.list.remove(0);
        }
        self.list.push(p);
    }

    /// `wc.a()`: um tique de todas as partículas.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion) {
        for p in &mut self.list {
            p.prev = p.pos;
            p.age += 1;
            p.vel[1] -= 0.04 * p.gravity as f64;
            let (pos, vel, ground) = version.move_particle(world, p.pos, p.vel, p.size);
            p.pos = pos;
            p.vel = vel;
            p.on_ground = ground;
            p.vel[0] *= 0.98f32 as f64;
            p.vel[1] *= 0.98f32 as f64;
            p.vel[2] *= 0.98f32 as f64;
            if ground {
                p.vel[0] *= 0.7f32 as f64;
                p.vel[2] *= 0.7f32 as f64;
            }
        }
        self.list.retain(|p| p.age <= p.life);
    }

    /// `mp.a(cv, ...)`: os quadrados voltados para a câmera. `light(x, y, z)` dá `(céu, bloco)` na posição da partícula.
    pub fn draw(&self, partial: f32, right: Vec3, up: Vec3, atlas: &Atlas, light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<EntityDraw> {
        let mut vertices = Vec::with_capacity(self.list.len() * 4);
        for p in &self.list {
            let at = |i: usize| (p.prev[i] + (p.pos[i] - p.prev[i]) * partial as f64) as f32;
            let c = Vec3::new(at(0), at(1), at(2));
            let rect = atlas.uv.get(p.tile as usize).copied().unwrap_or([0.0; 4]);
            let (tw, th) = (rect[2] - rect[0], rect[3] - rect[1]);
            let u0 = rect[0] + tw * (p.sub[0] / 4.0);
            let v0 = rect[1] + th * (p.sub[1] / 4.0);
            let (u1, v1) = (u0 + tw * 0.249975, v0 + th * 0.249975);
            let h = 0.1 * p.scale;
            let (sky, block) = light(c.x.floor() as i32, c.y.floor() as i32, c.z.floor() as i32);
            let l = [sky as f32, block as f32];
            let corner = |sx: f32, sy: f32, uv: [f32; 2]| Vertex { pos: (c + right * (sx * h) + up * (sy * h)).to_array(), uv, color: p.color, light: l };
            vertices.push(corner(-1.0, -1.0, [u0, v1]));
            vertices.push(corner(-1.0, 1.0, [u0, v0]));
            vertices.push(corner(1.0, 1.0, [u1, v0]));
            vertices.push(corner(1.0, -1.0, [u1, v1]));
        }
        vec![EntityDraw { tex: 0, vertices }]
    }
}
