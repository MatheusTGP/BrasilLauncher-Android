//! Carrinhos de mina (`vm`, EntityMinecart): seguem os trilhos (curvas, subidas, trilho elétrico que acelera ou freia, trilho detector), o
//! jogador senta e empurra, a gravidade os leva a rolar morro abaixo e batem em quem encosta. Tipos: 0 comum, 2 com fornalha (carvão
//! o empurra). O carrinho com baú (tipo 1) fica de fora: não há onde guardar os itens.
use mcr_core::{
    jrandom::JavaRandom,
    version::{BlockView, GameVersion, MobView},
};

pub const CART_ITEM: u16 = 328;
pub const FURNACE_CART_ITEM: u16 = 343;
pub const CART_KIND: u8 = 17;

/// `vm.g`: para cada forma de trilho, as duas pontas (dx, dy, dz) em relação ao centro da célula.
const SHAPES: [[[i32; 3]; 2]; 10] = [
    [[0, 0, -1], [0, 0, 1]],
    [[-1, 0, 0], [1, 0, 0]],
    [[-1, -1, 0], [1, 0, 0]],
    [[-1, 0, 0], [1, -1, 0]],
    [[0, 0, -1], [0, -1, 1]],
    [[0, -1, -1], [0, 0, 1]],
    [[0, 0, 1], [1, 0, 0]],
    [[0, 0, 1], [-1, 0, 0]],
    [[0, 0, -1], [-1, 0, 0]],
    [[0, 0, -1], [1, 0, 0]],
];

/// A altura do centro do carrinho acima da base (`ia.L`).
const L: f64 = 0.35;

struct Cart {
    id: u32,
    /// 0 comum, 2 com fornalha.
    kind: u8,
    /// Posição do centro (`s`, `t`, `u`) e velocidade.
    pos: [f64; 3],
    prev: [f64; 3],
    vel: [f64; 3],
    yaw: f32,
    prev_yaw: f32,
    flip: bool,
    damage: i32,
    hurt: i32,
    /// Carrinho com fornalha: tiques de carvão e a direção do empurrão.
    fuel: i32,
    push: [f64; 2],
    tilt: f32,
}

#[derive(Default)]
pub struct Carts {
    list: Vec<Cart>,
    next_id: u32,
    pub riding: Option<u32>,
}

#[derive(Default)]
pub struct CartEvents {
    /// `(posição, item, quantidade)` a soltar.
    pub drops: Vec<([f64; 3], u16, i32)>,
    /// Empurrão que o jogador recebe ao encostar (`vm.e`).
    pub push_player: [f64; 3],
}

fn is_rail(id: u16) -> bool {
    matches!(id, 27 | 28 | 66)
}

fn rail_at(world: &dyn BlockView, x: i32, y: i32, z: i32) -> bool {
    is_rail(world.block_id(x, y, z))
}

/// `vm.i(x, y, z)`: o ponto do trilho debaixo de `(x, y, z)` mais perto do carrinho (com a altura da subida).
fn on_rail(world: &dyn BlockView, mut x: f64, mut y: f64, mut z: f64) -> Option<[f64; 3]> {
    let (bx, mut by, bz) = (x.floor() as i32, y.floor() as i32, z.floor() as i32);
    if rail_at(world, bx, by - 1, bz) {
        by -= 1;
    }
    let id = world.block_id(bx, by, bz);
    if !is_rail(id) {
        return None;
    }
    let mut meta = world.meta(bx, by, bz) as usize;
    if id != 66 {
        meta &= 7;
    }
    y = by as f64;
    if (2..=5).contains(&meta) {
        y = by as f64 + 1.0;
    }
    let g = SHAPES[meta.min(9)];
    let (p0x, p0y, p0z) = (bx as f64 + 0.5 + g[0][0] as f64 * 0.5, by as f64 + 0.5 + g[0][1] as f64 * 0.5, bz as f64 + 0.5 + g[0][2] as f64 * 0.5);
    let (p1x, p1y, p1z) = (bx as f64 + 0.5 + g[1][0] as f64 * 0.5, by as f64 + 0.5 + g[1][1] as f64 * 0.5, bz as f64 + 0.5 + g[1][2] as f64 * 0.5);
    let (dx, dy, dz) = (p1x - p0x, (p1y - p0y) * 2.0, p1z - p0z);
    let t = if dx == 0.0 {
        x = bx as f64 + 0.5;
        z - bz as f64
    } else if dz == 0.0 {
        z = bz as f64 + 0.5;
        x - bx as f64
    } else {
        ((x - p0x) * dx + (z - p0z) * dz) * 2.0
    };
    x = p0x + dx * t;
    y = p0y + dy * t;
    z = p0z + dz * t;
    if dy < 0.0 {
        y += 1.0;
    }
    if dy > 0.0 {
        y += 0.5;
    }
    Some([x, y, z])
}

/// `vm.a(x, y, z, distância)`: o ponto do trilho um pouco à frente ou atrás (para inclinar o desenho na subida).
fn ahead(world: &dyn BlockView, mut x: f64, y: f64, mut z: f64, dist: f64) -> Option<[f64; 3]> {
    let (bx, mut by, bz) = (x.floor() as i32, y.floor() as i32, z.floor() as i32);
    if rail_at(world, bx, by - 1, bz) {
        by -= 1;
    }
    let id = world.block_id(bx, by, bz);
    if !is_rail(id) {
        return None;
    }
    let mut meta = world.meta(bx, by, bz) as usize;
    if id != 66 {
        meta &= 7;
    }
    let mut ty = by as f64;
    if (2..=5).contains(&meta) {
        ty = by as f64 + 1.0;
    }
    let g = SHAPES[meta.min(9)];
    let (mut dx, mut dz) = ((g[1][0] - g[0][0]) as f64, (g[1][2] - g[0][2]) as f64);
    let len = (dx * dx + dz * dz).sqrt();
    dx /= len;
    dz /= len;
    x += dx * dist;
    z += dz * dist;
    if g[0][1] != 0 && x.floor() as i32 - bx == g[0][0] && z.floor() as i32 - bz == g[0][2] {
        ty += g[0][1] as f64;
    } else if g[1][1] != 0 && x.floor() as i32 - bx == g[1][0] && z.floor() as i32 - bz == g[1][2] {
        ty += g[1][1] as f64;
    }
    on_rail(world, x, ty, z)
}

impl Carts {
    pub fn clear(&mut self) {
        self.list.clear();
        self.riding = None;
    }

    pub fn len(&self) -> usize {
        self.list.len()
    }

    pub fn is_empty(&self) -> bool {
        self.list.is_empty()
    }

    /// Posições dos carrinhos (para o trilho detector).
    pub fn positions(&self) -> Vec<[f64; 3]> {
        self.list.iter().map(|c| c.pos).collect()
    }

    /// `abp.a` (item carrinho): só em cima de um trilho.
    pub fn place(&mut self, world: &dyn BlockView, cell: [i32; 3], item: u16) -> bool {
        if !rail_at(world, cell[0], cell[1], cell[2]) {
            return false;
        }
        let kind = if item == FURNACE_CART_ITEM { 2 } else { 0 };
        self.next_id += 1;
        let pos = [cell[0] as f64 + 0.5, cell[1] as f64 + 0.5, cell[2] as f64 + 0.5];
        self.list.push(Cart { id: self.next_id, kind, pos, prev: pos, vel: [0.0; 3], yaw: 0.0, prev_yaw: 0.0, flip: false, damage: 0, hurt: 0, fuel: 0, push: [0.0; 2], tilt: 0.0 });
        true
    }

    fn ray(c: &Cart, eye: [f64; 3], look: [f64; 3], reach: f64) -> Option<f64> {
        let min = [c.pos[0] - 0.55, c.pos[1] - 0.4, c.pos[2] - 0.55];
        let max = [c.pos[0] + 0.55, c.pos[1] + 0.4, c.pos[2] + 0.55];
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

    pub fn pick(&self, eye: [f64; 3], look: [f64; 3], reach: f64) -> Option<(u32, f64)> {
        self.list.iter().filter_map(|c| Self::ray(c, eye, look, reach).map(|d| (c.id, d))).min_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
    }

    /// `vm.a(pm, int)`: cada golpe soma `10 × dano`; passando de 40 solta o carrinho (e a fornalha).
    pub fn hit(&mut self, id: u32, damage: i32) -> Option<CartEvents> {
        let c = self.list.iter_mut().find(|c| c.id == id)?;
        c.hurt = 10;
        c.damage += damage.max(1) * 10;
        if c.damage > 40 {
            let (at, kind) = (c.pos, c.kind);
            self.list.retain(|c| c.id != id);
            if self.riding == Some(id) {
                self.riding = None;
            }
            let mut drops = vec![(at, CART_ITEM, 1)];
            if kind == 2 {
                drops.push((at, 61, 1));
            }
            return Some(CartEvents { drops, ..Default::default() });
        }
        Some(CartEvents::default())
    }

    /// `vm.c(vi)`: clique direito. O comum senta o jogador; o de fornalha aceita carvão e é empurrado para longe de quem clica.
    /// Devolve se o clique foi usado e se gastou um carvão.
    pub fn interact(&mut self, id: u32, player: [f64; 3], holding_coal: bool) -> (bool, bool) {
        let Some(c) = self.list.iter_mut().find(|c| c.id == id) else { return (false, false) };
        if c.kind == 0 {
            self.riding = Some(id);
            return (true, false);
        }
        let mut used = false;
        if holding_coal {
            c.fuel += 3600;
            used = true;
        }
        c.push = [c.pos[0] - player[0], c.pos[2] - player[2]];
        (true, used)
    }

    pub fn rider_eye(&self) -> Option<[f64; 3]> {
        let id = self.riding?;
        let c = self.list.iter().find(|c| c.id == id)?;
        Some([c.pos[0], c.pos[1] + 0.82 - 0.35, c.pos[2]])
    }

    /// `vm.a()`: um tique de todos os carrinhos. `player` são os pés do jogador (para ser empurrado e empurrar).
    pub fn tick(&mut self, world: &dyn BlockView, version: &dyn GameVersion, player: Option<[f64; 3]>, opaque: &dyn Fn(u16) -> bool) -> CartEvents {
        let mut out = CartEvents::default();
        let riding = self.riding;
        for c in &mut self.list {
            if c.hurt > 0 {
                c.hurt -= 1;
            }
            if c.damage > 0 {
                c.damage -= 1;
            }
            c.prev = c.pos;
            c.prev_yaw = c.yaw;
            c.vel[1] -= 0.04f32 as f64;
            let rider = riding == Some(c.id);
            let (x, mut y, z) = (c.pos[0].floor() as i32, c.pos[1].floor() as i32, c.pos[2].floor() as i32);
            if rail_at(world, x, y - 1, z) {
                y -= 1;
            }
            let max = 0.4;
            let slope_push = 0.0078125;
            let id = world.block_id(x, y, z);
            if is_rail(id) {
                let before = on_rail(world, c.pos[0], c.pos[1], c.pos[2]);
                let mut meta = world.meta(x, y, z) as usize;
                let powered_rail = id == 27;
                let boost = powered_rail && meta & 8 != 0;
                let brake = powered_rail && !boost;
                if id != 66 {
                    meta &= 7;
                }
                c.pos[1] = y as f64;
                if (2..=5).contains(&meta) {
                    c.pos[1] = y as f64 + 1.0;
                }
                match meta {
                    2 => c.vel[0] -= slope_push,
                    3 => c.vel[0] += slope_push,
                    4 => c.vel[2] += slope_push,
                    5 => c.vel[2] -= slope_push,
                    _ => {}
                }
                let g = SHAPES[meta.min(9)];
                let (mut dx, mut dz) = ((g[1][0] - g[0][0]) as f64, (g[1][2] - g[0][2]) as f64);
                let len = (dx * dx + dz * dz).sqrt();
                if c.vel[0] * dx + c.vel[2] * dz < 0.0 {
                    dx = -dx;
                    dz = -dz;
                }
                let speed = (c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2]).sqrt();
                c.vel[0] = speed * dx / len;
                c.vel[2] = speed * dz / len;
                if brake {
                    let s = (c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2]).sqrt();
                    if s < 0.03 {
                        c.vel = [0.0; 3];
                    } else {
                        c.vel[0] *= 0.5;
                        c.vel[1] = 0.0;
                        c.vel[2] *= 0.5;
                    }
                }
                let (p0x, p0z) = (x as f64 + 0.5 + g[0][0] as f64 * 0.5, z as f64 + 0.5 + g[0][2] as f64 * 0.5);
                let (p1x, p1z) = (x as f64 + 0.5 + g[1][0] as f64 * 0.5, z as f64 + 0.5 + g[1][2] as f64 * 0.5);
                let (dx, dz) = (p1x - p0x, p1z - p0z);
                let t = if dx == 0.0 {
                    c.pos[0] = x as f64 + 0.5;
                    c.pos[2] - z as f64
                } else if dz == 0.0 {
                    c.pos[2] = z as f64 + 0.5;
                    c.pos[0] - x as f64
                } else {
                    ((c.pos[0] - p0x) * dx + (c.pos[2] - p0z) * dz) * 2.0
                };
                c.pos[0] = p0x + dx * t;
                c.pos[2] = p0z + dz * t;
                c.pos[1] += L;
                let (mut vx, mut vz) = (c.vel[0], c.vel[2]);
                if rider {
                    vx *= 0.75;
                    vz *= 0.75;
                }
                vx = vx.clamp(-max, max);
                vz = vz.clamp(-max, max);
                // anda ao longo do trilho (com colisão)
                let (np, _, _) = version.move_particle(world, c.pos, [vx, 0.0, vz], 0.7);
                c.pos = np;
                if g[0][1] != 0 && c.pos[0].floor() as i32 - x == g[0][0] && c.pos[2].floor() as i32 - z == g[0][2] {
                    c.pos[1] += g[0][1] as f64;
                } else if g[1][1] != 0 && c.pos[0].floor() as i32 - x == g[1][0] && c.pos[2].floor() as i32 - z == g[1][2] {
                    c.pos[1] += g[1][1] as f64;
                }
                if rider {
                    c.vel[0] *= 0.997f32 as f64;
                    c.vel[1] = 0.0;
                    c.vel[2] *= 0.997f32 as f64;
                } else {
                    if c.kind == 2 {
                        let pl = (c.push[0] * c.push[0] + c.push[1] * c.push[1]).sqrt();
                        if pl > 0.01 {
                            c.push[0] /= pl;
                            c.push[1] /= pl;
                            let accel = 0.04;
                            c.vel[0] *= 0.8f32 as f64;
                            c.vel[1] = 0.0;
                            c.vel[2] *= 0.8f32 as f64;
                            c.vel[0] += c.push[0] * accel;
                            c.vel[2] += c.push[1] * accel;
                        } else {
                            c.vel[0] *= 0.9f32 as f64;
                            c.vel[1] = 0.0;
                            c.vel[2] *= 0.9f32 as f64;
                        }
                    }
                    c.vel[0] *= 0.96f32 as f64;
                    c.vel[1] = 0.0;
                    c.vel[2] *= 0.96f32 as f64;
                }
                if let (Some(after), Some(before)) = (on_rail(world, c.pos[0], c.pos[1], c.pos[2]), before) {
                    let dy = (before[1] - after[1]) * 0.05;
                    let s = (c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2]).sqrt();
                    if s > 0.0 {
                        c.vel[0] = c.vel[0] / s * (s + dy);
                        c.vel[2] = c.vel[2] / s * (s + dy);
                    }
                    c.pos[1] = after[1];
                }
                let (nx, nz) = (c.pos[0].floor() as i32, c.pos[2].floor() as i32);
                if nx != x || nz != z {
                    let s = (c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2]).sqrt();
                    c.vel[0] = s * (nx - x) as f64;
                    c.vel[2] = s * (nz - z) as f64;
                }
                if c.kind == 2 {
                    let pl = (c.push[0] * c.push[0] + c.push[1] * c.push[1]).sqrt();
                    if pl > 0.01 && c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2] > 0.001 {
                        let (px, pz) = (c.push[0] / pl, c.push[1] / pl);
                        if px * c.vel[0] + pz * c.vel[2] < 0.0 {
                            c.push = [0.0; 2];
                        } else {
                            c.push = [c.vel[0], c.vel[2]];
                        }
                    }
                }
                if boost {
                    let s = (c.vel[0] * c.vel[0] + c.vel[2] * c.vel[2]).sqrt();
                    if s > 0.01 {
                        c.vel[0] += c.vel[0] / s * 0.06;
                        c.vel[2] += c.vel[2] / s * 0.06;
                    } else if meta == 1 {
                        if opaque(world.block_id(x - 1, y, z)) {
                            c.vel[0] = 0.02;
                        } else if opaque(world.block_id(x + 1, y, z)) {
                            c.vel[0] = -0.02;
                        }
                    } else if meta == 0 {
                        if opaque(world.block_id(x, y, z - 1)) {
                            c.vel[2] = 0.02;
                        } else if opaque(world.block_id(x, y, z + 1)) {
                            c.vel[2] = -0.02;
                        }
                    }
                }
                c.tilt = match (ahead(world, c.pos[0], c.pos[1], c.pos[2], 0.3), ahead(world, c.pos[0], c.pos[1], c.pos[2], -0.3)) {
                    (Some(a), Some(b)) => {
                        let (dx, dy, dz) = (a[0] - b[0], a[1] - b[1], a[2] - b[2]);
                        let h = (dx * dx + dz * dz).sqrt();
                        if h > 1.0e-6 { (dy / h).atan() as f32 * 73.0 } else { 0.0 }
                    }
                    _ => 0.0,
                };
            } else {
                // fora do trilho cai e desliza como uma caixa
                c.vel[0] = c.vel[0].clamp(-max, max);
                c.vel[2] = c.vel[2].clamp(-max, max);
                let (np, nv, ground) = version.move_particle(world, c.pos, c.vel, 0.7);
                c.pos = np;
                c.vel = nv;
                if ground {
                    for v in &mut c.vel {
                        *v *= 0.5;
                    }
                } else {
                    for v in &mut c.vel {
                        *v *= 0.95f32 as f64;
                    }
                }
                c.tilt = 0.0;
            }
            // vira para onde anda (e inverte quando troca de sentido)
            let (dx, dz) = (c.prev[0] - c.pos[0], c.prev[2] - c.pos[2]);
            if dx * dx + dz * dz > 0.001 {
                c.yaw = dz.atan2(dx).to_degrees() as f32;
                if c.flip {
                    c.yaw += 180.0;
                }
            }
            let mut d = (c.yaw - c.prev_yaw) as f64;
            while d >= 180.0 {
                d -= 360.0;
            }
            while d < -180.0 {
                d += 360.0;
            }
            if !(-170.0..170.0).contains(&d) {
                c.yaw += 180.0;
                c.flip = !c.flip;
            }
            if c.fuel > 0 {
                c.fuel -= 1;
            }
            if c.fuel <= 0 {
                c.push = [0.0; 2];
            }
            // o jogador a pé empurra o carrinho (`vm.e`) e é empurrado de volta
            if let Some(p) = player.filter(|_| !rider) {
                let (dx, dz) = (p[0] - c.pos[0], p[2] - c.pos[2]);
                if dx.abs() < 1.0 && dz.abs() < 1.0 && p[1] > c.pos[1] - 1.0 && p[1] < c.pos[1] + 0.6 {
                    let d2 = dx * dx + dz * dz;
                    if d2 >= 1.0e-4 {
                        let d = d2.sqrt();
                        let k = (1.0 / d).min(1.0) * 0.1f32 as f64 * 0.5;
                        let (ax, az) = (dx / d * k, dz / d * k);
                        c.vel[0] -= ax;
                        c.vel[2] -= az;
                        out.push_player[0] += ax / 4.0;
                        out.push_player[2] += az / 4.0;
                    }
                }
            }
        }
        let _ = JavaRandom::new(0);
        out
    }

    pub fn views(&self, world: &dyn BlockView) -> Vec<MobView> {
        self.list
            .iter()
            .map(|c| {
                let light = world.light(c.pos[0].floor() as i32, c.pos[1].floor() as i32, c.pos[2].floor() as i32);
                MobView {
                    id: 2_000_000 + c.id,
                    kind: CART_KIND,
                    pos: c.pos,
                    prev: c.prev,
                    body_yaw: c.yaw,
                    prev_body_yaw: c.prev_yaw,
                    head_yaw: 0.0,
                    head_pitch: c.tilt,
                    limb_swing: 0.0,
                    limb_amount: 0.0,
                    age: 0.0,
                    hurt: c.hurt,
                    death: 0,
                    extra: 0.0,
                    size: [0.98, 0.7],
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

    /// Pedra até y = 60; trilho leste-oeste em y = 61 ao longo de z = 0, com um trecho elétrico ligado entre x = 10 e 12.
    struct Track {
        powered: bool,
    }

    impl BlockView for Track {
        fn block_id(&self, x: i32, y: i32, z: i32) -> u16 {
            if y <= 60 {
                1
            } else if y == 61 && z == 0 && (0..=40).contains(&x) {
                if (10..=12).contains(&x) { 27 } else { 66 }
            } else {
                0
            }
        }
        fn meta(&self, x: i32, y: i32, z: i32) -> u8 {
            if y == 61 && z == 0 && (10..=12).contains(&x) { 1 | if self.powered { 8 } else { 0 } } else { 1 }
        }
        fn column_loaded(&self, _x: i32, _z: i32) -> bool {
            true
        }
    }

    fn run(world: &Track, ticks: usize) -> Carts {
        let mut carts = Carts::default();
        assert!(carts.place(world, [5, 61, 0], CART_ITEM));
        carts.list[0].vel = [0.3, 0.0, 0.0];
        for _ in 0..ticks {
            carts.tick(world, &V1_0, None, &|id| V1_0.opaque_cube(id));
        }
        carts
    }

    #[test]
    fn a_cart_follows_the_rail_and_slows_down() {
        let w = Track { powered: false };
        let c = run(&w, 40);
        let p = c.views(&w)[0].pos;
        assert!(p[0] > 8.0, "andou ao longo do trilho: {p:?}");
        assert!((p[2] - 0.5).abs() < 1.0e-6, "ficou no eixo do trilho: {p:?}");
        assert!(p[1] > 61.3 && p[1] < 61.6, "à altura do trilho: {p:?}");
    }

    #[test]
    fn powered_rail_boosts_and_unpowered_rail_brakes() {
        let fast = run(&Track { powered: true }, 60).views(&Track { powered: true })[0].pos[0];
        let slow = run(&Track { powered: false }, 60).views(&Track { powered: false })[0].pos[0];
        assert!(fast > slow + 3.0, "elétrico ligado {fast}, desligado {slow}");
    }

    #[test]
    fn a_boat_like_hit_breaks_the_cart_and_a_rider_sits() {
        let w = Track { powered: false };
        let mut carts = Carts::default();
        carts.place(&w, [5, 61, 0], CART_ITEM);
        let id = carts.list[0].id;
        assert_eq!(carts.interact(id, [5.0, 62.0, 0.5], false), (true, false));
        assert_eq!(carts.riding, Some(id));
        for n in 1..=5 {
            let ev = carts.hit(id, 1).unwrap();
            assert_eq!(!ev.drops.is_empty(), n == 5);
        }
        assert!(carts.is_empty() && carts.riding.is_none());
    }
}
