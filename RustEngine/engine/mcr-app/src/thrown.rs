//! Bolas de neve e ovos lançados (`aau`/`adn`, EntityThrowable): saem a 1,5 de velocidade, caem com gravidade 0,03 e atrito 0,99, empurram o
//! mob que acertam sem machucar, e o ovo choca um pintinho com 1 chance em 8.
use glam::Vec3;
use mcr_core::{
    jrandom::JavaRandom,
    mesh::Vertex,
    version::{BlockView, GameVersion, ItemIcon, Mobs, Sheet},
};
use mcr_render::EntityDraw;

pub const SNOWBALL: u16 = 332;
pub const EGG: u16 = 344;
const CHICKEN: u8 = 3;

struct Shot {
    item: u16,
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    age: i32,
}

#[derive(Default)]
pub struct Thrown {
    list: Vec<Shot>,
}

impl Thrown {
    pub fn clear(&mut self) {
        self.list.clear();
    }

    /// `aau.<init>`: nasce no olho, aponta para onde o jogador olha com um pouco de erro.
    pub fn throw(&mut self, item: u16, eye: [f64; 3], look: [f64; 3], rng: &mut JavaRandom) {
        let spread = |rng: &mut JavaRandom| rng.next_gaussian() * 0.0075;
        let vel = [look[0] * 1.5 + spread(rng), look[1] * 1.5 + spread(rng), look[2] * 1.5 + spread(rng)];
        let pos = [eye[0] + look[0] * 0.3, eye[1] - 0.1 + look[1] * 0.3, eye[2] + look[2] * 0.3];
        self.list.push(Shot { item, pos, prev: pos, vel, age: 0 });
    }

    /// Um tique. Devolve os sons a tocar: `(nome, posição)`.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, mobs: &mut dyn Mobs, rng: &mut JavaRandom) -> Vec<(&'static str, [f64; 3])> {
        let mut sounds = Vec::new();
        for s in &mut self.list {
            s.prev = s.pos;
            s.age += 1;
            let speed = (s.vel[0] * s.vel[0] + s.vel[1] * s.vel[1] + s.vel[2] * s.vel[2]).sqrt();
            let mut done = s.age > 400;
            if speed > 1.0e-6 {
                let dir = [s.vel[0] / speed, s.vel[1] / speed, s.vel[2] / speed];
                // acerta um mob no caminho deste tique: dano 0, só o empurrão e a cor vermelha
                if mobs.attack(s.pos, dir, speed + 0.25, 0, rng).is_some() {
                    if s.item == EGG && rng.next_int_bound(8) == 0 {
                        mobs.spawn_kind(CHICKEN, s.pos, rng);
                    }
                    sounds.push(("random.pop", s.pos));
                    done = true;
                }
            }
            if !done {
                let (pos, vel, _) = version.move_particle(world, s.pos, s.vel, 0.25);
                let hit = (0..3).any(|i| (vel[i] - s.vel[i]).abs() > 1.0e-6);
                s.pos = pos;
                s.vel = vel;
                if hit {
                    if s.item == EGG && rng.next_int_bound(32) == 0 {
                        mobs.spawn_kind(CHICKEN, s.pos, rng);
                    }
                    sounds.push(("random.pop", s.pos));
                    done = true;
                } else {
                    s.vel[1] -= 0.03;
                    for v in &mut s.vel {
                        *v *= 0.99;
                    }
                }
            }
            if done {
                s.age = i32::MAX / 2;
            }
        }
        self.list.retain(|s| s.age < 1000);
        sounds
    }

    /// `adm.a(...)`: a figura do item voltada para a câmera (folha de itens).
    pub fn draw(&self, partial: f32, right: Vec3, up: Vec3, version: &dyn GameVersion, items_tex: usize, light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<EntityDraw> {
        let mut vertices = Vec::with_capacity(self.list.len() * 4);
        for s in &self.list {
            let ItemIcon::Flat { sheet: Sheet::Items, index } = version.item_icon(s.item, 0) else { continue };
            let at = |i: usize| (s.prev[i] + (s.pos[i] - s.prev[i]) * partial as f64) as f32;
            let c = Vec3::new(at(0), at(1), at(2));
            let (u0, v0) = ((index % 16) as f32 / 16.0, (index / 16) as f32 / 16.0);
            let (u1, v1) = (u0 + 1.0 / 16.0, v0 + 1.0 / 16.0);
            let (sky, block) = light(c.x.floor() as i32, c.y.floor() as i32, c.z.floor() as i32);
            let l = [sky as f32, block as f32];
            let h = 0.125;
            let corner = |sx: f32, sy: f32, uv: [f32; 2]| Vertex { pos: (c + right * (sx * h) + up * (sy * h)).to_array(), uv, color: [1.0; 3], light: l };
            vertices.push(corner(-1.0, -1.0, [u0, v1]));
            vertices.push(corner(-1.0, 1.0, [u0, v0]));
            vertices.push(corner(1.0, 1.0, [u1, v0]));
            vertices.push(corner(1.0, -1.0, [u1, v1]));
        }
        vec![EntityDraw { tex: items_tex, vertices }]
    }
}
