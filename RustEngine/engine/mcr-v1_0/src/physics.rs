//! Física de entidades do 1.0: porte fiel de `c` (caixa de colisão), `ia.b(dx, dy, dz)` (mover com colisão e degrau), `ia.a(float,
//! float, float)` (aceleração), `nq.d(strafe, forward)` (andar, nadar, escada) e do laço de vida de `nq.c()` (pulo e entrada).
//! Aritmética igual à do Java: `float` é `f32`, `double` é `f64`, e as constantes `0.98F`, `0.8F`... são `f32` ampliadas para `f64`.
//! Ainda fora do porte: empurrão de água corrente, teia (`I`), dano de queda, caixas de degraus/cercas (usam só a caixa de `yy.b`).
use crate::{
    block_data::{COLLISION, MATERIAL_B_SOLID, MATERIAL_D, MATERIAL_ID, SLIPPERINESS},
    terrain::{cos, sin},
};

const MATERIAL_WATER: u8 = 6;
const MATERIAL_LAVA: u8 = 7;
const LADDER: u8 = 65;
const H: i32 = 128;

#[inline]
fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

/// `c`: caixa alinhada aos eixos.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Aabb {
    pub min_x: f64,
    pub min_y: f64,
    pub min_z: f64,
    pub max_x: f64,
    pub max_y: f64,
    pub max_z: f64,
}

impl Aabb {
    pub fn new(min_x: f64, min_y: f64, min_z: f64, max_x: f64, max_y: f64, max_z: f64) -> Self {
        Self { min_x, min_y, min_z, max_x, max_y, max_z }
    }

    /// `c.a(dx, dy, dz)`: estende a caixa na direção do movimento.
    pub fn expand_toward(&self, dx: f64, dy: f64, dz: f64) -> Aabb {
        let mut b = *self;
        if dx < 0.0 { b.min_x += dx }
        if dx > 0.0 { b.max_x += dx }
        if dy < 0.0 { b.min_y += dy }
        if dy > 0.0 { b.max_y += dy }
        if dz < 0.0 { b.min_z += dz }
        if dz > 0.0 { b.max_z += dz }
        b
    }

    /// `c.b(dx, dy, dz)`: cresce (ou encolhe, se negativo) nos dois lados.
    pub fn grow(&self, dx: f64, dy: f64, dz: f64) -> Aabb {
        Aabb::new(self.min_x - dx, self.min_y - dy, self.min_z - dz, self.max_x + dx, self.max_y + dy, self.max_z + dz)
    }

    /// `c.c(dx, dy, dz)`: cópia deslocada.
    pub fn offset(&self, dx: f64, dy: f64, dz: f64) -> Aabb {
        Aabb::new(self.min_x + dx, self.min_y + dy, self.min_z + dz, self.max_x + dx, self.max_y + dy, self.max_z + dz)
    }

    /// `c.e(dx, dy, dz)`: encolhe nos dois lados.
    pub fn shrink(&self, dx: f64, dy: f64, dz: f64) -> Aabb {
        Aabb::new(self.min_x + dx, self.min_y + dy, self.min_z + dz, self.max_x - dx, self.max_y - dy, self.max_z - dz)
    }

    /// `c.d(dx, dy, dz)`: desloca no lugar.
    pub fn translate(&mut self, dx: f64, dy: f64, dz: f64) {
        self.min_x += dx;
        self.min_y += dy;
        self.min_z += dz;
        self.max_x += dx;
        self.max_y += dy;
        self.max_z += dz;
    }

    /// `c.a(c, double)`: quanto `ent` pode andar em x contra esta caixa (`self`).
    pub fn clip_x(&self, ent: &Aabb, mut dx: f64) -> f64 {
        if ent.max_y <= self.min_y || ent.min_y >= self.max_y {
            return dx;
        }
        if ent.max_z <= self.min_z || ent.min_z >= self.max_z {
            return dx;
        }
        if dx > 0.0 && ent.max_x <= self.min_x {
            let d = self.min_x - ent.max_x;
            if d < dx {
                dx = d;
            }
        }
        if dx < 0.0 && ent.min_x >= self.max_x {
            let d = self.max_x - ent.min_x;
            if d > dx {
                dx = d;
            }
        }
        dx
    }

    /// `c.b(c, double)`: em y.
    pub fn clip_y(&self, ent: &Aabb, mut dy: f64) -> f64 {
        if ent.max_x <= self.min_x || ent.min_x >= self.max_x {
            return dy;
        }
        if ent.max_z <= self.min_z || ent.min_z >= self.max_z {
            return dy;
        }
        if dy > 0.0 && ent.max_y <= self.min_y {
            let d = self.min_y - ent.max_y;
            if d < dy {
                dy = d;
            }
        }
        if dy < 0.0 && ent.min_y >= self.max_y {
            let d = self.max_y - ent.min_y;
            if d > dy {
                dy = d;
            }
        }
        dy
    }

    /// `c.c(c, double)`: em z.
    pub fn clip_z(&self, ent: &Aabb, mut dz: f64) -> f64 {
        if ent.max_x <= self.min_x || ent.min_x >= self.max_x {
            return dz;
        }
        if ent.max_y <= self.min_y || ent.min_y >= self.max_y {
            return dz;
        }
        if dz > 0.0 && ent.max_z <= self.min_z {
            let d = self.min_z - ent.max_z;
            if d < dz {
                dz = d;
            }
        }
        if dz < 0.0 && ent.min_z >= self.max_z {
            let d = self.max_z - ent.min_z;
            if d > dz {
                dz = d;
            }
        }
        dz
    }

    /// `c.a(c)`: as caixas se sobrepõem.
    pub fn intersects(&self, o: &Aabb) -> bool {
        if o.max_x <= self.min_x || o.min_x >= self.max_x {
            return false;
        }
        if o.max_y <= self.min_y || o.min_y >= self.max_y {
            return false;
        }
        !(o.max_z <= self.min_z) && !(o.min_z >= self.max_z)
    }
}

/// O que a física lê do mundo (sem carregar chunks).
pub trait BlockSource {
    fn block_at(&self, x: i32, y: i32, z: i32) -> u8;
    fn meta_at(&self, x: i32, y: i32, z: i32) -> u8;
    /// `ry.i(x, c/2, z)`: a coluna está carregada.
    fn column_loaded(&self, x: i32, z: i32) -> bool;
}

/// `ry.a(ia, c)`: as caixas de colisão dos blocos que tocam `aabb`.
pub fn collisions(world: &dyn BlockSource, aabb: &Aabb) -> Vec<Aabb> {
    let mut out = Vec::new();
    let (x0, x1) = (floor(aabb.min_x), floor(aabb.max_x + 1.0));
    let (y0, y1) = (floor(aabb.min_y), floor(aabb.max_y + 1.0));
    let (z0, z1) = (floor(aabb.min_z), floor(aabb.max_z + 1.0));
    for x in x0..x1 {
        for z in z0..z1 {
            if world.column_loaded(x, z) {
                for y in (y0 - 1)..y1 {
                    let id = world.block_at(x, y, z);
                    if let Some(b) = COLLISION[id as usize] {
                        let bb = Aabb::new(x as f64 + b[0], y as f64 + b[1], z as f64 + b[2], x as f64 + b[3], y as f64 + b[4], z as f64 + b[5]);
                        if aabb.intersects(&bb) {
                            out.push(bb);
                        }
                    }
                }
            }
        }
    }
    out
}

/// `agw.e(meta)`: altura do líquido (0..1) pelo metadado.
fn liquid_height(meta: u8) -> f32 {
    let m = if meta >= 8 { 0 } else { meta };
    (m as f32 + 1.0f32) / 9.0f32
}

fn box_cells(b: &Aabb) -> (i32, i32, i32, i32, i32, i32) {
    (floor(b.min_x), floor(b.max_x + 1.0), floor(b.min_y), floor(b.max_y + 1.0), floor(b.min_z), floor(b.max_z + 1.0))
}

/// `ry.a(c, p.g, ia)`: há água na caixa (sem o empurrão da correnteza).
fn water_in_box(world: &dyn BlockSource, b: &Aabb) -> bool {
    let (x0, x1, y0, y1, z0, z1) = box_cells(b);
    for x in x0..x1 {
        for z in z0..z1 {
            if !world.column_loaded(x, z) {
                return false;
            }
        }
    }
    let mut found = false;
    for x in x0..x1 {
        for y in y0..y1 {
            for z in z0..z1 {
                let id = world.block_at(x, y, z);
                if id != 0 && MATERIAL_ID[id as usize] == MATERIAL_WATER {
                    let top = y as f64 + 1.0 - liquid_height(world.meta_at(x, y, z)) as f64;
                    if y1 as f64 >= top {
                        found = true;
                    }
                }
            }
        }
    }
    found
}

/// `agw.c(kq,x,y,z)`: a profundidade da água na célula (0 = fonte), ou -1 se não é água.
fn water_depth(world: &dyn BlockSource, x: i32, y: i32, z: i32) -> i32 {
    let id = world.block_at(x, y, z);
    if id == 0 || MATERIAL_ID[id as usize] != MATERIAL_WATER {
        return -1;
    }
    let m = world.meta_at(x, y, z) as i32;
    if m >= 8 { 0 } else { m }
}

fn normalize(v: [f64; 3]) -> [f64; 3] {
    let len = (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt();
    if len < 1.0E-4 { [0.0; 3] } else { [v[0] / len, v[1] / len, v[2] / len] }
}

/// `agw.e(kq,x,y,z,lado)` na água: o vizinho é sólido (nem água nem gelo).
fn solid_for_flow(world: &dyn BlockSource, x: i32, y: i32, z: i32) -> bool {
    let id = world.block_at(x, y, z) as usize;
    MATERIAL_ID[id] != MATERIAL_WATER && MATERIAL_ID[id] != MATERIAL_ID[79] && MATERIAL_B_SOLID[id]
}

/// `agw.g(kq,x,y,z)`: o vetor (unitário) da correnteza na célula de água.
fn flow_vector(world: &dyn BlockSource, x: i32, y: i32, z: i32) -> [f64; 3] {
    let mut v = [0.0f64; 3];
    let here = water_depth(world, x, y, z);
    for side in 0..4 {
        let (nx, ny, nz) = match side { 0 => (x - 1, y, z), 1 => (x, y, z - 1), 2 => (x + 1, y, z), _ => (x, y, z + 1) };
        let d = water_depth(world, nx, ny, nz);
        if d < 0 {
            if !MATERIAL_D[world.block_at(nx, ny, nz) as usize] {
                let below = water_depth(world, nx, ny - 1, nz);
                if below >= 0 {
                    let k = below - (here - 8);
                    v[0] += ((nx - x) * k) as f64;
                    v[1] += ((ny - y) * k) as f64;
                    v[2] += ((nz - z) * k) as f64;
                }
            }
        } else {
            let k = d - here;
            v[0] += ((nx - x) * k) as f64;
            v[1] += ((ny - y) * k) as f64;
            v[2] += ((nz - z) * k) as f64;
        }
    }
    if world.meta_at(x, y, z) >= 8 {
        let near = [(x, z - 1), (x, z + 1), (x - 1, z), (x + 1, z)];
        let mut solid = near.iter().any(|&(a, b)| solid_for_flow(world, a, y, b));
        solid = solid || near.iter().any(|&(a, b)| solid_for_flow(world, a, y + 1, b));
        if solid {
            let n = normalize(v);
            v = [n[0], n[1] - 6.0, n[2]];
        }
    }
    normalize(v)
}

/// `ry.a(c, p.g, ia)`: há água na caixa; devolve também a soma normalizada das correntezas (a velocidade que empurra é 0,014 vezes ela).
fn water_push(world: &dyn BlockSource, b: &Aabb) -> Option<[f64; 3]> {
    if !water_in_box(world, b) {
        return None;
    }
    let (x0, x1, y0, y1, z0, z1) = box_cells(b);
    let mut sum = [0.0f64; 3];
    for x in x0..x1 {
        for y in y0..y1 {
            for z in z0..z1 {
                let id = world.block_at(x, y, z);
                if id != 0 && MATERIAL_ID[id as usize] == MATERIAL_WATER && y1 as f64 >= y as f64 + 1.0 - liquid_height(world.meta_at(x, y, z)) as f64 {
                    let f = flow_vector(world, x, y, z);
                    sum = [sum[0] + f[0], sum[1] + f[1], sum[2] + f[2]];
                }
            }
        }
    }
    Some(normalize(sum))
}

/// `ry.a(c, p.h)`: há lava na caixa.
fn lava_in_box(world: &dyn BlockSource, b: &Aabb) -> bool {
    let (x0, x1, y0, y1, z0, z1) = box_cells(b);
    for x in x0..x1 {
        for y in y0..y1 {
            for z in z0..z1 {
                let id = world.block_at(x, y, z);
                if id != 0 && MATERIAL_ID[id as usize] == MATERIAL_LAVA {
                    return true;
                }
            }
        }
    }
    false
}

/// `ry.b(c)`: algum líquido na caixa.
fn any_liquid_in_box(world: &dyn BlockSource, b: &Aabb) -> bool {
    let (mut x0, x1, mut y0, y1, mut z0, z1) = box_cells(b);
    if b.min_x < 0.0 {
        x0 -= 1;
    }
    if b.min_y < 0.0 {
        y0 -= 1;
    }
    if b.min_z < 0.0 {
        z0 -= 1;
    }
    for x in x0..x1 {
        for y in y0..y1 {
            for z in z0..z1 {
                let id = world.block_at(x, y, z);
                if id != 0 && crate::block_data::MATERIAL_A_LIQUID[id as usize] {
                    return true;
                }
            }
        }
    }
    false
}

/// Um jogador (`vi`): os campos têm o nome original entre parênteses.
#[derive(Clone, Debug)]
pub struct Player {
    /// posição dos pés + altura dos olhos (`s`, `t`, `u`): `t` é a altura dos OLHOS
    pub x: f64,
    pub y: f64,
    pub z: f64,
    /// velocidade (`v`, `w`, `x`)
    pub vx: f64,
    pub vy: f64,
    pub vz: f64,
    /// rotação (`y` guinada, `z` inclinação)
    pub yaw: f32,
    pub pitch: f32,
    /// `C`
    pub bb: Aabb,
    /// `D`
    pub on_ground: bool,
    /// `E`: bateu na parede
    pub hit_wall: bool,
    /// `F`: colisão vertical
    pub hit_vertical: bool,
    /// `L`: altura dos olhos acima da base (1,62)
    pub eye: f32,
    /// `U`: suavização de degrau
    pub y_size: f32,
    /// `V`: altura do degrau (0,5)
    pub step_height: f32,
    /// `M`, `N`
    pub width: f32,
    pub height: f32,
    /// `Q`
    pub fall_distance: f32,
    /// Distância de queda com que o jogador acabou de pousar (`ia.a(dy, noChão)` chama `c(queda)`); quem usa lê e zera.
    pub landing: f32,
    /// Pulou neste tique (`nq.ak()`); quem usa lê e zera.
    pub jumped: bool,
    /// `ab`: está na água (atualizado por [`Player::tick`])
    pub in_water: bool,
    /// entrada: `q()`, `X()`, `bu`, `br`, `bs`
    pub sneaking: bool,
    pub sprinting: bool,
    pub jumping: bool,
    pub strafe: f32,
    pub forward: f32,
    /// `L.b`: voando (criativo); o toque duplo no pulo liga e desliga (`bM`, 7 tiques).
    pub flying: bool,
    pub fly_timer: i32,
    pub prev_jump: bool,
    /// `d`: espera entre pulos
    jump_delay: i32,
    /// `aI`, `aJ`: velocidade no chão e no ar
    speed_ground: f32,
    speed_air: f32,
}

impl Player {
    /// `vi`: 0,6 × 1,8, olhos a 1,62, degrau de 0,5.
    pub fn new(x: f64, y_eyes: f64, z: f64) -> Self {
        let mut p = Self {
            x,
            y: y_eyes,
            z,
            vx: 0.0,
            vy: 0.0,
            vz: 0.0,
            yaw: 0.0,
            pitch: 0.0,
            bb: Aabb::new(0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
            on_ground: false,
            hit_wall: false,
            hit_vertical: false,
            eye: 1.62f32,
            y_size: 0.0,
            step_height: 0.5f32,
            width: 0.6f32,
            height: 1.8f32,
            fall_distance: 0.0,
            landing: 0.0,
            jumped: false,
            in_water: false,
            sneaking: false,
            sprinting: false,
            jumping: false,
            strafe: 0.0,
            forward: 0.0,
            flying: false,
            fly_timer: 0,
            prev_jump: false,
            jump_delay: 0,
            speed_ground: 0.1f32,
            speed_air: 0.02f32,
        };
        p.set_position(x, y_eyes, z);
        p
    }

    /// `ia.d(x, y, z)`: põe o jogador na posição e recalcula a caixa.
    pub fn set_position(&mut self, x: f64, y: f64, z: f64) {
        self.x = x;
        self.y = y;
        self.z = z;
        let half = (self.width / 2.0f32) as f64;
        let base = y - self.eye as f64 + self.y_size as f64;
        self.bb = Aabb::new(x - half, base, z - half, x + half, base + self.height as f64, z + half);
    }

    /// `ia.a(float strafe, float forward, float speed)`: soma aceleração na direção em que o jogador olha.
    fn accelerate(&mut self, strafe: f32, forward: f32, speed: f32) {
        let mut strafe = strafe;
        let mut forward = forward;
        let mut len = ((strafe * strafe + forward * forward) as f64).sqrt() as f32;
        if !(len < 0.01f32) {
            if len < 1.0f32 {
                len = 1.0f32;
            }
            len = speed / len;
            strafe *= len;
            forward *= len;
            let s = sin(self.yaw * std::f32::consts::PI / 180.0f32);
            let c = cos(self.yaw * std::f32::consts::PI / 180.0f32);
            self.vx += (strafe * c - forward * s) as f64;
            self.vz += (forward * c + strafe * s) as f64;
        }
    }

    /// `ia.e(dx, dy, dz)`: a caixa deslocada não bate em nada nem está em líquido.
    fn offset_is_free(&self, world: &dyn BlockSource, dx: f64, dy: f64, dz: f64) -> bool {
        let b = self.bb.offset(dx, dy, dz);
        collisions(world, &b).is_empty() && !any_liquid_in_box(world, &b)
    }

    /// `ia.b(dx, dy, dz)`: move com colisão, degrau e (agachado) borda.
    pub fn move_entity(&mut self, world: &dyn BlockSource, mut dx: f64, mut dy: f64, mut dz: f64) {
        self.y_size *= 0.4f32;
        let start_x = self.x;
        let start_z = self.z;
        let (orig_dx, orig_dy, orig_dz) = (dx, dy, dz);
        let (mut keep_dx, mut keep_dz) = (orig_dx, orig_dz);
        let start_bb = self.bb;
        let edge_guard = self.on_ground && self.sneaking;
        if edge_guard {
            let step = 0.05;
            while dx != 0.0 && collisions(world, &self.bb.offset(dx, -1.0, 0.0)).is_empty() {
                if dx < step && dx >= -step {
                    dx = 0.0;
                } else if dx > 0.0 {
                    dx -= step;
                } else {
                    dx += step;
                }
                keep_dx = dx;
            }
            while dz != 0.0 && collisions(world, &self.bb.offset(0.0, -1.0, dz)).is_empty() {
                if dz < step && dz >= -step {
                    dz = 0.0;
                } else if dz > 0.0 {
                    dz -= step;
                } else {
                    dz += step;
                }
                keep_dz = dz;
            }
        }

        let mut boxes = collisions(world, &self.bb.expand_toward(dx, dy, dz));
        for b in &boxes {
            dy = b.clip_y(&self.bb, dy);
        }
        self.bb.translate(0.0, dy, 0.0);
        let touched_ground = self.on_ground || (orig_dy != dy && orig_dy < 0.0);
        for b in &boxes {
            dx = b.clip_x(&self.bb, dx);
        }
        self.bb.translate(dx, 0.0, 0.0);
        for b in &boxes {
            dz = b.clip_z(&self.bb, dz);
        }
        self.bb.translate(0.0, 0.0, dz);

        // degrau: tenta subir `step_height` e andar, e fica com o que foi mais longe
        let step = self.step_height as f64;
        if self.step_height > 0.0f32 && touched_ground && (edge_guard || self.y_size < 0.05f32) && (keep_dx != dx || keep_dz != dz) {
            let (saved_dx, saved_dy, saved_dz) = (dx, dy, dz);
            dx = keep_dx;
            dy = step;
            dz = keep_dz;
            let after_first = self.bb;
            self.bb = start_bb;
            boxes = collisions(world, &self.bb.expand_toward(dx, dy, dz));
            for b in &boxes {
                dy = b.clip_y(&self.bb, dy);
            }
            self.bb.translate(0.0, dy, 0.0);
            for b in &boxes {
                dx = b.clip_x(&self.bb, dx);
            }
            self.bb.translate(dx, 0.0, 0.0);
            for b in &boxes {
                dz = b.clip_z(&self.bb, dz);
            }
            self.bb.translate(0.0, 0.0, dz);
            // (o ramo `!J` do original nunca roda: `J` é verdadeiro)
            dy = -step;
            for b in &boxes {
                dy = b.clip_y(&self.bb, dy);
            }
            self.bb.translate(0.0, dy, 0.0);
            if saved_dx * saved_dx + saved_dz * saved_dz >= dx * dx + dz * dz {
                dx = saved_dx;
                dy = saved_dy;
                dz = saved_dz;
                self.bb = after_first;
            } else {
                let frac = self.bb.min_y - (self.bb.min_y as i32) as f64;
                if frac > 0.0 {
                    self.y_size = (self.y_size as f64 + (frac + 0.01)) as f32;
                }
            }
        }

        self.x = (self.bb.min_x + self.bb.max_x) / 2.0;
        self.y = self.bb.min_y + self.eye as f64 - self.y_size as f64;
        self.z = (self.bb.min_z + self.bb.max_z) / 2.0;
        self.hit_wall = keep_dx != dx || keep_dz != dz;
        self.hit_vertical = orig_dy != dy;
        self.on_ground = orig_dy != dy && orig_dy < 0.0;
        // `ia.a(dy, onGround)`: distância de queda
        if self.on_ground {
            if self.fall_distance > 0.0 {
                self.landing += self.fall_distance;
            }
            self.fall_distance = 0.0;
        } else if dy < 0.0 {
            self.fall_distance = (self.fall_distance as f64 - dy) as f32;
        }
        if keep_dx != dx {
            self.vx = 0.0;
        }
        if orig_dy != dy {
            self.vy = 0.0;
        }
        if keep_dz != dz {
            self.vz = 0.0;
        }
        let _ = (start_x, start_z);
    }

    fn on_ladder(&self, world: &dyn BlockSource) -> bool {
        world.block_at(floor(self.x), floor(self.bb.min_y), floor(self.z)) == LADDER
    }

    fn ground_friction(&self, world: &dyn BlockSource) -> f32 {
        let mut f = 0.91f32;
        if self.on_ground {
            f = 0.54600006f32;
            let id = world.block_at(floor(self.x), floor(self.bb.min_y) - 1, floor(self.z));
            if id > 0 {
                f = SLIPPERINESS[id as usize] * 0.91f32;
            }
        }
        f
    }

    /// `nq.d(strafe, forward)`: aplica a entrada ao movimento (água, lava, escada, chão e ar).
    fn travel(&mut self, world: &dyn BlockSource, strafe: f32, forward: f32) {
        let lava = lava_in_box(world, &self.bb.grow(-0.1f32 as f64, -0.4f32 as f64, -0.1f32 as f64));
        if self.in_water {
            let y0 = self.y;
            self.accelerate(strafe, forward, 0.02f32);
            self.move_entity(world, self.vx, self.vy, self.vz);
            self.vx *= 0.8f32 as f64;
            self.vy *= 0.8f32 as f64;
            self.vz *= 0.8f32 as f64;
            self.vy -= 0.02;
            if self.hit_wall && self.offset_is_free(world, self.vx, self.vy + 0.6f32 as f64 - self.y + y0, self.vz) {
                self.vy = 0.3f32 as f64;
            }
        } else if lava {
            let y0 = self.y;
            self.accelerate(strafe, forward, 0.02f32);
            self.move_entity(world, self.vx, self.vy, self.vz);
            self.vx *= 0.5;
            self.vy *= 0.5;
            self.vz *= 0.5;
            self.vy -= 0.02;
            if self.hit_wall && self.offset_is_free(world, self.vx, self.vy + 0.6f32 as f64 - self.y + y0, self.vz) {
                self.vy = 0.3f32 as f64;
            }
        } else {
            let mut friction = self.ground_friction(world);
            let k = 0.16277136f32 / (friction * friction * friction);
            let speed = if self.on_ground { self.speed_ground * k } else { self.speed_air };
            self.accelerate(strafe, forward, speed);
            friction = self.ground_friction(world);
            let ladder = self.on_ladder(world);
            if ladder {
                let lim = 0.15f32 as f64;
                self.vx = self.vx.clamp(-lim, lim);
                self.vz = self.vz.clamp(-lim, lim);
                self.fall_distance = 0.0;
                if self.vy < -0.15 {
                    self.vy = -0.15;
                }
                if self.sneaking && self.vy < 0.0 {
                    self.vy = 0.0;
                }
            }
            self.move_entity(world, self.vx, self.vy, self.vz);
            if self.hit_wall && ladder {
                self.vy = 0.2;
            }
            self.vy -= 0.08;
            self.vy *= 0.98f32 as f64;
            self.vx *= friction as f64;
            self.vz *= friction as f64;
        }
    }

    /// `nq.ak()`: o pulo.
    fn jump(&mut self) {
        self.vy = 0.42f32 as f64;
        self.jumped = true;
        if self.sprinting {
            let r = self.yaw * ((std::f64::consts::PI / 180.0) as f32); // `(float)(Math.PI / 180.0)`: uma constante só
            self.vx -= (sin(r) * 0.2f32) as f64;
            self.vz += (cos(r) * 0.2f32) as f64;
        }
    }

    /// Um tique do jogador: `ia.w()` (a água) e `vi.c()` + `nq.c()` (velocidades, pulo e movimento). A entrada é lida de
    /// `strafe`, `forward`, `jumping`, `sneaking` e `sprinting` (o chamador aplica o fator 0,3 do agachar, como o jogo faz).
    pub fn tick(&mut self, world: &dyn BlockSource) {
        // ia.w(): detecção de água
        let probe = self.bb.grow(0.0, -0.4f32 as f64, 0.0).shrink(0.001, 0.001, 0.001);
        if let Some(push) = water_push(world, &probe) {
            self.vx += push[0] * 0.014;
            self.vy += push[1] * 0.014;
            self.vz += push[2] * 0.014;
            self.fall_distance = 0.0;
            self.in_water = true;
        } else {
            self.in_water = false;
        }

        // vi.c(): velocidades de entrada (corrida soma 30%)
        self.speed_ground = 0.1f32;
        self.speed_air = 0.02f32;
        if self.sprinting {
            self.speed_ground = (self.speed_ground as f64 + 0.1f32 as f64 * 0.3) as f32;
            self.speed_air = (self.speed_air as f64 + 0.02f32 as f64 * 0.3) as f32;
        }

        // nq.c()
        if self.jump_delay > 0 {
            self.jump_delay -= 1;
        }
        if self.flying {
            // `acq.d()` + `vi.a(float, float)`: voando, pulo sobe e agachar desce 0,15; a queda não acumula e o ar anda a 0,05
            if self.sneaking {
                self.vy -= 0.15;
            }
            if self.jumping {
                self.vy += 0.15;
            }
            self.speed_air = if self.sprinting { 0.1f32 } else { 0.05f32 };
            self.strafe *= 0.98f32;
            self.forward *= 0.98f32;
            let (s, f) = (self.strafe, self.forward);
            let vy = self.vy;
            self.travel(world, s, f);
            self.vy = vy * 0.6;
            self.fall_distance = 0.0;
            if self.on_ground {
                self.flying = false;
            }
            return;
        }
        let lava = lava_in_box(world, &self.bb.grow(-0.1f32 as f64, -0.4f32 as f64, -0.1f32 as f64));
        if self.jumping {
            if self.in_water || lava {
                self.vy += 0.04f32 as f64;
            } else if self.on_ground && self.jump_delay == 0 {
                self.jump();
                self.jump_delay = 10;
            }
        } else {
            self.jump_delay = 0;
        }
        self.strafe *= 0.98f32;
        self.forward *= 0.98f32;
        let (s, f) = (self.strafe, self.forward);
        self.travel(world, s, f);
    }
}

impl BlockSource for crate::world::World {
    fn block_at(&self, x: i32, y: i32, z: i32) -> u8 {
        if y < 0 || y >= H {
            return 0;
        }
        self.chunk(x >> 4, z >> 4).map(|c| c.blocks[(((x & 15) as usize) << 11) | (((z & 15) as usize) << 7) | y as usize]).unwrap_or(0)
    }

    fn meta_at(&self, x: i32, y: i32, z: i32) -> u8 {
        if y < 0 || y >= H {
            return 0;
        }
        self.chunk(x >> 4, z >> 4).map(|c| c.meta.get((x & 15) as usize, y as usize, (z & 15) as usize)).unwrap_or(0)
    }

    fn column_loaded(&self, x: i32, z: i32) -> bool {
        self.is_loaded(x >> 4, z >> 4)
    }
}

impl Player {
    /// `ia.a(p.g)`: a altura dos olhos está dentro da água (reduz a velocidade de quebra).
    pub fn head_in_water(&self, world: &dyn BlockSource) -> bool {
        let eye = self.y;
        let (bx, by, bz) = (floor(self.x), floor(eye), floor(self.z));
        let id = world.block_at(bx, by, bz);
        if id != 0 && MATERIAL_ID[id as usize] == MATERIAL_WATER {
            let h = liquid_height(world.meta_at(bx, by, bz)) - 0.11111111f32;
            let top = by as f32 + 1.0f32 - h;
            (eye as f32) < top
        } else {
            false
        }
    }
}
