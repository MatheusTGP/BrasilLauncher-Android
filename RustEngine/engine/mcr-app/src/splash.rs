//! Partículas soltas de `particles.png`: respingos de água (`adi`, EntitySplashFX, desenhos 20 a 23) que o barco e o anzol levantam,
//! corações (`ff`, desenho 80) e fumaça (`aca`, desenhos 7 a 0) do lobo domado ou não.
use glam::Vec3;
use mcr_core::{
    jrandom::JavaRandom,
    mesh::Vertex,
    version::{BlockView, GameVersion},
};
use mcr_render::EntityDraw;

#[derive(Clone, Copy, PartialEq)]
enum Kind {
    Splash,
    Heart,
    Smoke,
    Portal,
}

struct Drop {
    kind: Kind,
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    tile: u32,
    scale: f32,
    color: f32,
    /// `afy`: a cor (roxa) e o ponto de partida.
    rgb: [f32; 3],
    origin: [f64; 3],
    age: i32,
    life: i32,
}

#[derive(Default)]
pub struct Splashes {
    list: Vec<Drop>,
}

impl Splashes {
    pub fn clear(&mut self) {
        self.list.clear();
    }

    /// `adi.<init>` (+ `ub.<init>`): uma gota em `pos`; com velocidade horizontal dada, sai com ela e 0,1 para cima.
    pub fn spawn(&mut self, pos: [f64; 3], v: [f64; 3], rng: &mut JavaRandom) {
        if self.list.len() > 600 {
            return;
        }
        let mut vel = [(rng.next_double() * 2.0 - 1.0) * 0.4 * 0.3, rng.next_float() as f64 * 0.2 + 0.1, (rng.next_double() * 2.0 - 1.0) * 0.4 * 0.3];
        if v[1] == 0.0 && (v[0] != 0.0 || v[2] != 0.0) {
            vel = [v[0], 0.1, v[2]];
        }
        let tile = 20 + rng.next_int_bound(4) as u32;
        let scale = (rng.next_float() * 0.5 + 0.5) * 2.0;
        let life = (8.0 / (rng.next_double() * 0.8 + 0.2)) as i32;
        self.list.push(Drop { kind: Kind::Splash, pos, prev: pos, vel, tile, scale, color: 1.0, rgb: [1.0; 3], origin: pos, age: 0, life });
    }

    /// `ff.<init>` (coração: sobe 0,1, vive 16 tiques, tamanho × 1,5) ou `aca.<init>` (fumaça cinza que sobe devagar);
    /// `v` é a velocidade dada pelo original (`nextGaussian() × 0,02`).
    pub fn spawn_puff(&mut self, pos: [f64; 3], v: [f64; 3], heart: bool, rng: &mut JavaRandom) {
        if self.list.len() > 600 {
            return;
        }
        // `wc.<init>`: velocidade sorteada de ±0,4 que cada tipo encolhe
        let base = [(rng.next_double() * 2.0 - 1.0) * 0.4, (rng.next_double() * 2.0 - 1.0) * 0.4, (rng.next_double() * 2.0 - 1.0) * 0.4];
        let scale = (rng.next_float() * 0.5 + 0.5) * 2.0 * 0.75;
        if heart {
            let vel = [base[0] * 0.01, base[1] * 0.01 + 0.1, base[2] * 0.01];
            self.list.push(Drop { kind: Kind::Heart, pos, prev: pos, vel, tile: 80, scale: scale * 2.0, color: 1.0, rgb: [1.0; 3], origin: pos, age: 0, life: 16 });
        } else {
            let vel = [base[0] * 0.1 + v[0], base[1] * 0.1 + v[1], base[2] * 0.1 + v[2]];
            let life = (8.0 / (rng.next_double() * 0.8 + 0.2)) as i32;
            let color = rng.next_float() * 0.3;
            self.list.push(Drop { kind: Kind::Smoke, pos, prev: pos, vel, tile: 7, scale, color, rgb: [color; 3], origin: pos, age: 0, life });
        }
    }

    /// `afy.<init>`: a partícula de portal do enderman (desenho 0 a 7, roxa, vive 40 a 49 tiques).
    pub fn spawn_portal(&mut self, pos: [f64; 3], vel: [f64; 3], rng: &mut JavaRandom) {
        if self.list.len() > 1500 {
            return;
        }
        let k = rng.next_float() * 0.6 + 0.4;
        let scale = rng.next_float() * 0.2 + 0.5;
        let life = (rng.next_double() * 10.0) as i32 + 40;
        let tile = (rng.next_double() * 8.0) as u32;
        self.list.push(Drop { kind: Kind::Portal, pos, prev: pos, vel, tile, scale, color: 1.0, rgb: [k * 0.9, k * 0.3, k], origin: pos, age: 0, life });
    }

    /// `ub.a()`, `ff.a()`, `aca.a()`, `afy.a()`: um tique de cada partícula.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, rng: &mut JavaRandom) {
        for d in &mut self.list {
            d.prev = d.pos;
            d.age += 1;
            match d.kind {
                Kind::Splash => {
                    // gravidade 0,04, atrito 0,98; some ao tocar o chão (metade das vezes), ao passar da vida ou ao cair de volta na água
                    d.vel[1] -= 0.04;
                    let (pos, vel, ground) = version.move_particle(world, d.pos, d.vel, 0.01);
                    d.pos = pos;
                    d.vel = vel;
                    for v in &mut d.vel {
                        *v *= 0.98;
                    }
                    if ground {
                        if rng.next_double() < 0.5 {
                            d.age = d.life + 1;
                        }
                        d.vel[0] *= 0.7;
                        d.vel[2] *= 0.7;
                    }
                    let (cx, cy, cz) = (d.pos[0].floor() as i32, d.pos[1].floor() as i32, d.pos[2].floor() as i32);
                    if matches!(world.block_id(cx, cy, cz), 8..=11) && d.pos[1] < cy as f64 + 0.89 {
                        d.age = d.life + 1;
                    }
                }
                Kind::Portal => {
                    // `afy.a()`: vai e volta para a origem, subindo de 1 até 0
                    let f = (d.age - 1) as f32 / d.life as f32;
                    let g = 1.0 - (-f + f * f * 2.0);
                    d.pos = [d.origin[0] + d.vel[0] * g as f64, d.origin[1] + d.vel[1] * g as f64 + (1.0 - f) as f64, d.origin[2] + d.vel[2] * g as f64];
                }
                Kind::Heart | Kind::Smoke => {
                    let drag = if d.kind == Kind::Heart { 0.86f32 } else { 0.96f32 } as f64;
                    if d.kind == Kind::Smoke {
                        d.tile = (7 - d.age * 8 / d.life.max(1)).clamp(0, 7) as u32;
                        d.vel[1] += 0.004;
                    }
                    let (pos, vel, ground) = version.move_particle(world, d.pos, d.vel, 0.2);
                    let stuck = pos[1] == d.pos[1];
                    d.pos = pos;
                    d.vel = vel;
                    if stuck {
                        d.vel[0] *= 1.1;
                        d.vel[2] *= 1.1;
                    }
                    for v in &mut d.vel {
                        *v *= drag;
                    }
                    if ground {
                        d.vel[0] *= 0.7;
                        d.vel[2] *= 0.7;
                    }
                }
            }
        }
        self.list.retain(|d| d.age <= d.life);
    }

    /// Os quadrados voltados para a câmera (`particles.png`, grade 16×16 de desenhos).
    pub fn draw(&self, partial: f32, right: Vec3, up: Vec3, tex: Option<usize>, light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<EntityDraw> {
        let Some(tex) = tex else { return Vec::new() };
        let mut vertices = Vec::with_capacity(self.list.len() * 4);
        for d in &self.list {
            let at = |i: usize| (d.prev[i] + (d.pos[i] - d.prev[i]) * partial as f64) as f32;
            let c = Vec3::new(at(0), at(1), at(2));
            let (u0, v0) = ((d.tile % 16) as f32 / 16.0, (d.tile / 16) as f32 / 16.0);
            let (u1, v1) = (u0 + 1.0 / 16.0 * 0.999, v0 + 1.0 / 16.0 * 0.999);
            let (sky, block) = light(c.x.floor() as i32, c.y.floor() as i32, c.z.floor() as i32);
            let l = [sky as f32, block as f32];
            // coração e fumaça crescem nos primeiros tiques (`ff.a(cv, ...)`: tamanho × idade/vida × 32, no máximo 1)
            let grow = match d.kind {
                Kind::Splash => 1.0,
                // `afy.a(cv, ...)`: o tamanho cai ao fim da vida
                Kind::Portal => {
                    let f = 1.0 - (d.age as f32 + partial) / d.life as f32;
                    1.0 - f * f
                }
                _ => ((d.age as f32 + partial) / d.life as f32 * 32.0).clamp(0.0, 1.0),
            };
            let h = 0.1 * d.scale * grow;
            let color = d.rgb;
            let corner = |sx: f32, sy: f32, uv: [f32; 2]| Vertex { pos: (c + right * (sx * h) + up * (sy * h)).to_array(), uv, color, light: l };
            vertices.push(corner(-1.0, -1.0, [u0, v1]));
            vertices.push(corner(-1.0, 1.0, [u0, v0]));
            vertices.push(corner(1.0, 1.0, [u1, v0]));
            vertices.push(corner(1.0, -1.0, [u1, v1]));
        }
        vec![EntityDraw { tex, vertices }]
    }
}
