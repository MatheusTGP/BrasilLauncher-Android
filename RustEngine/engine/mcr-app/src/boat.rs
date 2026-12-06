//! Barcos (`no`, EntityBoat): flutuam na água, o jogador senta e rema andando (o barco soma 20% da velocidade de quem está dentro),
//! batem em paredes e se quebram a mais de 0,2 de velocidade, e soltam 3 tábuas e 2 gravetos ao serem destruídos.
use mcr_core::version::{BlockView, GameVersion, MobView};

pub const BOAT_ITEM: u16 = 333;
/// O tipo da `MobView` do barco (o modelo fica no fim da lista de modelos).
pub const BOAT_KIND: u8 = 16;

struct Boat {
    id: u32,
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    yaw: f32,
    prev_yaw: f32,
    /// `no.g()` (dano acumulado) e `no.h()` (tiques da sacudida).
    damage: i32,
    hurt: i32,
}

#[derive(Default)]
pub struct Boats {
    list: Vec<Boat>,
    next_id: u32,
    /// O barco em que o jogador está sentado (`id`).
    pub riding: Option<u32>,
}

/// O que um tique do barco pede ao app.
#[derive(Default)]
pub struct BoatEvents {
    /// Itens a soltar `(posição, id, quantidade)`.
    pub drops: Vec<([f64; 3], u16, i32)>,
    /// Aguapés destruídos pelo casco.
    pub lilies: Vec<[i32; 3]>,
    /// Respingos a criar: `(posição, velocidade)`.
    pub splashes: Vec<([f64; 3], [f64; 3])>,
}

fn is_water(id: u16) -> bool {
    matches!(id, 8 | 9)
}

impl Boats {
    pub fn clear(&mut self) {
        self.list.clear();
        self.riding = None;
    }

    /// Para depurar (`MCRUST_BOAT`): um barco em `pos`, sem exigir água.
    pub fn spawn_at(&mut self, pos: [f64; 3]) {
        self.next_id += 1;
        self.list.push(Boat { id: self.next_id, pos, prev: pos, vel: [0.0; 3], yaw: 0.0, prev_yaw: 0.0, damage: 0, hurt: 0 });
    }

    /// `agl.a` (item barco): onde o olhar encontra água a até 5 blocos, nasce um barco virado para onde o jogador olha.
    pub fn place(&mut self, world: &dyn BlockView, eye: [f64; 3], look: [f64; 3], player_yaw: f32) -> bool {
        let mut t = 0.0;
        while t < 5.0 {
            let p = [eye[0] + look[0] * t, eye[1] + look[1] * t, eye[2] + look[2] * t];
            let cell = [p[0].floor() as i32, p[1].floor() as i32, p[2].floor() as i32];
            let id = world.block_id(cell[0], cell[1], cell[2]);
            if is_water(id) {
                let yaw = (((player_yaw * 4.0 / 360.0 + 0.5).floor() as i32 & 3) - 1) as f32 * 90.0;
                let pos = [cell[0] as f64 + 0.5, cell[1] as f64 + 0.5, cell[2] as f64 + 0.5];
                self.next_id += 1;
                self.list.push(Boat { id: self.next_id, pos, prev: pos, vel: [0.0; 3], yaw, prev_yaw: yaw, damage: 0, hurt: 0 });
                return true;
            }
            if id != 0 {
                return false;
            }
            t += 0.1;
        }
        false
    }

    fn ray(b: &Boat, eye: [f64; 3], look: [f64; 3], reach: f64) -> Option<f64> {
        let min = [b.pos[0] - 0.85, b.pos[1] - 0.4, b.pos[2] - 0.85];
        let max = [b.pos[0] + 0.85, b.pos[1] + 0.4, b.pos[2] + 0.85];
        let (mut t0, mut t1) = (0.0f64, reach);
        for a in 0..3 {
            if look[a].abs() < 1.0e-9 {
                if eye[a] < min[a] || eye[a] > max[a] {
                    return None;
                }
            } else {
                let (mut a0, mut a1) = ((min[a] - eye[a]) / look[a], (max[a] - eye[a]) / look[a]);
                if a0 > a1 {
                    std::mem::swap(&mut a0, &mut a1);
                }
                t0 = t0.max(a0);
                t1 = t1.min(a1);
            }
        }
        (t0 <= t1).then_some(t0)
    }

    /// O barco mais perto no caminho do olhar: `(id, distância)`.
    pub fn pick(&self, eye: [f64; 3], look: [f64; 3], reach: f64) -> Option<(u32, f64)> {
        self.list.iter().filter_map(|b| Self::ray(b, eye, look, reach).map(|d| (b.id, d))).min_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
    }

    /// `no.a(pm, int)`: um golpe soma `10 × dano`; passando de 40 o barco se desfaz.
    pub fn hit(&mut self, id: u32, damage: i32) -> Option<BoatEvents> {
        let b = self.list.iter_mut().find(|b| b.id == id)?;
        b.hurt = 10;
        b.damage += damage.max(1) * 10;
        if b.damage > 40 {
            let at = b.pos;
            self.list.retain(|b| b.id != id);
            if self.riding == Some(id) {
                self.riding = None;
            }
            return Some(BoatEvents { drops: vec![(at, 5, 3), (at, 280, 2)], lilies: Vec::new(), splashes: Vec::new() });
        }
        Some(BoatEvents::default())
    }

    /// A posição dos olhos do jogador sentado.
    pub fn rider_eye(&self) -> Option<[f64; 3]> {
        let id = self.riding?;
        let b = self.list.iter().find(|b| b.id == id)?;
        let a = (b.yaw as f64).to_radians();
        Some([b.pos[0] + a.cos() * 0.4, b.pos[1] + 0.82, b.pos[2] + a.sin() * 0.4])
    }

    /// `no.a()`: um tique de todos os barcos. `rider` é a velocidade horizontal de quem está sentado.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, rider: [f64; 3], rng: &mut mcr_core::jrandom::JavaRandom) -> BoatEvents {
        let mut out = BoatEvents::default();
        let riding = self.riding;
        let mut broken: Vec<u32> = Vec::new();
        for b in &mut self.list {
            if b.hurt > 0 {
                b.hurt -= 1;
            }
            if b.damage > 0 {
                b.damage -= 1;
            }
            b.prev = b.pos;
            b.prev_yaw = b.yaw;
            // a fração do casco dentro da água (5 fatias)
            let (bottom, top) = (b.pos[1] - 0.3, b.pos[1] + 0.3);
            let mut frac = 0.0;
            for i in 0..5 {
                let y = bottom + (top - bottom) * (i as f64 + 0.5) / 5.0 - 0.125;
                if is_water(world.block_id(b.pos[0].floor() as i32, y.floor() as i32, b.pos[2].floor() as i32)) {
                    frac += 0.2;
                }
            }
            if frac < 1.0 {
                b.vel[1] += 0.04f32 as f64 * (frac * 2.0 - 1.0);
            } else {
                if b.vel[1] < 0.0 {
                    b.vel[1] /= 2.0;
                }
                b.vel[1] += 0.007f32 as f64;
            }
            if riding == Some(b.id) {
                b.vel[0] += rider[0] * 0.2;
                b.vel[2] += rider[2] * 0.2;
            }
            for i in [0, 2] {
                b.vel[i] = b.vel[i].clamp(-0.4, 0.4);
            }
            let before = (b.vel[0] * b.vel[0] + b.vel[2] * b.vel[2]).sqrt();
            let (pos, vel, ground) = version.move_particle(world, b.pos, b.vel, 0.6);
            let hit_wall = (vel[0] - b.vel[0]).abs() > 1.0e-6 || (vel[2] - b.vel[2]).abs() > 1.0e-6;
            b.pos = pos;
            b.vel = vel;
            if ground {
                for v in &mut b.vel {
                    *v *= 0.5;
                }
            }
            if !hit_wall || before <= 0.2 {
                b.vel[0] *= 0.99f32 as f64;
                b.vel[1] *= 0.95f32 as f64;
                b.vel[2] *= 0.99f32 as f64;
            } else {
                // bateu depressa numa parede: o barco se quebra
                broken.push(b.id);
                out.drops.push((b.pos, 5, 3));
                out.drops.push((b.pos, 280, 2));
            }
            // vira para onde se move (no máximo 20° por tique)
            let (dx, dz) = (b.prev[0] - b.pos[0], b.prev[2] - b.pos[2]);
            let mut target = b.yaw as f64;
            if dx * dx + dz * dz > 0.001 {
                target = dz.atan2(dx).to_degrees();
            }
            let mut d = target - b.yaw as f64;
            while d >= 180.0 {
                d -= 360.0;
            }
            while d < -180.0 {
                d += 360.0;
            }
            b.yaw += d.clamp(-20.0, 20.0) as f32;
            // respingos (`no.a()`): a mais de 0,15 de velocidade, `1 + 60 × velocidade` gotas por tique ao redor do casco
            let speed = (b.vel[0] * b.vel[0] + b.vel[2] * b.vel[2]).sqrt();
            if speed > 0.15 {
                let (c, s) = ((b.yaw as f64).to_radians().cos(), (b.yaw as f64).to_radians().sin());
                let mut n = 0.0;
                while n < 1.0 + speed * 60.0 {
                    n += 1.0;
                    let along = rng.next_float() as f64 * 2.0 - 1.0;
                    let side = (rng.next_int_bound(2) * 2 - 1) as f64 * 0.7;
                    let at = if rng.next_int_bound(2) == 0 {
                        [b.pos[0] - c * along * 0.8 + s * side, b.pos[1] - 0.125, b.pos[2] - s * along * 0.8 - c * side]
                    } else {
                        [b.pos[0] + c + s * along * 0.7, b.pos[1] - 0.125, b.pos[2] + s - c * along * 0.7]
                    };
                    out.splashes.push((at, b.vel));
                }
            }
            // aguapés no caminho
            for k in 0..4 {
                let cx = (b.pos[0] + ((k % 2) as f64 - 0.5) * 0.8).floor() as i32;
                let cz = (b.pos[2] + ((k / 2) as f64 - 0.5) * 0.8).floor() as i32;
                let cy = b.pos[1].floor() as i32;
                if world.block_id(cx, cy, cz) == 111 {
                    out.lilies.push([cx, cy, cz]);
                }
            }
        }
        if !broken.is_empty() {
            self.list.retain(|b| !broken.contains(&b.id));
            if self.riding.is_some_and(|r| broken.contains(&r)) {
                self.riding = None;
            }
        }
        out
    }

    pub fn views(&self, world: &dyn BlockView) -> Vec<MobView> {
        self.list
            .iter()
            .map(|b| {
                let light = world.light(b.pos[0].floor() as i32, b.pos[1].floor() as i32, b.pos[2].floor() as i32);
                MobView {
                    id: 1_000_000 + b.id,
                    kind: BOAT_KIND,
                    pos: b.pos,
                    prev: b.prev,
                    body_yaw: b.yaw,
                    prev_body_yaw: b.prev_yaw,
                    head_yaw: 0.0,
                    head_pitch: 0.0,
                    limb_swing: 0.0,
                    limb_amount: 0.0,
                    age: 0.0,
                    hurt: b.hurt,
                    death: 0,
                    extra: 0.0,
                    size: [1.5, 0.6],
                    light: [light.0 as f32, light.1 as f32],
                }
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use mcr_v1_0::V1_0;

    /// Pedra até y = 60, água de 61 a 63, ar acima.
    struct Lake;

    impl BlockView for Lake {
        fn block_id(&self, _x: i32, y: i32, _z: i32) -> u16 {
            if y <= 60 { 1 } else if y <= 63 { 9 } else { 0 }
        }
        fn column_loaded(&self, _x: i32, _z: i32) -> bool {
            true
        }
    }

    #[test]
    fn a_boat_floats_gets_pushed_by_its_rider_and_breaks_after_five_hits() {
        let mut boats = Boats::default();
        // olhando para baixo, para a água
        assert!(boats.place(&Lake, [0.5, 66.0, 0.5], [0.0, -1.0, 0.0], 0.0));
        let (id, _) = boats.pick([0.5, 66.0, 0.5], [0.0, -1.0, 0.0], 8.0).expect("o barco está embaixo");
        for _ in 0..200 {
            boats.tick(&Lake, &V1_0, [0.0; 3], &mut mcr_core::jrandom::JavaRandom::new(1));
        }
        let y = boats.views(&Lake)[0].pos[1];
        assert!(y > 62.0 && y < 64.6, "o barco devia boiar na superfície: y = {y}");
        // o jogador empurra
        boats.riding = Some(id);
        for _ in 0..40 {
            boats.tick(&Lake, &V1_0, [0.15, 0.0, 0.0], &mut mcr_core::jrandom::JavaRandom::new(1));
        }
        assert!(boats.views(&Lake)[0].pos[0] > 2.0, "o barco devia andar para leste");
        // cinco golpes de mão (dano 1 → +10 cada) o destroem
        for n in 1..=5 {
            let ev = boats.hit(id, 1).unwrap();
            assert_eq!(!ev.drops.is_empty(), n == 5, "só o quinto golpe destrói");
        }
        assert!(boats.views(&Lake).is_empty());
        assert!(boats.riding.is_none());
    }
}

#[cfg(test)]
mod draw_tests {
    use super::*;
    use mcr_v1_0::V1_0;

    struct Lake;

    impl BlockView for Lake {
        fn block_id(&self, _x: i32, y: i32, _z: i32) -> u16 {
            if y <= 60 { 1 } else if y <= 63 { 9 } else { 0 }
        }
        fn column_loaded(&self, _x: i32, _z: i32) -> bool {
            true
        }
    }

    #[test]
    fn the_boat_produces_vertices_around_its_position() {
        let mut boats = Boats::default();
        assert!(boats.place(&Lake, [0.5, 66.0, 0.5], [0.0, -1.0, 0.0], 0.0));
        let views = boats.views(&Lake);
        let models = V1_0.mob_models();
        assert_eq!(models.len(), 18);
        let atlas = mcr_core::assets::Atlas::placeholder(16, 16, 16);
        let registry = mcr_core::block::BlockRegistry::new();
        let out = crate::mobdraw::build(&views, &models, &V1_0, 0.0, &|_| Some(30), &registry, &atlas);
        let g = out.iter().find(|e| e.tex == 30).expect("deveria haver desenho do barco");
        assert!(g.vertices.len() >= 5 * 24);
        let p = views[0].pos;
        for v in &g.vertices {
            assert!((v.pos[0] as f64 - p[0]).abs() < 1.6 && (v.pos[1] as f64 - p[1]).abs() < 1.0 && (v.pos[2] as f64 - p[2]).abs() < 1.6, "vértice longe: {:?} vs {:?}", v.pos, p);
        }
    }
}
