//! A vara de pesca (`hd`) e o anzol (`ael`, EntityFishHook): o clique direito lança o anzol; na água ele boia e, de vez em quando
//! (1 em 500 por tique, 1 em 300 com chuva caindo nele), o peixe morde por 10 a 39 tiques. Puxar nessa hora traz um peixe cru.
use glam::Vec3;
use mcr_core::{
    jrandom::JavaRandom,
    mesh::Vertex,
    version::{BlockView, GameVersion},
};
use mcr_render::EntityDraw;

pub const ROD: u16 = 346;
pub const RAW_FISH: u16 = 349;
/// `ael.a(0.25F, 0.25F)`.
const SIZE: f64 = 0.25;

pub struct Hook {
    pub pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    /// `ael.h`: preso num bloco (não se mexe mais; some depois de 1200 tiques).
    in_ground: bool,
    ground_ticks: i32,
    /// `ael.ar`: tiques que o peixe ainda fica mordendo.
    bite: i32,
}

/// O que o tique do anzol pede ao jogo.
#[derive(Default)]
pub struct HookEvents {
    pub sounds: Vec<(&'static str, f32, f32, [f64; 3])>,
    /// Respingos: `(posição, velocidade)`.
    pub splashes: Vec<([f64; 3], [f64; 3])>,
}

/// Resultado de puxar a linha (`ael.g()`).
pub struct Reel {
    /// Quanto a vara se desgasta (1 = peixe, 2 = preso no chão, 0 = nada).
    pub wear: i32,
    /// Um peixe sai do anzol em direção ao jogador: `(posição, velocidade)`.
    pub fish: Option<([f64; 3], [f64; 3])>,
}

#[derive(Default)]
pub struct Fishing {
    pub hook: Option<Hook>,
}

impl Hook {
    pub fn debug(&self) -> String {
        format!("pos {:?} vel {:?} chao {} t {}", self.pos, self.vel, self.in_ground, self.ground_ticks)
    }
}

impl Fishing {
    pub fn clear(&mut self) {
        self.hook = None;
    }

    pub fn cast_out(&self) -> bool {
        self.hook.is_some()
    }

    /// `ael.<init>(ry, vi)`: sai do olho, um pouco à direita, a 0,4 de força na direção do olhar e depois `a(v, 1.5, 1.0)`.
    pub fn cast(&mut self, eye: [f64; 3], yaw: f32, pitch: f32, rng: &mut JavaRandom) {
        let rad = std::f32::consts::PI / 180.0;
        let (sy, cy) = ((yaw * rad).sin(), (yaw * rad).cos());
        let (sp, cp) = ((pitch * rad).sin(), (pitch * rad).cos());
        let pos = [eye[0] - (cy * 0.16) as f64, eye[1] - 0.1f32 as f64, eye[2] - (sy * 0.16) as f64];
        let f = 0.4f32;
        let mut v = [(-sy * cp * f) as f64, (-sp * f) as f64, (cy * cp * f) as f64];
        let len = ((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) as f32).sqrt() as f64;
        for c in &mut v {
            *c /= len;
        }
        for c in &mut v {
            *c += rng.next_gaussian() * 0.0075f32 as f64;
        }
        for c in &mut v {
            *c *= 1.5f32 as f64;
        }
        self.hook = Some(Hook { pos, prev: pos, vel: v, in_ground: false, ground_ticks: 0, bite: 0 });
    }

    /// `ael.a()`, um tique. `angler`: os pés do jogador e se ainda segura a vara; `raining_on`: chove no bloco acima do anzol.
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, angler: [f64; 3], holding_rod: bool, raining_on: &dyn Fn(i32, i32, i32) -> bool, rng: &mut JavaRandom) -> HookEvents {
        let mut out = HookEvents::default();
        let Some(h) = self.hook.as_mut() else { return out };
        h.prev = h.pos;
        let d2 = (0..3).map(|i| (h.pos[i] - angler[i]).powi(2)).sum::<f64>();
        if !holding_rod || d2 > 1024.0 {
            self.hook = None;
            return out;
        }
        if h.in_ground {
            // `d`, `e`, `f` nunca são gravados no original: o "bloco" é sempre o ar em (-1, -1, -1), então fica preso até sumir
            h.ground_ticks += 1;
            if h.ground_ticks >= 1200 {
                self.hook = None;
            }
            return out;
        }
        let (pos, vel, _) = version.move_particle(world, h.pos, h.vel, SIZE as f32);
        if (0..3).any(|i| (vel[i] - h.vel[i]).abs() > 1.0e-9) {
            // bateu num bloco (`ry.a(fb, fb)` achou algo): fica preso onde estava
            h.in_ground = true;
            return out;
        }
        h.pos = pos;
        let mut drag = 0.92f32;
        // quanto da caixa (0,25 de altura, em 5 fatias) está dentro da água (`ry.b(c, p.g)`)
        // `move_particle` devolve o centro da caixa; as fatias partem do fundo (`C.b`)
        let bottom = h.pos[1] - SIZE / 2.0;
        let slices = 5;
        let mut wet = 0.0f64;
        for i in 0..slices {
            let y0 = bottom + SIZE * i as f64 / slices as f64;
            let y1 = bottom + SIZE * (i + 1) as f64 / slices as f64;
            if in_water(world, [h.pos[0] - SIZE / 2.0, y0, h.pos[2] - SIZE / 2.0, h.pos[0] + SIZE / 2.0, y1, h.pos[2] + SIZE / 2.0]) {
                wet += 1.0 / slices as f64;
            }
        }
        if wet > 0.0 {
            if h.bite > 0 {
                h.bite -= 1;
            } else {
                let chance = if raining_on(h.pos[0].floor() as i32, h.pos[1].floor() as i32 + 1, h.pos[2].floor() as i32) { 300 } else { 500 };
                if rng.next_int_bound(chance) == 0 {
                    h.bite = rng.next_int_bound(30) + 10;
                    h.vel[1] -= 0.2f32 as f64;
                    out.sounds.push(("random.splash", 0.25, 1.0 + (rng.next_float() - rng.next_float()) * 0.4, h.pos));
                    let top = h.pos[1].floor() as f32;
                    let width = SIZE as f32;
                    let n = 1.0 + width * 20.0;
                    // as bolhas do original sorteiam aqui também; só os respingos são desenhados
                    let mut i = 0.0;
                    while i < n {
                        let _ = (rng.next_float() * 2.0 - 1.0) * width;
                        let _ = (rng.next_float() * 2.0 - 1.0) * width;
                        let _ = rng.next_float();
                        i += 1.0;
                    }
                    let mut i = 0.0;
                    while i < n {
                        let ox = (rng.next_float() * 2.0 - 1.0) * width;
                        let oz = (rng.next_float() * 2.0 - 1.0) * width;
                        out.splashes.push(([h.pos[0] + ox as f64, (top + 1.0) as f64, h.pos[2] + oz as f64], h.vel));
                        i += 1.0;
                    }
                }
            }
        }
        if h.bite > 0 {
            h.vel[1] -= (rng.next_float() * rng.next_float() * rng.next_float()) as f64 * 0.2;
        }
        let up = wet * 2.0 - 1.0;
        h.vel[1] += 0.04f32 as f64 * up;
        if wet > 0.0 {
            drag = (drag as f64 * 0.9) as f32;
            h.vel[1] *= 0.8;
        }
        for c in &mut h.vel {
            *c *= drag as f64;
        }
        out
    }

    /// `ael.g()`: puxa a linha. Com o peixe mordendo, ele voa para o jogador (`eye`: os olhos, de onde o original mede).
    pub fn reel(&mut self, eye: [f64; 3]) -> Reel {
        let Some(h) = self.hook.take() else { return Reel { wear: 0, fish: None } };
        let mut r = Reel { wear: 0, fish: None };
        if h.bite > 0 {
            let d = [eye[0] - h.pos[0], eye[1] - h.pos[1], eye[2] - h.pos[2]];
            let dist = ((d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) as f32).sqrt() as f64;
            let k = 0.1;
            let v = [d[0] * k, d[1] * k + (dist as f32).sqrt() as f64 * 0.08, d[2] * k];
            r.fish = Some((h.pos, v));
            r.wear = 1;
        }
        if h.in_ground {
            r.wear = 2;
        }
        r
    }

    /// `ls.a(...)`: o anzol (`particles.png`, desenho 8×8 na coluna 1, linha 2) voltado para a câmera e a linha preta em curva até a
    /// ponta da vara (`tip`).
    pub fn draw(&self, partial: f32, right: Vec3, up: Vec3, tip: Vec3, tex: Option<usize>, light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<EntityDraw> {
        let (Some(h), Some(tex)) = (self.hook.as_ref(), tex) else { return Vec::new() };
        let at = |i: usize| (h.prev[i] + (h.pos[i] - h.prev[i]) * partial as f64) as f32;
        let c = Vec3::new(at(0), at(1), at(2));
        // o original desenha em `t` (o fundo da caixa); aqui a posição é o centro
        let c = c - Vec3::new(0.0, SIZE as f32 / 2.0, 0.0);
        let (sky, block) = light(c.x.floor() as i32, c.y.floor() as i32, c.z.floor() as i32);
        let l = [sky as f32, block as f32];
        let (u0, u1, v0, v1) = (8.0 / 128.0, 16.0 / 128.0, 16.0 / 128.0, 24.0 / 128.0);
        let half = 0.25;
        let corner = |sx: f32, sy: f32, uv: [f32; 2]| Vertex { pos: (c + right * (sx * half) + up * (sy * half)).to_array(), uv, color: [1.0; 3], light: l };
        let mut vertices = vec![corner(-1.0, -1.0, [u0, v1]), corner(-1.0, 1.0, [u0, v0]), corner(1.0, 1.0, [u1, v0]), corner(1.0, -1.0, [u1, v1])];
        // a linha: 16 trechos de `hook + (dx·t, dy·(t²+t)/2 + 0,25, dz·t)`, em quadrados finos com um pixel preto da textura
        let start = c + Vec3::new(0.0, 0.25, 0.0);
        let d = tip - start;
        let point = |t: f32| Vec3::new(c.x + d.x * t, c.y + d.y * (t * t + t) * 0.5 + 0.25, c.z + d.z * t);
        let black = [12.5 / 128.0, 20.5 / 128.0];
        let fwd = right.cross(up);
        let n = 16;
        for i in 0..n {
            let (a, b) = (point(i as f32 / n as f32), point((i + 1) as f32 / n as f32));
            let side = (b - a).cross(fwd).normalize_or_zero() * 0.008;
            let v = |p: Vec3| Vertex { pos: p.to_array(), uv: black, color: [0.0; 3], light: l };
            vertices.extend([v(a - side), v(a + side), v(b + side), v(b - side)]);
            vertices.extend([v(b - side), v(b + side), v(a + side), v(a - side)]);
        }
        vec![EntityDraw { tex, vertices }]
    }
}

/// `ry.b(c, p.g)`: algum bloco de água na caixa tem a superfície acima do fundo da caixa.
fn in_water(world: &dyn BlockView, b: [f64; 6]) -> bool {
    for x in b[0].floor() as i32..(b[3] + 1.0).floor() as i32 {
        for y in b[1].floor() as i32..(b[4] + 1.0).floor() as i32 {
            for z in b[2].floor() as i32..(b[5] + 1.0).floor() as i32 {
                if matches!(world.block_id(x, y, z), 8 | 9) {
                    let meta = world.meta(x, y, z);
                    let top = if meta < 8 { (y + 1) as f64 - meta as f64 / 8.0 } else { (y + 1) as f64 };
                    if top >= b[1] {
                        return true;
                    }
                }
            }
        }
    }
    false
}

/// `ls.a(...)` em primeira pessoa: a ponta da vara, `(-0,5, 0,03, 0,8)` girado pelo olhar a partir dos olhos.
pub fn rod_tip(eye: [f64; 3], yaw: f32, pitch: f32) -> Vec3 {
    let rot_x = |v: Vec3, a: f32| {
        let (c, s) = (a.cos(), a.sin());
        Vec3::new(v.x, v.y * c + v.z * s, v.z * c - v.y * s)
    };
    let rot_y = |v: Vec3, a: f32| {
        let (c, s) = (a.cos(), a.sin());
        Vec3::new(v.x * c + v.z * s, v.y, v.z * c - v.x * s)
    };
    let rad = std::f32::consts::PI / 180.0;
    let v = rot_y(rot_x(Vec3::new(-0.5, 0.03, 0.8), -pitch * rad), -yaw * rad);
    Vec3::new(eye[0] as f32, eye[1] as f32, eye[2] as f32) + v
}

#[cfg(test)]
mod tests {
    use super::*;
    use mcr_v1_0::V1_0;

    struct Pond;
    impl BlockView for Pond {
        fn block_id(&self, _x: i32, y: i32, _z: i32) -> u16 {
            match y {
                ..=59 => 1,
                60..=62 => 9,
                _ => 0,
            }
        }
        fn meta(&self, _x: i32, _y: i32, _z: i32) -> u8 {
            0
        }
        fn column_loaded(&self, _x: i32, _z: i32) -> bool {
            true
        }
    }

    #[test]
    fn o_anzol_boia_e_o_peixe_morde() {
        let mut f = Fishing::default();
        let mut rng = JavaRandom::new(7);
        f.cast([0.0, 64.62, 0.0], 0.0, 30.0, &mut rng);
        let mut bit = false;
        for _ in 0..6000 {
            f.tick(&Pond, &V1_0, [0.0, 63.0, 0.0], true, &|_, _, _| false, &mut rng);
            let h = f.hook.as_ref().expect("o anzol some");
            if h.bite > 0 {
                bit = true;
                break;
            }
        }
        let h = f.hook.as_ref().unwrap();
        assert!(h.pos[1] > 62.0 && h.pos[1] < 63.2, "boia perto da superfície: {}", h.pos[1]);
        assert!(bit, "o peixe nunca mordeu");
        let r = f.reel([0.0, 64.62, 0.0]);
        assert_eq!(r.wear, 1);
        assert!(r.fish.is_some());
        assert!(!f.cast_out());
    }

    #[test]
    fn sem_a_vara_o_anzol_some() {
        let mut f = Fishing::default();
        let mut rng = JavaRandom::new(1);
        f.cast([0.0, 64.62, 0.0], 0.0, 0.0, &mut rng);
        f.tick(&Pond, &V1_0, [0.0, 63.0, 0.0], false, &|_, _, _| false, &mut rng);
        assert!(!f.cast_out());
    }
}

