//! Esferas de experiência (`ow`, EntityXPOrb): saem dos mobs e dos minérios, caem, são puxadas até 8 blocos e dão o valor ao jogador.
use glam::Vec3;
use mcr_core::{
    jrandom::JavaRandom,
    version::{BlockView, GameVersion},
};
use mcr_core::mesh::Vertex;
use mcr_render::EntityDraw;

struct Orb {
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    value: i32,
    age: i32,
}

#[derive(Default)]
pub struct Orbs {
    list: Vec<Orb>,
}

const STEPS: [i32; 10] = [2477, 1237, 617, 307, 149, 73, 37, 17, 7, 3];

/// `ow.a(int)`: o maior valor de esfera que cabe na quantia.
fn piece(amount: i32) -> i32 {
    STEPS.iter().copied().find(|v| amount >= *v).unwrap_or(1)
}

/// O desenho da esfera (0 a 10) para o valor.
fn icon(value: i32) -> usize {
    STEPS.iter().position(|v| value >= *v).map_or(0, |i| 10 - i)
}

impl Orbs {
    pub fn clear(&mut self) {
        self.list.clear();
    }

    /// `ry.a(new ow(...))`: divide a quantia em esferas e as solta em `pos`.
    pub fn spawn(&mut self, pos: [f64; 3], mut amount: i32, rng: &mut JavaRandom) {
        while amount > 0 {
            let v = piece(amount);
            amount -= v;
            let vel = [((rng.next_float() * 0.2 - 0.1) * 2.0) as f64, (rng.next_float() * 0.2) as f64 * 2.0, ((rng.next_float() * 0.2 - 0.1) * 2.0) as f64];
            self.list.push(Orb { pos, prev: pos, vel, value: v, age: 0 });
        }
    }

    /// `ow.h_()`: um tique. Devolve a experiência recolhida pelo jogador, que está com os pés em `player`.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, player: Option<[f64; 3]>) -> i32 {
        let mut gained = 0;
        for o in &mut self.list {
            o.prev = o.pos;
            o.age += 1;
            o.vel[1] -= 0.03;
            if matches!(world.block_id(o.pos[0].floor() as i32, o.pos[1].floor() as i32, o.pos[2].floor() as i32), 10 | 11) {
                // na lava a esfera é jogada para cima
                o.vel = [(o.age as f64 * 7.0).sin() * 0.2f32 as f64, 0.2f32 as f64, (o.age as f64 * 5.0).cos() * 0.2f32 as f64];
            }
            if let Some(p) = player {
                let (dx, dy, dz) = ((p[0] - o.pos[0]) / 8.0, (p[1] + 0.8 - o.pos[1]) / 8.0, (p[2] - o.pos[2]) / 8.0);
                let d = (dx * dx + dy * dy + dz * dz).sqrt();
                let k = 1.0 - d;
                if k > 0.0 {
                    let k = k * k;
                    o.vel[0] += dx / d * k * 0.1;
                    o.vel[1] += dy / d * k * 0.1;
                    o.vel[2] += dz / d * k * 0.1;
                }
                if o.age > 2 && (p[0] - o.pos[0]).abs() < 1.0 && (p[2] - o.pos[2]).abs() < 1.0 && o.pos[1] > p[1] - 0.5 && o.pos[1] < p[1] + 2.0 {
                    gained += o.value;
                    o.age = i32::MAX / 2;
                    continue;
                }
            }
            let (pos, vel, ground) = version.move_particle(world, o.pos, o.vel, 0.25);
            o.pos = pos;
            o.vel = vel;
            let mut f = 0.98f64;
            if ground {
                f = 0.6 * 0.98;
                o.vel[1] *= -0.9;
            }
            o.vel[0] *= f;
            o.vel[1] *= 0.98;
            o.vel[2] *= f;
        }
        self.list.retain(|o| o.age < 6000);
        gained
    }

    /// `adm.a(ow, ...)`: um quadrado voltado para a câmera, do desenho 0 a 10 de `item/xporb.png` (4×4 de 16 px), pulsando de cor.
    pub fn draw(&self, partial: f32, right: Vec3, up: Vec3, tex: Option<usize>, light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<EntityDraw> {
        let Some(tex) = tex else { return Vec::new() };
        let mut vertices = Vec::with_capacity(self.list.len() * 4);
        for o in &self.list {
            let at = |i: usize| (o.prev[i] + (o.pos[i] - o.prev[i]) * partial as f64) as f32;
            let c = Vec3::new(at(0), at(1) + 0.1, at(2));
            let i = icon(o.value);
            let (u0, v0) = ((i % 4) as f32 * 16.0 / 64.0, (i / 4) as f32 * 16.0 / 64.0);
            let (u1, v1) = (u0 + 16.0 / 64.0, v0 + 16.0 / 64.0);
            let t = (o.age as f32 + partial) / 2.0;
            let color = [(t.sin() + 1.0) * 0.5, 1.0, ((t + 4.0 * std::f32::consts::PI / 3.0).sin() + 1.0) * 0.1];
            let (sky, block) = light(c.x.floor() as i32, c.y.floor() as i32, c.z.floor() as i32);
            let l = [sky as f32, block as f32];
            let h = 0.15;
            let corner = |sx: f32, sy: f32, uv: [f32; 2]| Vertex { pos: (c + right * (sx * h) + up * (sy * h)).to_array(), uv, color, light: l };
            vertices.push(corner(-1.0, -1.0, [u0, v1]));
            vertices.push(corner(-1.0, 1.0, [u0, v0]));
            vertices.push(corner(1.0, 1.0, [u1, v0]));
            vertices.push(corner(1.0, -1.0, [u1, v1]));
        }
        vec![EntityDraw { tex, vertices }]
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn amounts_split_like_the_original() {
        assert_eq!(piece(5), 3);
        assert_eq!(piece(40), 37);
        assert_eq!(piece(2), 1);
        assert_eq!(icon(1), 0);
        assert_eq!(icon(3), 1);
        assert_eq!(icon(2477), 10);
        let mut o = Orbs::default();
        o.spawn([0.0; 3], 50, &mut JavaRandom::new(1));
        assert_eq!(o.list.iter().map(|x| x.value).sum::<i32>(), 50);
    }
}
