//! Os mobs do 1.0: física e movimento de `nq` (EntityLiving) e `ww` (EntityCreature), os animais (porco `fd`, vaca, ovelha, galinha) e os
//! monstros (zumbi, esqueleto, creeper, aranha). A física é a mesma do jogador (`physics::Player`); o caminho até o alvo é uma caminhada
//! em linha reta que pula quando bate num bloco (o localizador de caminhos `rw` ainda não foi portado).
use mcr_core::{
    inventory::ItemStack,
    jrandom::JavaRandom,
    version::{BlockView, MobEvent, MobModel, MobView, ModelPart, Mobs, PartPose},
};
use std::sync::OnceLock;

use crate::physics::{BlockSource, Player};

pub const PIG: u8 = 0;
pub const COW: u8 = 1;
pub const SHEEP: u8 = 2;
pub const CHICKEN: u8 = 3;
pub const ZOMBIE: u8 = 4;
pub const SKELETON: u8 = 5;
pub const CREEPER: u8 = 6;
pub const SPIDER: u8 = 7;
pub const ARROW: u8 = 8;
/// Dinamite acesa (`ahq`/`pq`): cai, pisca e explode em 80 tiques.
pub const TNT: u8 = 9;
/// `aby` (enderman): só ataca quem o provoca.
pub const ENDERMAN: u8 = 10;
/// `aar` (slime) nos tamanhos 1, 2 e 4.
pub const SLIME1: u8 = 11;
pub const SLIME2: u8 = 12;
pub const SLIME4: u8 = 13;
/// `op` (lula) e `aik` (lobo).
pub const SQUID: u8 = 14;
pub const WOLF: u8 = 15;

fn is_slime(kind: u8) -> bool {
    (SLIME1..=SLIME4).contains(&kind)
}

/// `aar.i()`: o chunk é de slime (1 em 10, pela semente do mundo).
pub fn slime_chunk(seed: i64, cx: i32, cz: i32) -> bool {
    let s = seed
        .wrapping_add(cx.wrapping_mul(cx).wrapping_mul(4987142) as i64)
        .wrapping_add(cx.wrapping_mul(5947611) as i64)
        .wrapping_add((cz.wrapping_mul(cz) as i64).wrapping_mul(4392871))
        .wrapping_add(cz.wrapping_mul(389711) as i64)
        ^ 987234911;
    JavaRandom::new(s).next_int_bound(10) == 0
}

const PI: f32 = std::f32::consts::PI;

/// (largura, altura, vida, velocidade `bw`: o impulso para frente de `ww`; o padrão do jogo é 0,7, o zumbi 0,5, a aranha 0,8, o lobo 1,1)
fn stats(kind: u8) -> (f32, f32, i32, f32) {
    match kind {
        PIG => (0.9, 0.9, 10, 0.7),
        COW => (0.9, 1.3, 10, 0.7),
        SHEEP => (0.9, 1.3, 8, 0.7),
        CHICKEN => (0.3, 0.4, 4, 0.7),
        ZOMBIE => (0.6, 1.8, 20, 0.5),
        SKELETON => (0.6, 1.8, 20, 0.7),
        CREEPER => (0.6, 1.8, 20, 0.7),
        TNT => (0.98, 0.98, 1, 0.0),
        ENDERMAN => (0.6, 2.9, 40, 0.3),
        SLIME1 => (0.6, 0.6, 1, 0.0),
        SLIME2 => (1.2, 1.2, 4, 0.0),
        SLIME4 => (2.4, 2.4, 16, 0.0),
        SQUID => (0.95, 0.95, 10, 0.0),
        WOLF => (0.8, 0.8, 8, 1.1),
        _ => (1.4, 0.9, 16, 0.8),
    }
}

fn is_hostile(kind: u8) -> bool {
    (ZOMBIE..=SPIDER).contains(&kind) || (ENDERMAN..=SLIME4).contains(&kind)
}

fn sounds(kind: u8) -> (&'static str, &'static str, &'static str) {
    match kind {
        PIG => ("mob.pig", "mob.pig", "mob.pigdeath"),
        COW => ("mob.cow", "mob.cowhurt", "mob.cowhurt"),
        SHEEP => ("mob.sheep", "mob.sheep", "mob.sheep"),
        CHICKEN => ("mob.chicken", "mob.chickenhurt", "mob.chickenhurt"),
        ZOMBIE => ("mob.zombie", "mob.zombiehurt", "mob.zombiedeath"),
        SKELETON => ("mob.skeleton", "mob.skeletonhurt", "mob.skeletonhurt"),
        CREEPER => ("mob.creeper", "mob.creeper", "mob.creeperdeath"),
        ENDERMAN => ("mob.endermen.idle", "mob.endermen.hit", "mob.endermen.death"),
        SLIME1 | SLIME2 | SLIME4 => ("mob.slime", "mob.slime", "mob.slime"),
        SQUID => ("mob.squid", "mob.squid", "mob.squid"),
        WOLF => ("mob.wolf.growl", "mob.wolf.hurt", "mob.wolf.death"),
        _ => ("mob.spider", "mob.spider", "mob.spiderdeath"),
    }
}

struct Mob {
    id: u32,
    kind: u8,
    body: Player,
    health: i32,
    prev: [f64; 3],
    /// `nq.at` / `nq.au`: giro do corpo.
    body_yaw: f32,
    prev_body_yaw: f32,
    /// para onde olha (relativo ao corpo) e a inclinação
    head_yaw: f32,
    head_pitch: f32,
    limb_swing: f32,
    limb_amount: f32,
    prev_limb_amount: f32,
    age: i32,
    hurt_time: i32,
    hurt_resistant: i32,
    last_damage: i32,
    death_time: i32,
    /// alvo de passeio e tempo de fuga (`ww.by`)
    walk_to: Option<[f64; 3]>,
    walk_ticks: i32,
    panic: i32,
    attack_cooldown: i32,
    fuse: i32,
    shoot_cooldown: i32,
    sun_burn: i32,
    /// cor da lã da ovelha
    color: u8,
    /// para a flecha: velocidade e dono
    arrow_vel: [f64; 3],
    sound_delay: i32,
    /// O caminho (A*) e o próximo ponto a seguir.
    path: Vec<[i32; 3]>,
    path_idx: usize,
    /// flecha do jogador (fere mobs, não o jogador)
    friendly: bool,
    /// `aik`: domado (bit 4), sentado (bit 1) e o mob que está atacando (`ww.h`).
    tamed: bool,
    sitting: bool,
    target: Option<u32>,
    /// `aii`: o bloco carregado (id, meta), os tiques encarado (`e`) e os tiques longe do alvo (`d`).
    carried: (u16, u8),
    stare: i32,
    far_ticks: i32,
}

fn floor(v: f64) -> i32 {
    v.floor() as i32
}

pub struct MobWorld {
    mobs: Vec<Mob>,
    events: Vec<MobEvent>,
    next_id: u32,
    seed: i64,
    spawn_clock: i32,
    /// Os olhos do jogador, a direção do olhar e se usa abóbora (para o enderman).
    view: Option<([f64; 3], [f64; 3], bool)>,
}

impl MobWorld {
    pub fn new(seed: i64) -> Self {
        Self { mobs: Vec::new(), events: Vec::new(), next_id: 1, seed, spawn_clock: 0, view: None }
    }

    fn spawn(&mut self, kind: u8, x: f64, y: f64, z: f64, rng: &mut JavaRandom) {
        let (w, h, health, _) = stats(kind);
        let mut body = Player::new(x, y, z);
        body.width = w;
        body.height = h;
        body.eye = 0.0;
        body.step_height = 0.0;
        body.yaw = rng.next_float() * 360.0;
        body.set_position(x, y, z);
        let color = if kind == SHEEP {
            // `ahe.a(Random)`: 5% preta, 5% cinza, 5% prata, 2% rosa, o resto branca
            let r = rng.next_int_bound(100);
            if r < 5 { 15 } else if r < 10 { 7 } else if r < 15 { 8 } else if r < 17 { 6 } else { 0 }
        } else {
            0
        };
        let id = self.next_id;
        self.next_id += 1;
        let fuse = if kind == TNT { 80 } else { 0 };
        let yaw = body.yaw;
        self.mobs.push(Mob {
            id,
            kind,
            body,
            health,
            prev: [x, y, z],
            body_yaw: yaw,
            prev_body_yaw: yaw,
            head_yaw: 0.0,
            head_pitch: 0.0,
            limb_swing: 0.0,
            limb_amount: 0.0,
            prev_limb_amount: 0.0,
            age: 0,
            hurt_time: 0,
            hurt_resistant: 0,
            last_damage: 0,
            death_time: 0,
            walk_to: None,
            walk_ticks: 0,
            panic: 0,
            attack_cooldown: 0,
            fuse,
            shoot_cooldown: 40 + rng.next_int_bound(40),
            sun_burn: 0,
            color,
            arrow_vel: [0.0; 3],
            sound_delay: rng.next_int_bound(80),
            path: Vec::new(),
            path_idx: 0,
            friendly: false,
            tamed: false,
            sitting: false,
            target: None,
            carried: (0, 0),
            stare: 0,
            far_ticks: 0,
        });
    }

    fn spawn_arrow(&mut self, from: [f64; 3], to: [f64; 3], rng: &mut JavaRandom) {
        // `ahq` (flecha): sai com velocidade 1,6 em direção ao alvo, com um pouco de erro
        let (dx, dy, dz) = (to[0] - from[0], to[1] - from[1], to[2] - from[2]);
        let flat = (dx * dx + dz * dz).sqrt();
        let len = (dx * dx + dy * dy + dz * dz).sqrt().max(0.01);
        let lift = flat * 0.2;
        let speed = 1.6;
        let vel = [dx / len * speed + (rng.next_gaussian() * 0.05), (dy + lift) / len * speed + (rng.next_gaussian() * 0.05), dz / len * speed + (rng.next_gaussian() * 0.05)];
        self.spawn(ARROW, from[0], from[1], from[2], rng);
        if let Some(a) = self.mobs.last_mut() {
            a.arrow_vel = vel;
            a.health = 1;
        }
    }

    fn sky_subtract(time: i64) -> i32 {
        crate::sky::state(time, 1.0, 0.8).sky_subtract
    }

    /// A claridade de uma célula (0 a 15): a maior entre a luz de bloco e a do céu menos o escurecimento da hora.
    fn brightness(world: &dyn BlockView, x: i32, y: i32, z: i32, subtract: i32) -> i32 {
        let (sky, block) = world.light(x, y, z);
        (block as i32).max(sky as i32 - subtract)
    }

    /// Procura o chão numa coluna a partir de `from_y` para baixo: o primeiro bloco sólido com dois blocos de ar em cima.
    fn floor_y(world: &dyn BlockView, x: i32, z: i32, from_y: i32) -> Option<i32> {
        let solid = |id: u16| id != 0 && !matches!(id, 8..=11 | 6 | 31 | 37 | 38 | 39 | 40 | 50 | 51 | 55 | 59 | 63 | 64 | 65 | 66 | 68 | 70 | 72 | 75 | 76 | 78 | 83 | 106);
        for y in (1..=from_y.min(126)).rev() {
            if solid(world.block_id(x, y, z)) && world.block_id(x, y + 1, z) == 0 && world.block_id(x, y + 2, z) == 0 {
                return Some(y);
            }
        }
        None
    }

    fn hurt_mob(&mut self, index: usize, damage: i32, from: [f64; 3], rng: &mut JavaRandom) -> bool {
        let m = &mut self.mobs[index];
        if m.death_time > 0 || m.health <= 0 || m.kind == ARROW {
            return false;
        }
        let mut hit = damage;
        if m.hurt_resistant > 10 {
            if damage <= m.last_damage {
                return false;
            }
            hit = damage - m.last_damage;
            m.last_damage = damage;
        } else {
            m.last_damage = damage;
            m.hurt_resistant = 20;
            m.hurt_time = 10;
        }
        m.health -= hit;
        if m.kind == ENDERMAN || (m.kind == WOLF && !m.tamed) {
            // provocado: passa a perseguir (o lobo domado não se zanga com ninguém)
            m.fuse = 1;
        }
        if m.kind == WOLF {
            // `aik.a(pm, int)`: apanhar faz o lobo levantar
            m.sitting = false;
        }
        // `nq.a(ia, int, double, double)`: o empurrão
        let (mut dx, mut dz) = (from[0] - m.body.x, from[2] - m.body.z);
        while dx * dx + dz * dz < 1.0e-4 {
            dx = (rng.next_double() - rng.next_double()) * 0.01;
            dz = (rng.next_double() - rng.next_double()) * 0.01;
        }
        let len = ((dx * dx + dz * dz) as f32).sqrt() as f64;
        m.body.vx = m.body.vx / 2.0 - dx / len * 0.4f32 as f64;
        m.body.vy = (m.body.vy / 2.0 + 0.4f32 as f64).min(0.4f32 as f64);
        m.body.vz = m.body.vz / 2.0 - dz / len * 0.4f32 as f64;
        let (kind, pos) = (m.kind, [m.body.x, m.body.y, m.body.z]);
        // os animais fogem de quem bateu
        if !is_hostile(kind) && kind != WOLF {
            m.panic = 60;
            m.walk_to = Some([m.body.x - dx / len * 8.0, m.body.y, m.body.z - dz / len * 8.0]);
            m.walk_ticks = 0;
        }
        let (_, hurt, death) = sounds(kind);
        let pitch = (rng.next_float() - rng.next_float()) * 0.2 + 1.0;
        if m.health <= 0 {
            self.events.push(MobEvent::Sound { name: death, pos, volume: 1.0, pitch });
            // `nq.k()`: animais dão 1 a 3, monstros 5
            let amount = if is_hostile(kind) { 5 } else { 1 + rng.next_int_bound(3) };
            self.events.push(MobEvent::Xp { amount, pos });
            self.drops(index, rng);
        } else {
            self.events.push(MobEvent::Sound { name: hurt, pos, volume: 1.0, pitch });
        }
        true
    }

    /// `nq.a(boolean, int)` + `dropFewItems`: o que cada mob solta ao morrer.
    fn drops(&mut self, index: usize, rng: &mut JavaRandom) {
        let m = &self.mobs[index];
        let pos = [m.body.x, m.body.y + 0.3, m.body.z];
        let mut put = |id: u16, n: i32, dmg: i32| {
            if n > 0 {
                self.events.push(MobEvent::Drop { pos, stack: ItemStack::new(id, n, dmg) });
            }
        };
        match m.kind {
            PIG => put(319, rng.next_int_bound(3), 0),
            COW => {
                put(334, rng.next_int_bound(3), 0);
                put(363, rng.next_int_bound(3), 0);
            }
            SHEEP if m.fuse == 0 => put(35, 1, m.color as i32),
            CHICKEN => {
                put(288, rng.next_int_bound(3), 0);
                put(365, 1, 0);
            }
            ZOMBIE => put(367, rng.next_int_bound(3), 0),
            SKELETON => {
                put(262, rng.next_int_bound(3), 0);
                put(352, rng.next_int_bound(3), 0);
            }
            CREEPER => put(289, rng.next_int_bound(3), 0),
            SPIDER => put(287, rng.next_int_bound(3), 0),
            ENDERMAN => put(368, rng.next_int_bound(2), 0),
            SQUID => put(351, 1 + rng.next_int_bound(3), 0),
            SLIME1 => put(341, rng.next_int_bound(3), 0),
            _ => {}
        }
        // `aar.v()`: o slime grande se divide em 2 a 4 menores
        let (kind, at) = (self.mobs[index].kind, [self.mobs[index].body.x, self.mobs[index].body.y, self.mobs[index].body.z]);
        if kind == SLIME2 || kind == SLIME4 {
            let count = 2 + rng.next_int_bound(3);
            for i in 0..count {
                let (ox, oz) = (((i % 2) as f64 - 0.5) * 0.5, ((i / 2) as f64 - 0.5) * 0.5);
                self.spawn(kind - 1, at[0] + ox, at[1] + 0.5, at[2] + oz, rng);
            }
        }
    }
}

impl MobWorld {
    /// O mob mais perto que o raio (`eye` + `look` × até `reach`) atinge: o índice e a distância.
    fn pick(&self, eye: [f64; 3], look: [f64; 3], reach: f64) -> Option<(usize, f64)> {
        let mut best: Option<(usize, f64)> = None;
        for (i, m) in self.mobs.iter().enumerate() {
            if m.kind == ARROW || m.health <= 0 {
                continue;
            }
            let b = m.body.bb;
            let (min, max) = ([b.min_x - 0.1, b.min_y - 0.1, b.min_z - 0.1], [b.max_x + 0.1, b.max_y + 0.1, b.max_z + 0.1]);
            // caixa × raio (planos)
            let (mut t0, mut t1) = (0.0f64, reach);
            let mut ok = true;
            for a in 0..3 {
                if look[a].abs() < 1.0e-9 {
                    if eye[a] < min[a] || eye[a] > max[a] {
                        ok = false;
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
            if ok && t0 <= t1 && best.is_none_or(|b| t0 < b.1) {
                best = Some((i, t0));
            }
        }
        best
    }

    /// `vi.a(nq, bool)`: o mob `target` (que o dono atacou, ou que atacou o dono quando `defending`) vira alvo dos lobos domados a até
    /// 16 blocos do dono que ainda não têm alvo (defendendo, só os de pé); o creeper e o próprio lobo domado não contam.
    fn rally_wolves(&mut self, target: u32, owner: [f64; 3], defending: bool) {
        let Some(t) = self.mobs.iter().find(|m| m.id == target) else { return };
        if t.kind == CREEPER || t.kind == ARROW || (t.kind == WOLF && t.tamed) {
            return;
        }
        for w in &mut self.mobs {
            if w.kind == WOLF && w.tamed && w.id != target && w.target.is_none() && !(defending && w.sitting) && (w.body.x - owner[0]).abs() <= 16.5 && (w.body.y - owner[1]).abs() <= 4.5 && (w.body.z - owner[2]).abs() <= 16.5 {
                w.sitting = false;
                w.target = Some(target);
            }
        }
    }

    /// `aik.b(boolean)`: sete corações (domou) ou sete fumaças (falhou) em volta do lobo.
    fn puffs(&mut self, index: usize, heart: bool, rng: &mut JavaRandom) {
        let m = &self.mobs[index];
        let (w, h) = (m.body.width, m.body.height);
        let (x, y, z) = (m.body.x, m.body.y, m.body.z);
        for _ in 0..7 {
            let vel = [rng.next_gaussian() * 0.02, rng.next_gaussian() * 0.02, rng.next_gaussian() * 0.02];
            let px = x + (rng.next_float() * w * 2.0 - w) as f64;
            let py = y + 0.5 + (rng.next_float() * h) as f64;
            let pz = z + (rng.next_float() * w * 2.0 - w) as f64;
            self.events.push(MobEvent::Puff { pos: [px, py, pz], vel, heart });
        }
    }
}

/// `agu.q()` + `agu.o()`: as carnes que o lobo domado come e quanto curam.
fn wolf_food(id: u16) -> Option<i32> {
    match id {
        319 => Some(3),
        320 => Some(8),
        363 => Some(3),
        364 => Some(8),
        365 => Some(2),
        366 => Some(6),
        367 => Some(4),
        _ => None,
    }
}

/// `ry.g(x, y, z)` resumido: um bloco que ocupa a célula inteira (não ar, líquido nem planta).
fn is_solid(id: u16) -> bool {
    id != 0 && !matches!(id, 8..=11 | 6 | 31 | 37 | 38 | 39 | 40 | 50 | 51 | 55 | 59 | 63 | 64 | 65 | 66 | 68 | 70 | 72 | 75 | 76 | 78 | 83 | 106)
}

struct View<'a>(&'a dyn BlockView);

impl BlockSource for View<'_> {
    fn block_at(&self, x: i32, y: i32, z: i32) -> u8 {
        self.0.block_id(x, y, z) as u8
    }
    fn meta_at(&self, x: i32, y: i32, z: i32) -> u8 {
        self.0.meta(x, y, z)
    }
    fn column_loaded(&self, x: i32, z: i32) -> bool {
        self.0.column_loaded(x, z)
    }
}

/// `rw.a(...)`: calcula o caminho até `target` (a criatura nunca sai de 16 blocos do destino).
fn plan(m: &mut Mob, view: &View, target: [f64; 3]) {
    let bb = m.body.bb;
    let from = [bb.min_x.floor() as i32, bb.min_y.floor() as i32, bb.min_z.floor() as i32];
    m.path = crate::pathfind::find(view, from, m.body.width, m.body.height, target, 16.0).unwrap_or_default();
    m.path_idx = 0;
}

/// `dw.a(ia)`: o próximo ponto do caminho (pula os que já estão a menos de 2 larguras) e se é preciso pular para chegar nele.
fn waypoint(m: &mut Mob) -> Option<([f64; 3], bool)> {
    loop {
        let node = *m.path.get(m.path_idx)?;
        let off = ((m.body.width + 1.0) as i32) as f64 * 0.5;
        let p = [node[0] as f64 + off, node[1] as f64, node[2] as f64 + off];
        let (dx, dz) = (p[0] - m.body.x, p[2] - m.body.z);
        let reach = (m.body.width * 2.0) as f64;
        if dx * dx + dz * dz < reach * reach {
            m.path_idx += 1;
            continue;
        }
        return Some((p, node[1] > (m.body.bb.min_y + 0.5).floor() as i32));
    }
}

fn turn_toward(current: f32, target: f32, max: f32) -> f32 {
    let mut d = target - current;
    while d < -180.0 {
        d += 360.0;
    }
    while d >= 180.0 {
        d -= 360.0;
    }
    current + d.clamp(-max, max)
}

impl Mobs for MobWorld {
    fn tick(&mut self, world: &dyn BlockView, player: Option<[f64; 3]>, difficulty: i32, time: i64, rng: &mut JavaRandom) {
        let subtract = Self::sky_subtract(time);
        let view = View(world);
        let mut explosions: Vec<usize> = Vec::new();
        let mut arrows: Vec<([f64; 3], [f64; 3])> = Vec::new();
        let mut player_hits: Vec<(i32, [f64; 3])> = Vec::new();
        let mut bursts: Vec<([f64; 3], f32)> = Vec::new();
        let boxes: Vec<(usize, crate::physics::Aabb)> = self.mobs.iter().enumerate().filter(|(_, m)| m.kind != ARROW && m.health > 0).map(|(i, m)| (i, m.body.bb)).collect();
        let mut arrow_hits: Vec<(usize, i32, [f64; 3])> = Vec::new();
        // o que os lobos precisam ver dos outros: `(id, tipo, pés, vivo)`
        let snapshot: Vec<(u32, u8, [f64; 3], bool)> = self.mobs.iter().map(|m| (m.id, m.kind, [m.body.x, m.body.y, m.body.z], m.health > 0 && m.death_time == 0 && m.kind != ARROW)).collect();
        let mut mob_hits: Vec<(usize, i32, [f64; 3])> = Vec::new();
        let mut defend: Vec<u32> = Vec::new();
        for i in 0..self.mobs.len() {
            let m = &mut self.mobs[i];
            if !world.column_loaded(floor(m.body.x), floor(m.body.z)) {
                continue;
            }
            m.age += 1;
            m.prev = [m.body.x, m.body.y, m.body.z];
            m.prev_body_yaw = m.body_yaw;
            m.prev_limb_amount = m.limb_amount;
            if m.kind == TNT {
                // `pq.a()`: gravidade e atrito, e o pavio; ao zerar explode com força 4
                m.body.forward = 0.0;
                m.body.vy -= 0.04;
                m.body.tick(&view);
                m.fuse -= 1;
                if m.fuse <= 0 {
                    bursts.push(([m.body.x, m.body.y + 0.5, m.body.z], 4.0));
                    m.health = 0;
                    m.death_time = 20;
                }
                continue;
            }
            if m.kind == ARROW {
                // a flecha voa com gravidade e some ao bater
                let v = m.arrow_vel;
                let next = [m.body.x + v[0], m.body.y + v[1], m.body.z + v[2]];
                let hit_block = world.block_id(floor(next[0]), floor(next[1]), floor(next[2])) != 0 && !matches!(world.block_id(floor(next[0]), floor(next[1]), floor(next[2])), 8..=11);
                let mut gone = hit_block || m.age > 400;
                if m.friendly {
                    let speed = (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt();
                    for (idx, bb) in &boxes {
                        let b = bb.grow(0.3, 0.3, 0.3);
                        if next[0] > b.min_x && next[0] < b.max_x && next[1] > b.min_y && next[1] < b.max_y && next[2] > b.min_z && next[2] < b.max_z {
                            // `ahq.a()`: dano = teto(velocidade × 2), e um acréscimo sorteado se a flecha vai rápida (crítica)
                            let mut dmg = (speed * 2.0).ceil() as i32;
                            if speed > 2.9 {
                                dmg += rng.next_int_bound(dmg / 2 + 2);
                            }
                            arrow_hits.push((*idx, dmg, [m.body.x - v[0], m.body.y, m.body.z - v[2]]));
                            gone = true;
                            break;
                        }
                    }
                }
                if let (Some(p), false) = (player, m.friendly) {
                    let (dx, dy, dz) = (next[0] - p[0], next[1] - (p[1] + 0.9), next[2] - p[2]);
                    if dx.abs() < 0.4 && dz.abs() < 0.4 && dy.abs() < 1.0 {
                        player_hits.push((3, [m.body.x - v[0], m.body.y, m.body.z - v[2]]));
                        gone = true;
                    }
                }
                m.body.x = next[0];
                m.body.y = next[1];
                m.body.z = next[2];
                m.arrow_vel = [v[0] * 0.99, v[1] * 0.99 - 0.05, v[2] * 0.99];
                if gone {
                    m.health = 0;
                    m.death_time = 20;
                }
                continue;
            }
            if m.hurt_time > 0 {
                m.hurt_time -= 1;
            }
            if m.hurt_resistant > 0 {
                m.hurt_resistant -= 1;
            }
            if m.attack_cooldown > 0 {
                m.attack_cooldown -= 1;
            }
            if m.health <= 0 {
                m.death_time += 1;
                m.body.forward = 0.0;
                m.body.strafe = 0.0;
                m.body.jumping = false;
                m.body.tick(&view);
                continue;
            }
            let (_, _, _, mut speed) = stats(m.kind);
            if m.kind == ENDERMAN && m.fuse > 0 {
                speed = 6.5; // `aii.bw`: 6,5 com alvo, 0,3 sem
            }
            let pos = [m.body.x, m.body.y, m.body.z];
            // --- alvo: monstros perseguem o jogador, animais passeiam ---
            if m.kind == ENDERMAN {
                enderman_tick(m, world, &view, self.view, player, subtract, rng, &mut self.events);
            }
            let pos = [m.body.x, m.body.y, m.body.z];
            let mut chase: Option<[f64; 3]> = None;
            // `aik.n()`: o lobo selvagem às vezes escolhe uma ovelha a até 16 blocos para caçar; o domado vai atrás de quem o dono
            // atacou ou de quem atacou o dono, e segue o dono quando está a mais de 5 blocos (a mais de 12 sem caminho, aparece perto dele)
            let mut hunting: Option<usize> = None;
            let mut following = false;
            if m.kind == WOLF {
                if !m.tamed && m.fuse == 0 && m.target.is_none() && rng.next_int_bound(100) == 0 {
                    let near: Vec<u32> = snapshot.iter().filter(|s| s.1 == SHEEP && s.3 && (s.2[0] - pos[0]).abs() <= 16.5 && (s.2[1] - pos[1]).abs() <= 4.5 && (s.2[2] - pos[2]).abs() <= 16.5).map(|s| s.0).collect();
                    if !near.is_empty() {
                        m.target = Some(near[rng.next_int_bound(near.len() as i32) as usize]);
                    }
                }
                if let Some(t) = m.target {
                    match snapshot.iter().position(|s| s.0 == t && s.3) {
                        Some(j) if (0..3).map(|k| (snapshot[j].2[k] - pos[k]).powi(2)).sum::<f64>() < 16.0 * 16.0 => hunting = Some(j),
                        _ => m.target = None,
                    }
                }
                if m.sitting {
                    hunting = None;
                }
                if let Some(j) = hunting {
                    chase = Some(snapshot[j].2);
                } else if m.tamed && !m.sitting {
                    if let Some(p) = player {
                        let d2 = (p[0] - pos[0]).powi(2) + (p[1] - pos[1]).powi(2) + (p[2] - pos[2]).powi(2);
                        if d2 > 5.0 * 5.0 {
                            chase = Some(p);
                            following = true;
                            if d2 > 12.0 * 12.0 && m.age % 20 == 0 {
                                plan(m, &view, p);
                                if m.path.is_empty() {
                                    // `aik.c(ia, float)`: a borda de um quadrado 5×5 em volta do dono, com chão e dois blocos livres
                                    let (bx, bz, by) = (floor(p[0]) - 2, floor(p[2]) - 2, floor(p[1]));
                                    let solid = |x: i32, y: i32, z: i32| is_solid(world.block_id(x, y, z));
                                    'ring: for a in 0..=4 {
                                        for b in 0..=4 {
                                            if (a < 1 || b < 1 || a > 3 || b > 3) && solid(bx + a, by - 1, bz + b) && !solid(bx + a, by, bz + b) && !solid(bx + a, by + 1, bz + b) {
                                                m.body.set_position((bx + a) as f64 + 0.5, by as f64, (bz + b) as f64 + 0.5);
                                                m.prev = [m.body.x, m.body.y, m.body.z];
                                                break 'ring;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if is_hostile(m.kind) || (m.kind == WOLF && m.fuse > 0 && !m.tamed && hunting.is_none()) {
                if let Some(p) = player {
                    let (dx, dz) = (p[0] - pos[0], p[2] - pos[2]);
                    let dist2 = dx * dx + dz * dz + (p[1] - pos[1]).powi(2);
                    // a aranha de dia só ataca quando provocada
                    let day = subtract < 4 && m.kind == SPIDER && m.hurt_time == 0;
                    let calm = m.kind == ENDERMAN && m.fuse == 0;
                    if dist2 < 16.0 * 16.0 && !day && !calm {
                        chase = Some(p);
                    }
                }
            }
            let mut forward = 0.0f32;
            let mut jump = false;
            let mut face: Option<f32> = None;
            if let Some(p) = chase {
                let (dx, dz) = (p[0] - pos[0], p[2] - pos[2]);
                let dist = (dx * dx + dz * dz).sqrt();
                let mut want = (dz.atan2(dx) as f32).to_degrees() - 90.0;
                if m.path.is_empty() || m.age % 20 == 0 {
                    plan(m, &view, p);
                }
                if let Some((wp, j)) = waypoint(m) {
                    want = ((wp[2] - pos[2]).atan2(wp[0] - pos[0]) as f32).to_degrees() - 90.0;
                    jump = jump || j;
                }
                face = Some(want);
                m.head_pitch = (-((p[1] + 1.0 - (pos[1] + 1.0)).atan2(dist)) as f32).to_degrees().clamp(-40.0, 40.0);
                match m.kind {
                    SKELETON => {
                        // fica a 8 blocos e atira
                        if dist > 10.0 {
                            forward = speed;
                        } else if dist < 5.0 {
                            forward = -speed * 0.6;
                        }
                        m.shoot_cooldown -= 1;
                        if m.shoot_cooldown <= 0 && dist < 14.0 {
                            m.shoot_cooldown = 60;
                            arrows.push(([pos[0], pos[1] + 1.4, pos[2]], [p[0], p[1] + 1.2, p[2]]));
                            self.events.push(MobEvent::Sound { name: "random.bow", pos, volume: 1.0, pitch: 1.0 / (rng.next_float() * 0.4 + 0.8) });
                        }
                    }
                    CREEPER => {
                        if dist < 3.0 {
                            m.fuse += 1;
                            if m.fuse == 1 {
                                self.events.push(MobEvent::Sound { name: "random.fuse", pos, volume: 1.0, pitch: 0.5 });
                            }
                            forward = 0.0;
                            if m.fuse >= 30 {
                                explosions.push(i);
                            }
                        } else {
                            if dist > 7.0 && m.fuse > 0 {
                                m.fuse -= 1;
                            }
                            forward = speed;
                        }
                    }
                    SPIDER => {
                        forward = speed;
                        // pula em cima do jogador a 2 a 6 blocos
                        if dist > 2.0 && dist < 6.0 && m.body.on_ground && rng.next_int_bound(10) == 0 {
                            m.body.vx = dx / dist * 0.4 + m.body.vx * 0.2;
                            m.body.vz = dz / dist * 0.4 + m.body.vz * 0.2;
                            m.body.vy = 0.4;
                        }
                    }
                    SLIME1 | SLIME2 | SLIME4 => {
                        // `aar.c_()`: pula na direção do jogador a cada 10 a 30 tiques (um terço disso perseguindo)
                        m.shoot_cooldown -= 1;
                        if m.body.on_ground && m.shoot_cooldown <= 0 {
                            m.shoot_cooldown = (10 + rng.next_int_bound(20)) / 3;
                            let d = dist.max(0.01);
                            m.body.vy = 0.42;
                            m.body.vx = dx / d * 0.3;
                            m.body.vz = dz / d * 0.3;
                            self.events.push(MobEvent::Sound { name: "mob.slime", pos, volume: 0.6, pitch: 1.0 });
                        }
                    }
                    _ => forward = speed,
                }
                // golpe corpo a corpo: zumbi 4, aranha 2 (`bs.a(ia, float)`)
                let melee = match m.kind {
                    ZOMBIE => 4,
                    SPIDER => 2,
                    ENDERMAN => 7,
                    SLIME2 => 2,
                    SLIME4 => 4,
                    _ => 0,
                };
                let reach = 1.6 + if m.kind == SLIME4 { 1.0 } else { 0.0 };
                if melee > 0 && dist < reach && (p[1] - pos[1]).abs() < reach + 1.0 && m.attack_cooldown <= 0 {
                    m.attack_cooldown = 20;
                    player_hits.push((melee, pos));
                    defend.push(m.id);
                }
                // `aik.a(ia, float)`: a 2 a 6 blocos, 1 em 10 dá o bote; a menos de 1,5 morde (2, ou 4 domado) a cada tique,
                // contido só pela invulnerabilidade de quem leva
                if m.kind == WOLF && !following {
                    if dist > 2.0 && dist < 6.0 && rng.next_int_bound(10) == 0 {
                        if m.body.on_ground {
                            let d = dist.max(1.0e-4);
                            m.body.vx = dx / d * 0.5 * 0.8f32 as f64 + m.body.vx * 0.2f32 as f64;
                            m.body.vz = dz / d * 0.5 * 0.8f32 as f64 + m.body.vz * 0.2f32 as f64;
                            m.body.vy = 0.4f32 as f64;
                        }
                    } else if dist < 1.5 && (p[1] - pos[1]).abs() < 1.8 {
                        let bite = if m.tamed { 4 } else { 2 };
                        match hunting {
                            Some(j) => mob_hits.push((j, bite, pos)),
                            None => player_hits.push((bite, pos)),
                        }
                    }
                }
                if following && dist < 2.0 {
                    forward = 0.0;
                }
                if m.kind == CREEPER && m.fuse > 0 && chase.is_none() {
                    m.fuse -= 1;
                }
            } else {
                if m.kind == CREEPER && m.fuse > 0 {
                    m.fuse -= 1;
                }
                // passeio: escolhe um ponto por perto de vez em quando (`ww.aA`)
                if m.kind == WOLF && m.sitting {
                    m.walk_to = None;
                }
                if m.walk_to.is_none() && !(m.kind == WOLF && m.sitting) && (rng.next_int_bound(120) == 0 || m.panic > 0 && m.walk_to.is_none()) && m.panic <= 0 {
                    let mut best: Option<([f64; 3], f32)> = None;
                    for _ in 0..10 {
                        let x = floor(pos[0]) + rng.next_int_bound(13) - 6;
                        let z = floor(pos[2]) + rng.next_int_bound(13) - 6;
                        let y = floor(pos[1]) + rng.next_int_bound(7) - 3;
                        // `fx.a(x, y, z)`: os animais preferem grama; os monstros, onde está escuro
                        let weight = if is_hostile(m.kind) {
                            0.5 - Self::brightness(world, x, y, z, subtract) as f32 / 15.0
                        } else if world.block_id(x, y - 1, z) == 2 {
                            10.0
                        } else {
                            Self::brightness(world, x, y, z, subtract) as f32 / 15.0 - 0.5
                        };
                        if best.is_none_or(|b| weight > b.1) {
                            best = Some(([x as f64 + 0.5, y as f64, z as f64 + 0.5], weight));
                        }
                    }
                    m.walk_to = best.map(|b| b.0);
                    m.walk_ticks = 0;
                    if let Some(t) = m.walk_to {
                        plan(m, &view, t);
                    }
                }
                if m.panic > 0 {
                    m.panic -= 1;
                }
                if let Some(t) = m.walk_to {
                    let (dx, dz) = (t[0] - pos[0], t[2] - pos[2]);
                    m.walk_ticks += 1;
                    if dx * dx + dz * dz < 1.2 * 1.2 || m.walk_ticks > 100 {
                        m.walk_to = None;
                    } else {
                        let mut want = (dz.atan2(dx) as f32).to_degrees() - 90.0;
                        if let Some((wp, j)) = waypoint(m) {
                            want = ((wp[2] - pos[2]).atan2(wp[0] - pos[0]) as f32).to_degrees() - 90.0;
                            jump = jump || j;
                        }
                        face = Some(want);
                        forward = speed * if m.panic > 0 { 1.6 } else { 1.0 };
                    }
                }
                // às vezes olha em volta
                if rng.next_int_bound(200) == 0 {
                    m.head_yaw = (rng.next_float() - 0.5) * 70.0;
                    m.head_pitch = (rng.next_float() - 0.5) * 30.0;
                }
            }
            if is_slime(m.kind) {
                // parado, o slime pula sem rumo
                if chase.is_none() {
                    m.shoot_cooldown -= 1;
                    if m.body.on_ground && m.shoot_cooldown <= 0 {
                        m.shoot_cooldown = 10 + rng.next_int_bound(20);
                        let a = rng.next_float() * 2.0 * PI;
                        m.body.yaw = a.to_degrees();
                        m.body.vy = 0.42;
                        m.body.vx = (a.cos() * 0.2) as f64;
                        m.body.vz = (a.sin() * 0.2) as f64;
                    }
                    face = None;
                }
                forward = 0.0;
                jump = false;
            }
            if m.kind == ENDERMAN && m.fuse > 0 && stared_at(m, world, self.view) {
                // `aii.c()`: encarado, fica parado
                forward = 0.0;
            }
            if let Some(f) = face {
                m.body.yaw = turn_toward(m.body.yaw, f, 30.0);
                m.head_yaw *= 0.9;
            }
            if forward != 0.0 && m.body.hit_wall && !(m.kind == SKELETON && forward < 0.0) {
                jump = true;
            }
            if m.body.in_water && rng.next_float() < 0.8 && m.kind != SQUID {
                jump = true;
            }
            // `op`: a lula nada sem rumo, sem afundar nem sair da água
            if m.kind == SQUID && m.body.in_water {
                m.walk_ticks -= 1;
                if m.walk_ticks <= 0 {
                    m.walk_ticks = 60 + rng.next_int_bound(100);
                    let a = rng.next_float() * 2.0 * PI;
                    let speed = 0.04 + rng.next_float() as f64 * 0.04;
                    m.arrow_vel = [a.cos() as f64 * speed, (rng.next_float() as f64 - 0.5) * 0.05, a.sin() as f64 * speed];
                }
                let above = world.block_id(floor(m.body.x), floor(m.body.y + 1.05), floor(m.body.z));
                if !matches!(above, 8 | 9) && m.arrow_vel[1] > 0.0 {
                    m.arrow_vel[1] = -0.02;
                }
                let t = m.arrow_vel;
                m.body.vx = t[0] * 1.25;
                m.body.vy = t[1] * 1.25;
                m.body.vz = t[2] * 1.25;
                m.body.yaw = (t[2].atan2(t[0]) as f32).to_degrees() - 90.0;
                m.limb_amount = 1.0;
                m.prev_limb_amount = 1.0;
            }
            // a aranha escala paredes
            if m.kind == SPIDER && m.body.hit_wall && forward != 0.0 {
                m.body.vy = 0.2;
            }
            m.body.forward = forward;
            m.body.strafe = 0.0;
            m.body.jumping = jump;
            m.body.tick(&view);
            // a galinha cai devagar
            if m.kind == CHICKEN && !m.body.on_ground && m.body.vy < 0.0 {
                m.body.vy *= 0.6;
            }
            // monstros que queimam ao sol
            if matches!(m.kind, ZOMBIE | SKELETON) && subtract < 4 {
                let (fx, fy, fz) = (floor(m.body.x), floor(m.body.y + 1.0), floor(m.body.z));
                if world.light(fx, fy, fz).0 >= 15 && !m.body.in_water {
                    m.sun_burn += 1;
                    if m.sun_burn >= 20 {
                        m.sun_burn = 0;
                        m.health -= 1;
                        m.hurt_time = 10;
                        if m.health <= 0 {
                            let _ = ();
                        }
                    }
                }
            }
            // giro do corpo e passos (`nq.a()`)
            let (dx, dz) = (m.body.x - m.prev[0], m.body.z - m.prev[2]);
            let moved = ((dx * dx + dz * dz) as f32).sqrt();
            // `nq.a(boolean)`: a amplitude vai para `4 × distância` (no máximo 1) a 0,4 por tique, e o passo soma a amplitude
            let target_amount = (moved * 4.0).min(1.0);
            m.limb_amount += (target_amount - m.limb_amount) * 0.4;
            m.limb_swing += m.limb_amount;
            if moved > 0.05 {
                let heading = (dz.atan2(dx) as f32).to_degrees() - 90.0;
                m.body_yaw = turn_toward(m.body_yaw, heading, 25.0);
            }
            m.body_yaw = turn_toward(m.body_yaw, m.body.yaw, 15.0);
            // sons ambientes (`nq.w`: 1 em 1000 por tique)
            m.sound_delay -= 1;
            if m.sound_delay <= 0 {
                m.sound_delay = 60 + rng.next_int_bound(300);
                let (mut say, _, _) = sounds(m.kind);
                if m.kind == WOLF {
                    // `aik.e()`: rosna zangado; senão 1 em 3 ofega (domado e com menos de 10 de vida, gane), e o resto late
                    say = if m.fuse > 0 && !m.tamed {
                        "mob.wolf.growl"
                    } else if rng.next_int_bound(3) == 0 {
                        if m.tamed && m.health < 10 { "mob.wolf.whine" } else { "mob.wolf.panting" }
                    } else {
                        "mob.wolf.bark"
                    };
                }
                self.events.push(MobEvent::Sound { name: say, pos, volume: 0.8, pitch: (rng.next_float() - rng.next_float()) * 0.2 + 1.0 });
            }
        }
        // sol: mata os monstros que acabaram de ficar sem vida
        for i in 0..self.mobs.len() {
            if self.mobs[i].health <= 0 && self.mobs[i].death_time == 0 && self.mobs[i].kind != ARROW {
                self.mobs[i].death_time = 1;
                self.drops(i, rng);
            }
        }
        for (idx, dmg, from) in arrow_hits {
            self.hurt_mob(idx, dmg, from, rng);
        }
        for (idx, dmg, from) in mob_hits {
            // morto por lobo não dá experiência (`nq.aH`: só quem o jogador feriu há pouco)
            let before = self.events.len();
            self.hurt_mob(idx, dmg, from, rng);
            let mut k = before;
            while k < self.events.len() {
                if matches!(self.events[k], MobEvent::Xp { .. }) {
                    self.events.remove(k);
                } else {
                    k += 1;
                }
            }
        }
        if let Some(p) = player {
            // `vi.a(nq, true)`: quem bate no dono vira alvo dos lobos domados de pé por perto
            for attacker in defend {
                self.rally_wolves(attacker, p, true);
            }
        }
        for (dmg, from) in player_hits {
            self.events.push(MobEvent::HurtPlayer { amount: dmg, from });
        }
        for (from, to) in arrows {
            self.spawn_arrow(from, to, rng);
        }
        for i in explosions {
            let m = &self.mobs[i];
            bursts.push(([m.body.x, m.body.y + 0.9, m.body.z], 3.0));
        }
        for (pos, power) in bursts {
            self.events.push(MobEvent::Explode { pos, power });
            // o creeper some na explosão
            for m in &mut self.mobs {
                if m.kind == CREEPER && (m.body.x - pos[0]).abs() < 0.1 && (m.body.z - pos[2]).abs() < 0.1 {
                    m.health = 0;
                    m.death_time = 20;
                }
            }
        }
        self.mobs.retain(|m| m.death_time < 20);
        // --- sumiço: monstros longe somem; em pacífico não há monstros ---
        if let Some(p) = player {
            self.mobs.retain(|m| {
                let d2 = (m.body.x - p[0]).powi(2) + (m.body.z - p[2]).powi(2);
                if difficulty == 0 && is_hostile(m.kind) {
                    return false;
                }
                !(is_hostile(m.kind) && d2 > 128.0 * 128.0)
            });
            // --- nascimento natural (`ry.a(...)` do original, resumido) ---
            self.spawn_clock += 1;
            if self.spawn_clock >= 40 {
                self.spawn_clock = 0;
                let hostile = self.mobs.iter().filter(|m| is_hostile(m.kind)).count();
                if difficulty > 0 && hostile < 70 {
                    for _ in 0..8 {
                        let x = floor(p[0]) + rng.next_int_bound(65) - 32;
                        let z = floor(p[2]) + rng.next_int_bound(65) - 32;
                        let dx = (x as f64 + 0.5 - p[0]).abs();
                        let dz = (z as f64 + 0.5 - p[2]).abs();
                        if dx < 20.0 && dz < 20.0 || !world.column_loaded(x, z) {
                            continue;
                        }
                        let start = floor(p[1]) + rng.next_int_bound(41) - 20;
                        let Some(y) = Self::floor_y(world, x, z, start.clamp(2, 120)) else { continue };
                        if Self::brightness(world, x, y + 1, z, subtract) > 7 || matches!(world.block_id(x, y + 1, z), 8..=11) {
                            continue;
                        }
                        // pesos do original: zumbi, esqueleto, creeper e aranha 10 cada; enderman 1; slime só fundo, em chunk de slime
                        let kind = if y < 40 && slime_chunk(self.seed, x >> 4, z >> 4) {
                            [SLIME1, SLIME2, SLIME4][rng.next_int_bound(3) as usize]
                        } else {
                            match rng.next_int_bound(41) {
                                0..=9 => ZOMBIE,
                                10..=19 => SKELETON,
                                20..=29 => CREEPER,
                                30..=39 => SPIDER,
                                _ => ENDERMAN,
                            }
                        };
                        self.spawn(kind, x as f64 + 0.5, y as f64 + 1.0, z as f64 + 0.5, rng);
                        break;
                    }
                }
            }
        }
    }

    fn set_player_view(&mut self, eye: [f64; 3], look: [f64; 3], pumpkin: bool) {
        self.view = Some((eye, look, pumpkin));
    }

    fn interact(&mut self, eye: [f64; 3], look: [f64; 3], reach: f64, held: Option<ItemStack>, rng: &mut JavaRandom) -> Option<mcr_core::version::MobUse> {
        let (i, _) = self.pick(eye, look, reach)?;
        // `aik.c(vi)`: osso no lobo selvagem (não zangado) doma com 1 chance em 3 (corações) ou falha (fumaça); no domado, carne cura
        // se faltar vida, e qualquer outra coisa o faz sentar ou levantar
        if self.mobs[i].kind == WOLF && self.mobs[i].health > 0 {
            let id = held.map(|h| h.id);
            let m = &mut self.mobs[i];
            if !m.tamed {
                if id == Some(352) && m.fuse == 0 {
                    let tamed = rng.next_int_bound(3) == 0;
                    if tamed {
                        m.tamed = true;
                        m.path.clear();
                        m.walk_to = None;
                        m.sitting = true;
                        m.health = 20;
                        m.target = None;
                    }
                    self.puffs(i, tamed, rng);
                    return Some(mcr_core::version::MobUse { consume: true, ..Default::default() });
                }
            } else {
                if let Some(heal) = id.and_then(wolf_food) {
                    if m.health < 20 {
                        m.health = (m.health + heal).min(20);
                        return Some(mcr_core::version::MobUse { consume: true, ..Default::default() });
                    }
                }
                m.sitting = !m.sitting;
                m.body.jumping = false;
                m.path.clear();
                m.walk_to = None;
                return Some(mcr_core::version::MobUse::default());
            }
        }
        let held = held?;
        let m = &mut self.mobs[i];
        match (m.kind, held.id) {
            // tesoura (`aen`): a ovelha dá 1 a 3 lãs e fica sem lã
            (SHEEP, 359) if m.fuse == 0 => {
                m.fuse = 1;
                let (pos, color) = ([m.body.x, m.body.y + 0.9, m.body.z], m.color as i32);
                let n = 1 + rng.next_int_bound(3);
                self.events.push(MobEvent::Drop { pos, stack: ItemStack::new(35, n, color) });
                self.events.push(MobEvent::Sound { name: "mob.sheep", pos, volume: 1.0, pitch: 1.0 });
                Some(mcr_core::version::MobUse { wear: true, ..Default::default() })
            }
            // balde vazio na vaca (`ail`): balde de leite
            (COW, 325) => {
                let pos = [m.body.x, m.body.y + 0.9, m.body.z];
                self.events.push(MobEvent::Sound { name: "mob.cow", pos, volume: 1.0, pitch: 1.0 });
                Some(mcr_core::version::MobUse { replace_held: Some(ItemStack::new(335, 1, 0)), ..Default::default() })
            }
            _ => None,
        }
    }

    fn attack(&mut self, eye: [f64; 3], look: [f64; 3], reach: f64, damage: i32, rng: &mut JavaRandom) -> Option<f64> {
        let (i, dist) = self.pick(eye, look, reach)?;
        let from = [eye[0], eye[1], eye[2]];
        let (kind, tamed, at) = (self.mobs[i].kind, self.mobs[i].tamed, [self.mobs[i].body.x, self.mobs[i].body.y, self.mobs[i].body.z]);
        if self.hurt_mob(i, damage, from, rng) && kind == WOLF && !tamed {
            // `aik.a(pm, int)`: o lobo selvagem ferido pelo jogador zanga o bando de selvagens a até 16 blocos
            for w in &mut self.mobs {
                if w.kind == WOLF && !w.tamed && w.target.is_none() && (w.body.x - at[0]).abs() <= 16.5 && (w.body.y - at[1]).abs() <= 4.5 && (w.body.z - at[2]).abs() <= 16.5 {
                    w.fuse = 1;
                }
            }
        }
        let id = self.mobs[i].id;
        self.rally_wolves(id, [eye[0], eye[1] - 1.62, eye[2]], false);
        Some(dist)
    }

    fn populate_chunk(&mut self, world: &dyn BlockView, cx: i32, cz: i32) {
        // lulas (`op`): 1 em 6 chunks com água funda ganha um grupo de quatro; lobos: 1 em 25 chunks de grama ganha um bando de quatro
        {
            let mut rng = JavaRandom::new(self.seed ^ (cx as i64).wrapping_mul(7919) ^ (cz as i64).wrapping_mul(104729) ^ 0x51D);
            if rng.next_int_bound(6) == 0 {
                let (x, z) = (cx * 16 + rng.next_int_bound(16), cz * 16 + rng.next_int_bound(16));
                if matches!(world.block_id(x, 62, z), 8 | 9) && matches!(world.block_id(x, 56, z), 8 | 9) {
                    for _ in 0..4 {
                        let y = 50 + rng.next_int_bound(11);
                        if matches!(world.block_id(x, y, z), 8 | 9) {
                            self.spawn(SQUID, x as f64 + 0.5, y as f64, z as f64 + 0.5, &mut rng);
                        }
                    }
                }
            }
            if rng.next_int_bound(25) == 0 {
                let (bx, bz) = (cx * 16 + 4 + rng.next_int_bound(8), cz * 16 + 4 + rng.next_int_bound(8));
                for _ in 0..4 {
                    let (x, z) = (bx + rng.next_int_bound(5) - 2, bz + rng.next_int_bound(5) - 2);
                    if let Some(y) = Self::floor_y(world, x, z, 120) {
                        if world.block_id(x, y, z) == 2 {
                            self.spawn(WOLF, x as f64 + 0.5, y as f64 + 1.0, z as f64 + 0.5, &mut rng);
                        }
                    }
                }
            }
        }
        // `bs.a(...)`: 10% dos chunks novos ganham um grupo de animais na grama
        let mut rng = JavaRandom::new(self.seed ^ (cx as i64).wrapping_mul(341873128712) ^ (cz as i64).wrapping_mul(132897987541) ^ 0x6D6F6273);
        if rng.next_float() >= 0.1 {
            return;
        }
        let pick = rng.next_int_bound(40);
        let kind = if pick < 12 { SHEEP } else if pick < 22 { PIG } else if pick < 32 { CHICKEN } else { COW };
        let (bx, bz) = (cx * 16 + rng.next_int_bound(16), cz * 16 + rng.next_int_bound(16));
        for _ in 0..4 {
            let x = bx + rng.next_int_bound(5) - 2;
            let z = bz + rng.next_int_bound(5) - 2;
            if floor(x as f64 / 16.0) != cx || floor(z as f64 / 16.0) != cz {
                continue;
            }
            if let Some(y) = Self::floor_y(world, x, z, 120) {
                if world.block_id(x, y, z) == 2 {
                    self.spawn(kind, x as f64 + 0.5, y as f64 + 1.0, z as f64 + 0.5, &mut rng);
                }
            }
        }
    }

    fn shoot(&mut self, from: [f64; 3], vel: [f64; 3], rng: &mut JavaRandom) {
        self.spawn(ARROW, from[0], from[1], from[2], rng);
        if let Some(a) = self.mobs.last_mut() {
            a.arrow_vel = vel;
            a.health = 1;
            a.friendly = true;
        }
    }

    fn spawn_kind(&mut self, kind: u8, pos: [f64; 3], rng: &mut JavaRandom) {
        self.spawn(kind, pos[0], pos[1], pos[2], rng);
    }

    fn views(&self, world: &dyn BlockView) -> Vec<MobView> {
        self.mobs
            .iter()
            .map(|m| {
                let (w, h, _, _) = stats(m.kind);
                let light = world.light(floor(m.body.x), floor(m.body.y + h as f64 / 2.0), floor(m.body.z));
                let extra = match m.kind {
                    SHEEP => m.color as f32 + if m.fuse > 0 { 16.0 } else { 0.0 },
                    TNT => m.fuse as f32,
                    CREEPER => m.fuse as f32 / 28.0,
                    // o bloco carregado (id × 16 + meta) e, com alvo, a boca aberta (+65536)
                    ENDERMAN => (m.carried.0 as i32 * 16 + m.carried.1 as i32 + if m.fuse > 0 { 65536 } else { 0 }) as f32,
                    // sentado 1, zangado 2, domado 4, mais a vida × 8 (o rabo do domado sobe com a vida)
                    WOLF => (m.sitting as i32 | ((m.fuse > 0 && !m.tamed) as i32) << 1 | (m.tamed as i32) << 2 | m.health.max(0) << 3) as f32,
                    _ => 0.0,
                };
                // a flecha guarda a direção do voo no giro e na inclinação
                let (yaw, pitch) = if m.kind == ARROW {
                    let v = m.arrow_vel;
                    (((v[0]).atan2(v[2]) as f32).to_degrees(), ((v[1]).atan2((v[0] * v[0] + v[2] * v[2]).sqrt()) as f32).to_degrees())
                } else {
                    (m.body_yaw, m.head_pitch)
                };
                MobView {
                    id: m.id,
                    kind: m.kind,
                    pos: [m.body.x, m.body.y, m.body.z],
                    prev: m.prev,
                    body_yaw: yaw,
                    prev_body_yaw: if m.kind == ARROW { yaw } else { m.prev_body_yaw },
                    head_yaw: m.head_yaw,
                    head_pitch: pitch,
                    limb_swing: m.limb_swing,
                    limb_amount: m.prev_limb_amount + (m.limb_amount - m.prev_limb_amount),
                    age: m.age as f32,
                    hurt: m.hurt_time,
                    death: m.death_time,
                    extra,
                    size: [w, h],
                    light: [light.0 as f32, light.1 as f32],
                }
            })
            .collect()
    }

    fn take_events(&mut self) -> Vec<MobEvent> {
        std::mem::take(&mut self.events)
    }

    fn len(&self) -> usize {
        self.mobs.len()
    }

    fn clear(&mut self) {
        self.mobs.clear();
        self.events.clear();
    }
}

// ------------------------------------------------------------------------------------------------------------------------------
// Modelos (`al`) e poses

fn part(pivot: [f32; 3], rot: [f32; 3], boxes: Vec<([f32; 6], [i32; 2], f32, bool)>) -> ModelPart {
    ModelPart { boxes, pivot, rot }
}

fn quadruped(leg: f32, head: ([f32; 6], [i32; 2]), body: ([f32; 6], [i32; 2]), extra_head: Vec<([f32; 6], [i32; 2])>, head_pivot: [f32; 3], body_pivot: [f32; 3], legs: [[f32; 3]; 4]) -> Vec<ModelPart> {
    let mut head_boxes = vec![(head.0, head.1, 0.0, false)];
    head_boxes.extend(extra_head.into_iter().map(|(b, t)| (b, t, 0.0, false)));
    let mut parts = vec![part(head_pivot, [0.0; 3], head_boxes), part(body_pivot, [PI / 2.0, 0.0, 0.0], vec![(body.0, body.1, 0.0, false)])];
    for p in legs {
        parts.push(part(p, [0.0; 3], vec![([-2.0, 0.0, -2.0, 4.0, leg, 4.0], [0, 16], 0.0, false)]));
    }
    parts
}

fn biped(thin: bool) -> Vec<ModelPart> {
    let (aw, ax_r, ax_l, lw, lx) = if thin { (2.0, -1.0, -1.0, 2.0, -1.0) } else { (4.0, -3.0, -1.0, 4.0, -2.0) };
    let leg_h = 12.0;
    vec![
        part([0.0, 0.0, 0.0], [0.0; 3], vec![([-4.0, -8.0, -4.0, 8.0, 8.0, 8.0], [0, 0], 0.0, false)]),
        part([0.0, 0.0, 0.0], [0.0; 3], vec![([-4.0, 0.0, -2.0, 8.0, 12.0, 4.0], [16, 16], 0.0, false)]),
        part([-5.0, 2.0, 0.0], [0.0; 3], vec![([ax_r, -2.0, -aw / 2.0 - if thin { 0.0 } else { 0.0 }, aw, 12.0, aw], [40, 16], 0.0, false)]),
        part([5.0, 2.0, 0.0], [0.0; 3], vec![([ax_l, -2.0, -aw / 2.0, aw, 12.0, aw], [40, 16], 0.0, true)]),
        part([-2.0, 12.0, 0.0], [0.0; 3], vec![([lx, 0.0, -lw / 2.0, lw, leg_h, lw], [0, 16], 0.0, false)]),
        part([2.0, 12.0, 0.0], [0.0; 3], vec![([lx, 0.0, -lw / 2.0, lw, leg_h, lw], [0, 16], 0.0, true)]),
    ]
}

pub fn models() -> &'static Vec<MobModel> {
    static MODELS: OnceLock<Vec<MobModel>> = OnceLock::new();
    MODELS.get_or_init(|| {
        let size = [64.0, 32.0];
        let pig = MobModel {
            texture: "mob/pig.png",
            tex_size: size,
            parts: quadruped(6.0, ([-4.0, -4.0, -8.0, 8.0, 8.0, 8.0], [0, 0]), ([-5.0, -10.0, -7.0, 10.0, 16.0, 8.0], [28, 8]), vec![([-2.0, 0.0, -9.0, 4.0, 3.0, 1.0], [16, 16])], [0.0, 12.0, -6.0], [0.0, 11.0, 2.0], [[-3.0, 18.0, 7.0], [3.0, 18.0, 7.0], [-3.0, 18.0, -5.0], [3.0, 18.0, -5.0]]),
            overlay: None,
        };
        let mut cow_parts = quadruped(12.0, ([-4.0, -4.0, -6.0, 8.0, 8.0, 6.0], [0, 0]), ([-6.0, -10.0, -7.0, 12.0, 18.0, 10.0], [18, 4]), vec![([-5.0, -5.0, -4.0, 1.0, 3.0, 1.0], [22, 0]), ([4.0, -5.0, -4.0, 1.0, 3.0, 1.0], [22, 0])], [0.0, 4.0, -8.0], [0.0, 5.0, 2.0], [[-4.0, 12.0, 7.0], [4.0, 12.0, 7.0], [-4.0, 12.0, -6.0], [4.0, 12.0, -6.0]]);
        // o úbere é a terceira parte
        cow_parts.insert(2, part([0.0, 5.0, 2.0], [PI / 2.0, 0.0, 0.0], vec![([-2.0, 2.0, -8.0, 4.0, 6.0, 1.0], [52, 0], 0.0, false)]));
        let cow = MobModel { texture: "mob/cow.png", tex_size: size, parts: cow_parts, overlay: None };
        let sheep_legs = [[-3.0, 12.0, 7.0], [3.0, 12.0, 7.0], [-3.0, 12.0, -5.0], [3.0, 12.0, -5.0]];
        let sheep = MobModel {
            texture: "mob/sheep.png",
            tex_size: size,
            parts: quadruped(12.0, ([-3.0, -4.0, -6.0, 6.0, 6.0, 8.0], [0, 0]), ([-4.0, -10.0, -7.0, 8.0, 16.0, 6.0], [28, 8]), vec![], [0.0, 6.0, -8.0], [0.0, 5.0, 2.0], sheep_legs),
            overlay: Some((
                "mob/sheep_fur.png",
                {
                    let mut p = quadruped(6.0, ([-3.0, -4.0, -4.0, 6.0, 6.0, 6.0], [0, 0]), ([-4.0, -10.0, -7.0, 8.0, 16.0, 6.0], [28, 8]), vec![], [0.0, 6.0, -8.0], [0.0, 5.0, 2.0], sheep_legs);
                    // a lã engorda cada caixa
                    let fat = [0.6, 1.75, 0.5, 0.5, 0.5, 0.5];
                    for (part, f) in p.iter_mut().zip(fat) {
                        for b in part.boxes.iter_mut() {
                            b.2 = f;
                        }
                    }
                    p
                },
            )),
        };
        let chicken = MobModel {
            texture: "mob/chicken.png",
            tex_size: size,
            parts: vec![
                part([0.0, 15.0, -4.0], [0.0; 3], vec![([-2.0, -6.0, -2.0, 4.0, 6.0, 3.0], [0, 0], 0.0, false), ([-2.0, -4.0, -4.0, 4.0, 2.0, 2.0], [14, 0], 0.0, false), ([-1.0, -2.0, -3.0, 2.0, 2.0, 2.0], [14, 4], 0.0, false)]),
                part([0.0, 16.0, 0.0], [PI / 2.0, 0.0, 0.0], vec![([-3.0, -4.0, -3.0, 6.0, 8.0, 6.0], [0, 9], 0.0, false)]),
                part([-2.0, 19.0, 1.0], [0.0; 3], vec![([-1.0, 0.0, -3.0, 3.0, 5.0, 3.0], [26, 0], 0.0, false)]),
                part([1.0, 19.0, 1.0], [0.0; 3], vec![([-1.0, 0.0, -3.0, 3.0, 5.0, 3.0], [26, 0], 0.0, false)]),
                part([-4.0, 13.0, 0.0], [0.0; 3], vec![([0.0, 0.0, -3.0, 1.0, 4.0, 6.0], [24, 13], 0.0, false)]),
                part([4.0, 13.0, 0.0], [0.0; 3], vec![([-1.0, 0.0, -3.0, 1.0, 4.0, 6.0], [24, 13], 0.0, false)]),
            ],
            overlay: None,
        };
        let zombie = MobModel { texture: "mob/zombie.png", tex_size: size, parts: biped(false), overlay: None };
        let skeleton = MobModel { texture: "mob/skeleton.png", tex_size: size, parts: biped(true), overlay: None };
        let creeper = MobModel {
            texture: "mob/creeper.png",
            tex_size: size,
            parts: vec![
                part([0.0, 4.0, 0.0], [0.0; 3], vec![([-4.0, -8.0, -4.0, 8.0, 8.0, 8.0], [0, 0], 0.0, false)]),
                part([0.0, 4.0, 0.0], [0.0; 3], vec![([-4.0, 0.0, -2.0, 8.0, 12.0, 4.0], [16, 16], 0.0, false)]),
                part([-2.0, 16.0, 4.0], [0.0; 3], vec![([-2.0, 0.0, -2.0, 4.0, 6.0, 4.0], [0, 16], 0.0, false)]),
                part([2.0, 16.0, 4.0], [0.0; 3], vec![([-2.0, 0.0, -2.0, 4.0, 6.0, 4.0], [0, 16], 0.0, false)]),
                part([-2.0, 16.0, -4.0], [0.0; 3], vec![([-2.0, 0.0, -2.0, 4.0, 6.0, 4.0], [0, 16], 0.0, false)]),
                part([2.0, 16.0, -4.0], [0.0; 3], vec![([-2.0, 0.0, -2.0, 4.0, 6.0, 4.0], [0, 16], 0.0, false)]),
            ],
            overlay: None,
        };
        let mut spider_parts = vec![
            part([0.0, 15.0, -3.0], [0.0; 3], vec![([-4.0, -4.0, -8.0, 8.0, 8.0, 8.0], [32, 4], 0.0, false)]),
            part([0.0, 15.0, 0.0], [0.0; 3], vec![([-3.0, -3.0, -3.0, 6.0, 6.0, 6.0], [0, 0], 0.0, false)]),
            part([0.0, 15.0, 9.0], [0.0; 3], vec![([-5.0, -4.0, -6.0, 10.0, 8.0, 12.0], [0, 12], 0.0, false)]),
        ];
        for i in 0..8 {
            let right = i % 2 == 0;
            let row = i / 2;
            let z = [2.0, 1.0, 0.0, -1.0][row];
            let b = if right { [-15.0, -1.0, -1.0, 16.0, 2.0, 2.0] } else { [-1.0, -1.0, -1.0, 16.0, 2.0, 2.0] };
            spider_parts.push(part([if right { -4.0 } else { 4.0 }, 15.0, z], [0.0; 3], vec![(b, [18, 0], 0.0, false)]));
        }
        let spider = MobModel { texture: "mob/spider.png", tex_size: size, parts: spider_parts, overlay: None };
        // a flecha: uma caixa fina com a textura da flecha
        let arrow = MobModel { texture: "item/arrows.png", tex_size: [32.0, 32.0], parts: vec![part([0.0, 0.0, 0.0], [0.0; 3], vec![([-8.0, -0.5, -0.5, 16.0, 1.0, 1.0], [0, 0], 0.0, false)])], overlay: None };
        // 9 é a dinamite acesa (desenhada à parte); o enderman é um bípede comprido, 14 px acima do normal
        let tnt = MobModel { texture: "item/arrows.png", tex_size: [32.0, 32.0], parts: Vec::new(), overlay: None };
        let enderman = MobModel {
            texture: "mob/enderman.png",
            tex_size: size,
            parts: vec![
                part([0.0, -13.0, 0.0], [0.0; 3], vec![([-4.0, -8.0, -4.0, 8.0, 8.0, 8.0], [0, 0], -0.5, false)]),
                part([0.0, -14.0, 0.0], [0.0; 3], vec![([-4.0, 0.0, -2.0, 8.0, 12.0, 4.0], [32, 16], 0.0, false)]),
                part([-5.0, -12.0, 0.0], [0.0; 3], vec![([-1.0, -2.0, -1.0, 2.0, 30.0, 2.0], [56, 0], 0.0, false)]),
                part([5.0, -12.0, 0.0], [0.0; 3], vec![([-1.0, -2.0, -1.0, 2.0, 30.0, 2.0], [56, 0], 0.0, true)]),
                part([-2.0, -2.0, 0.0], [0.0; 3], vec![([-1.0, 0.0, -1.0, 2.0, 30.0, 2.0], [56, 0], 0.0, false)]),
                part([2.0, -2.0, 0.0], [0.0; 3], vec![([-1.0, 0.0, -1.0, 2.0, 30.0, 2.0], [56, 0], 0.0, true)]),
                // `ta.h`: a parte de baixo da cabeça, que fica quando a de cima sobe (boca aberta)
                part([0.0, -13.0, 0.0], [0.0; 3], vec![([-4.0, -6.0, -4.0, 8.0, 8.0, 8.0], [0, 16], -0.5, false)]),
            ],
            overlay: None,
        };
        // o slime: o miolo e os olhos de `ModelSlime`, ampliados pelo tamanho (1, 2, 4)
        let slime = |s: f32| MobModel {
            texture: "mob/slime.png",
            tex_size: size,
            parts: vec![part(
                [0.0, 4.0 - 4.0 * s, 0.0],
                [0.0; 3],
                vec![
                    ([-3.0, 17.0, -3.0, 6.0, 6.0, 6.0], [0, 16], 3.0 * s - 3.0, false),
                    ([-2.25 * s - 1.0, 20.0 - s - 1.0, -2.5 * s - 1.0, 2.0, 2.0, 2.0], [32, 0], s - 1.0, false),
                    ([2.25 * s - 1.0, 20.0 - s - 1.0, -2.5 * s - 1.0, 2.0, 2.0, 2.0], [32, 4], s - 1.0, false),
                    ([0.5 * s - 0.5, 20.0 + 1.5 * s - 0.5, -3.0 * s - 0.5, 1.0, 1.0, 1.0], [32, 8], 0.5 * s - 0.5, false),
                ],
            )],
            overlay: None,
        };
        // a lula (`op`): corpo e oito tentáculos em volta; o conjunto desce 11,2 px (`RenderSquid` sobe 0,5 e desce 1,2)
        let mut squid_parts = vec![part([0.0, 19.2, 0.0], [0.0; 3], vec![([-6.0, -8.0, -6.0, 12.0, 16.0, 12.0], [0, 0], 0.0, false)])];
        for i in 0..8 {
            let a = i as f32 * PI * 2.0 / 8.0;
            squid_parts.push(part([a.cos() * 5.0, 26.2, a.sin() * 5.0], [0.0, -(i as f32) * PI * 2.0 / 8.0 + PI / 2.0, 0.0], vec![([-1.0, 0.0, -1.0, 2.0, 18.0, 2.0], [48, 0], 0.0, false)]));
        }
        let squid = MobModel { texture: "mob/squid.png", tex_size: size, parts: squid_parts, overlay: None };
        // o lobo (`ei`): cabeça com orelhas e focinho, corpo, crina, quatro patas e rabo
        let leg = |pivot: [f32; 3]| part(pivot, [0.0; 3], vec![([-1.0, 0.0, -1.0, 2.0, 8.0, 2.0], [0, 18], 0.0, false)]);
        let wolf = MobModel {
            texture: "mob/wolf.png",
            tex_size: size,
            parts: vec![
                part([-1.0, 13.5, -7.0], [0.0; 3], vec![([-3.0, -3.0, -2.0, 6.0, 6.0, 4.0], [0, 0], 0.0, false), ([-3.0, -5.0, 0.0, 2.0, 2.0, 1.0], [16, 14], 0.0, false), ([1.0, -5.0, 0.0, 2.0, 2.0, 1.0], [16, 14], 0.0, false), ([-1.5, 0.0, -5.0, 3.0, 3.0, 4.0], [0, 10], 0.0, false)]),
                part([0.0, 14.0, 2.0], [PI / 2.0, 0.0, 0.0], vec![([-4.0, -2.0, -3.0, 6.0, 9.0, 6.0], [18, 14], 0.0, false)]),
                leg([-2.5, 16.0, 7.0]),
                leg([0.5, 16.0, 7.0]),
                leg([-2.5, 16.0, -4.0]),
                leg([0.5, 16.0, -4.0]),
                part([-1.0, 12.0, 8.0], [PI / 5.0, 0.0, 0.0], vec![([-1.0, 0.0, -1.0, 2.0, 8.0, 2.0], [9, 18], 0.0, false)]),
                part([-1.0, 14.0, -3.0], [PI / 2.0, 0.0, 0.0], vec![([-4.0, -3.0, -3.0, 8.0, 6.0, 7.0], [21, 0], 0.0, false)]),
            ],
            overlay: None,
        };
        // o barco (`ua`): o fundo e quatro bordas, em `item/boat.png`
        let boat = MobModel {
            texture: "item/boat.png",
            tex_size: size,
            parts: vec![
                part([0.0, 4.0, 0.0], [PI / 2.0, 0.0, 0.0], vec![([-12.0, -8.0, -3.0, 24.0, 16.0, 4.0], [0, 8], 0.0, false)]),
                part([-11.0, 4.0, 0.0], [0.0, PI * 3.0 / 2.0, 0.0], vec![([-10.0, -7.0, -1.0, 20.0, 6.0, 2.0], [0, 0], 0.0, false)]),
                part([11.0, 4.0, 0.0], [0.0, PI / 2.0, 0.0], vec![([-10.0, -7.0, -1.0, 20.0, 6.0, 2.0], [0, 0], 0.0, false)]),
                part([0.0, 4.0, -9.0], [0.0, PI, 0.0], vec![([-10.0, -7.0, -1.0, 20.0, 6.0, 2.0], [0, 0], 0.0, false)]),
                part([0.0, 4.0, 9.0], [0.0; 3], vec![([-10.0, -7.0, -1.0, 20.0, 6.0, 2.0], [0, 0], 0.0, false)]),
            ],
            overlay: None,
        };
        // o carrinho (`iv`): fundo, chão interno e quatro bordas, em `item/cart.png`
        let cart = MobModel {
            texture: "item/cart.png",
            tex_size: size,
            parts: vec![
                part([0.0, 4.0, 0.0], [PI / 2.0, 0.0, 0.0], vec![([-10.0, -8.0, -1.0, 20.0, 16.0, 2.0], [0, 10], 0.0, false)]),
                part([-9.0, 4.0, 0.0], [0.0, PI * 3.0 / 2.0, 0.0], vec![([-8.0, -9.0, -1.0, 16.0, 8.0, 2.0], [0, 0], 0.0, false)]),
                part([9.0, 4.0, 0.0], [0.0, PI / 2.0, 0.0], vec![([-8.0, -9.0, -1.0, 16.0, 8.0, 2.0], [0, 0], 0.0, false)]),
                part([0.0, 4.0, -7.0], [0.0, PI, 0.0], vec![([-8.0, -9.0, -1.0, 16.0, 8.0, 2.0], [0, 0], 0.0, false)]),
                part([0.0, 4.0, 7.0], [0.0; 3], vec![([-8.0, -9.0, -1.0, 16.0, 8.0, 2.0], [0, 0], 0.0, false)]),
                part([0.0, 4.1, 0.0], [-PI / 2.0, 0.0, 0.0], vec![([-9.0, -7.0, -1.0, 18.0, 14.0, 1.0], [44, 10], 0.0, false)]),
            ],
            overlay: None,
        };
        vec![pig, cow, sheep, chicken, zombie, skeleton, creeper, spider, arrow, tnt, enderman, slime(1.0), slime(2.0), slime(4.0), squid, wolf, boat, cart]
    })
}

/// A pose (`al.a(float...)`) de cada parte, na ordem do modelo.
pub fn pose(view: &MobView, _partial: f32) -> Vec<PartPose> {
    let model = &models()[(view.kind as usize).min(models().len() - 1)];
    let mut out: Vec<PartPose> = model.parts.iter().map(|p| PartPose { rot: p.rot, offset: [0.0; 3], hidden: false }).collect();
    let (f, a) = (view.limb_swing, view.limb_amount);
    let head_y = view.head_yaw.to_radians();
    let head_x = view.head_pitch.to_radians();
    let leg = |phase: f32| (f * 0.6662 + phase).cos() * 1.4 * a;
    match view.kind {
        PIG | COW | SHEEP => {
            out[0].rot = [head_x, head_y, 0.0];
            let first = if view.kind == COW { 3 } else { 2 };
            out[first].rot[0] = leg(0.0);
            out[first + 1].rot[0] = leg(PI);
            out[first + 2].rot[0] = leg(PI);
            out[first + 3].rot[0] = leg(0.0);
        }
        CHICKEN => {
            out[0].rot = [head_x, head_y, 0.0];
            out[2].rot[0] = leg(0.0);
            out[3].rot[0] = leg(PI);
            // as asas batem no ar: `jb` do original = tempo de bater
            let flap = if view.limb_amount > 0.9 { (view.age * 0.9).sin().abs() * 0.8 } else { 0.0 };
            out[4].rot[2] = flap;
            out[5].rot[2] = -flap;
        }
        ENDERMAN => {
            // `ta.a(...)`: o andar do bípede pela metade e limitado a 0,4; carregando, os braços à frente; com alvo, a cabeça sobe 5
            let bits = view.extra as i32;
            let (carrying, scream) = (bits & 0xFFFF >= 16, bits >= 65536);
            out[0].rot = [head_x, head_y, 0.0];
            out[6].rot = [head_x, head_y, 0.0];
            let bob = (view.age * 0.09).cos() * 0.05 + 0.05;
            let sway = (view.age * 0.067).sin() * 0.05;
            let clamp = |v: f32| (v * 0.5).clamp(-0.4, 0.4);
            out[2].rot = [clamp((f * 0.6662 + PI).cos() * 2.0 * a * 0.5 + sway), 0.0, bob];
            out[3].rot = [clamp((f * 0.6662).cos() * 2.0 * a * 0.5 - sway), 0.0, -bob];
            if carrying {
                out[2].rot = [-0.5, 0.0, 0.05];
                out[3].rot = [-0.5, 0.0, -0.05];
            }
            out[4].rot[0] = clamp(leg(0.0));
            out[5].rot[0] = clamp(leg(PI));
            if scream {
                out[0].offset = [0.0, -5.0, 0.0];
            }
        }
        ZOMBIE | SKELETON => {
            out[0].rot = [head_x, head_y, 0.0];
            let bob = (view.age * 0.09).cos() * 0.05 + 0.05;
            let sway = (view.age * 0.067).sin() * 0.05;
            if view.kind == ZOMBIE {
                // os braços esticados para a frente (`ei`/`bh`)
                out[2].rot = [-PI / 2.0 + sway, 0.0, bob];
                out[3].rot = [-PI / 2.0 - sway, 0.0, -bob];
            } else {
                out[2].rot = [(f * 0.6662 + PI).cos() * a + sway - 0.4, 0.0, bob];
                out[3].rot = [(f * 0.6662).cos() * a - sway - 0.4, 0.0, -bob];
            }
            out[4].rot[0] = leg(0.0);
            out[5].rot[0] = leg(PI);
        }
        CREEPER => {
            out[0].rot = [head_x, head_y, 0.0];
            out[2].rot[0] = leg(0.0);
            out[3].rot[0] = leg(PI);
            out[4].rot[0] = leg(PI);
            out[5].rot[0] = leg(0.0);
        }
        SPIDER => {
            out[0].rot = [head_x, head_y, 0.0];
            let spread = [PI / 4.0, PI / 8.0, -PI / 8.0, -PI / 4.0];
            for i in 0..8 {
                let right = i % 2 == 0;
                let row = i / 2;
                let sign = if right { 1.0 } else { -1.0 };
                let swing = ((f * 0.6662 * 2.0 + [0.0, PI, PI / 2.0, 3.0 * PI / 2.0][row]).cos() * 0.4) * a;
                let lift = (((f * 0.6662 * 2.0 + [0.0, PI, PI / 2.0, 3.0 * PI / 2.0][row]).sin()).abs() * 0.4) * a;
                out[3 + i].rot = [0.0, sign * spread[row] + sign * swing * 0.0 + swing * sign, -sign * (PI / 4.0) + sign * lift];
            }
        }
        SQUID => {
            // os tentáculos se encolhem e esticam enquanto nada
            let angle = (view.age * 0.3).sin() * 0.35 + 0.35;
            for t in out.iter_mut().skip(1) {
                t.rot[0] = angle;
            }
        }
        WOLF => {
            // `ei.a(nq, ...)` e `ei.a(float, ...)`: sentado, corpo e crina inclinam e as patas dobram; zangado, o rabo para e fica em pé
            let bits = view.extra as i32;
            let (sitting, angry, tamed, health) = (bits & 1 != 0, bits & 2 != 0, bits & 4 != 0, bits >> 3);
            out[0].rot = [head_x, head_y, 0.0];
            out[6].rot[1] = if angry { 0.0 } else { (f * 0.6662).cos() * 1.4 * a };
            if sitting {
                out[7].offset = [0.0, 2.0, 0.0];
                out[7].rot = [PI * 2.0 / 5.0, 0.0, 0.0];
                out[1].offset = [0.0, 4.0, -2.0];
                out[1].rot = [PI / 4.0, 0.0, 0.0];
                out[6].offset = [0.0, 9.0, -2.0];
                out[2].offset = [0.0, 6.0, -5.0];
                out[2].rot[0] = PI * 3.0 / 2.0;
                out[3].offset = [0.0, 6.0, -5.0];
                out[3].rot[0] = PI * 3.0 / 2.0;
                out[4].offset = [0.01, 1.0, 0.0];
                out[4].rot[0] = 5.811947;
                out[5].offset = [0.01, 1.0, 0.0];
                out[5].rot[0] = 5.811947;
            } else {
                out[2].rot[0] = (f * 0.6662).cos() * 1.4 * a;
                out[3].rot[0] = (f * 0.6662 + PI).cos() * 1.4 * a;
                out[4].rot[0] = (f * 0.6662 + PI).cos() * 1.4 * a;
                out[5].rot[0] = (f * 0.6662).cos() * 1.4 * a;
            }
            // `aik.ay()`: o ângulo do rabo
            out[6].rot[0] = if angry { 1.5393804 } else if tamed { (0.55 - (20 - health) as f32 * 0.02) * PI } else { PI / 5.0 };
        }
        _ => {}
    }
    out
}

/// `aii.c`: os blocos que o enderman pega (grama, terra, areia, cascalho, flores, cogumelos, dinamite, cacto, argila, abóbora,
/// melancia, micélio).
fn ender_takes(id: u16) -> bool {
    matches!(id, 2 | 3 | 12 | 13 | 37 | 38 | 39 | 40 | 46 | 81 | 82 | 86 | 103 | 110)
}

/// `aii.d(vi)`: o jogador (sem abóbora na cabeça) olha direto para a cabeça do enderman e nada no caminho tapa a vista.
fn stared_at(m: &Mob, world: &dyn BlockView, view: Option<([f64; 3], [f64; 3], bool)>) -> bool {
    let Some((eye, look, pumpkin)) = view else { return false };
    if pumpkin {
        return false;
    }
    let to = [m.body.x - eye[0], m.body.y + m.body.height as f64 / 2.0 - (eye[1] + 0.12), m.body.z - eye[2]];
    let len = (to[0] * to[0] + to[1] * to[1] + to[2] * to[2]).sqrt();
    if len < 1.0e-6 || len > 64.0 {
        return false;
    }
    let ll = (look[0] * look[0] + look[1] * look[1] + look[2] * look[2]).sqrt().max(1.0e-9);
    let dot = (look[0] * to[0] + look[1] * to[1] + look[2] * to[2]) / (ll * len);
    if dot <= 1.0 - 0.025 / len {
        return false;
    }
    // `ia.i(ia)`: dos olhos do jogador aos do enderman (`N × 0,85`) sem bloco sólido no meio
    let target = [m.body.x, m.body.y + m.body.height as f64 * 0.85, m.body.z];
    let steps = (len * 8.0) as i32 + 1;
    for s in 1..steps {
        let t = s as f64 / steps as f64;
        let p = [eye[0] + (target[0] - eye[0]) * t, eye[1] + (target[1] - eye[1]) * t, eye[2] + (target[2] - eye[2]) * t];
        if is_solid(world.block_id(floor(p[0]), floor(p[1]), floor(p[2]))) {
            return false;
        }
    }
    true
}

/// `aii.j(double, double, double)`: tenta aparecer em `to`, descendo até achar chão sólido; precisa caber sem colidir nem estar em
/// líquido. Deixa 128 partículas de portal no caminho e o som `mob.endermen.portal` nas duas pontas.
fn ender_teleport(m: &mut Mob, world: &dyn BlockView, view: &View, to: [f64; 3], rng: &mut JavaRandom, events: &mut Vec<MobEvent>) -> bool {
    let from = [m.body.x, m.body.y, m.body.z];
    let (x, mut y, z) = (to[0], to[1], to[2]);
    let (bx, mut by, bz) = (floor(x), floor(y), floor(z));
    if !world.column_loaded(bx, bz) || !(0..128).contains(&by) {
        return false;
    }
    let mut ground = false;
    while !ground && by > 0 {
        if is_solid(world.block_id(bx, by - 1, bz)) {
            ground = true;
        } else {
            y -= 1.0;
            by -= 1;
        }
    }
    if !ground {
        return false;
    }
    m.body.set_position(x, y, z);
    let bb = m.body.bb;
    let wet = (floor(bb.min_x)..=floor(bb.max_x)).any(|cx| (floor(bb.min_y)..=floor(bb.max_y)).any(|cy| (floor(bb.min_z)..=floor(bb.max_z)).any(|cz| matches!(world.block_id(cx, cy, cz), 8..=11))));
    if !crate::physics::collisions(view, &bb).is_empty() || wet {
        m.body.set_position(from[0], from[1], from[2]);
        return false;
    }
    m.prev = [m.body.x, m.body.y, m.body.z];
    let (w, h) = (m.body.width as f64, m.body.height as f64);
    for i in 0..128 {
        let t = i as f64 / 127.0;
        let v = [(rng.next_float() - 0.5) as f64 * 0.2, (rng.next_float() - 0.5) as f64 * 0.2, (rng.next_float() - 0.5) as f64 * 0.2];
        let p = [
            from[0] + (m.body.x - from[0]) * t + (rng.next_double() - 0.5) * w * 2.0,
            from[1] + (m.body.y - from[1]) * t + rng.next_double() * h,
            from[2] + (m.body.z - from[2]) * t + (rng.next_double() - 0.5) * w * 2.0,
        ];
        events.push(MobEvent::Portal { pos: p, vel: v });
    }
    events.push(MobEvent::Sound { name: "mob.endermen.portal", pos: from, volume: 1.0, pitch: 1.0 });
    events.push(MobEvent::Sound { name: "mob.endermen.portal", pos: [m.body.x, m.body.y, m.body.z], volume: 1.0, pitch: 1.0 });
    true
}

/// `aii.ax()`: um ponto qualquer a até 32 blocos.
fn ender_random_teleport(m: &mut Mob, world: &dyn BlockView, view: &View, rng: &mut JavaRandom, events: &mut Vec<MobEvent>) -> bool {
    let x = m.body.x + (rng.next_double() - 0.5) * 64.0;
    let y = m.body.y + (rng.next_int_bound(64) - 32) as f64;
    let z = m.body.z + (rng.next_double() - 0.5) * 64.0;
    ender_teleport(m, world, view, [x, y, z], rng, events)
}

/// `aii.c()`: pega e larga blocos, solta partículas roxas, se zanga quando encarado 5 tiques seguidos, foge da água e do sol, e se
/// teletransporta: perto (< 4) e encarado, para longe; longe (> 16) por 30 tiques, para perto do alvo.
#[allow(clippy::too_many_arguments)]
fn enderman_tick(m: &mut Mob, world: &dyn BlockView, view: &View, look: Option<([f64; 3], [f64; 3], bool)>, player: Option<[f64; 3]>, subtract: i32, rng: &mut JavaRandom, events: &mut Vec<MobEvent>) {
    // `aii.o()`: encarado a até 64 blocos, ao quinto tique seguido o jogador vira alvo
    if m.fuse == 0 && player.is_some() {
        if stared_at(m, world, look) {
            m.stare += 1;
            if m.stare > 5 {
                m.stare = 0;
                m.fuse = 1;
            }
        } else {
            m.stare = 0;
        }
    }
    if m.carried.0 == 0 {
        if rng.next_int_bound(20) == 0 {
            let x = floor(m.body.x - 2.0 + rng.next_double() * 4.0);
            let y = floor(m.body.y + rng.next_double() * 3.0);
            let z = floor(m.body.z - 2.0 + rng.next_double() * 4.0);
            let id = world.block_id(x, y, z);
            if ender_takes(id) {
                m.carried = (id, world.meta(x, y, z));
                events.push(MobEvent::SetBlock { pos: [x, y, z], id: 0, meta: 0 });
            }
        }
    } else if rng.next_int_bound(2000) == 0 {
        let x = floor(m.body.x - 1.0 + rng.next_double() * 2.0);
        let y = floor(m.body.y + rng.next_double() * 2.0);
        let z = floor(m.body.z - 1.0 + rng.next_double() * 2.0);
        let below = world.block_id(x, y - 1, z);
        if world.block_id(x, y, z) == 0 && below > 0 && crate::block_data::OPAQUE_CUBE.get(below as usize).copied().unwrap_or(false) {
            events.push(MobEvent::SetBlock { pos: [x, y, z], id: m.carried.0, meta: m.carried.1 });
            m.carried = (0, 0);
        }
    }
    let (w, h) = (m.body.width as f64, m.body.height as f64);
    for _ in 0..2 {
        let p = [m.body.x + (rng.next_double() - 0.5) * w, m.body.y + rng.next_double() * h - 0.25, m.body.z + (rng.next_double() - 0.5) * w];
        let v = [(rng.next_double() - 0.5) * 2.0, -rng.next_double(), (rng.next_double() - 0.5) * 2.0];
        events.push(MobEvent::Portal { pos: p, vel: v });
    }
    // de dia, sob o céu e claro (brilho > 0,5), às vezes perde o alvo e some
    if subtract < 4 {
        let (sky, block) = world.light(floor(m.body.x), floor(m.body.y), floor(m.body.z));
        let l = (block as i32).max(sky as i32 - subtract).clamp(0, 15) as f32;
        let f = 1.0 - l / 15.0;
        let bright = (1.0 - f) / (f * 3.0 + 1.0);
        if bright > 0.5 && sky >= 15 && rng.next_float() * 30.0 < (bright - 0.4) * 2.0 {
            m.fuse = 0;
            ender_random_teleport(m, world, view, rng, events);
        }
    }
    // `aii.C()`: na água leva 1 de dano por vez e foge
    if m.body.in_water {
        if m.hurt_resistant <= 10 {
            m.health -= 1;
            m.hurt_time = 10;
            m.hurt_resistant = 20;
            events.push(MobEvent::Sound { name: "mob.endermen.hit", pos: [m.body.x, m.body.y, m.body.z], volume: 1.0, pitch: 1.0 });
        }
        m.fuse = 0;
        ender_random_teleport(m, world, view, rng, events);
    }
    if let (true, Some(p)) = (m.fuse > 0, player) {
        let d2 = (p[0] - m.body.x).powi(2) + (p[1] - m.body.y).powi(2) + (p[2] - m.body.z).powi(2);
        if stared_at(m, world, look) {
            if d2 < 16.0 {
                ender_random_teleport(m, world, view, rng, events);
            }
            m.far_ticks = 0;
        } else if d2 > 256.0 {
            m.far_ticks += 1;
            if m.far_ticks >= 30 {
                // `aii.j(ia)`: 16 blocos à frente do alvo, na direção de quem se teletransporta
                let d = [m.body.x - p[0], m.body.y + h / 2.0 - p[1], m.body.z - p[2]];
                let len = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt().max(1.0e-9);
                let to = [
                    m.body.x + (rng.next_double() - 0.5) * 8.0 - d[0] / len * 16.0,
                    m.body.y + (rng.next_int_bound(16) - 8) as f64 - d[1] / len * 16.0,
                    m.body.z + (rng.next_double() - 0.5) * 8.0 - d[2] / len * 16.0,
                ];
                if ender_teleport(m, world, view, to, rng, events) {
                    m.far_ticks = 0;
                }
            }
        }
    } else {
        m.far_ticks = 0;
    }
}
