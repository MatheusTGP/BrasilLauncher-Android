//! Base das estruturas do 1.0: porte fiel de `nl` (caixa), `nk` (StructureComponent: coordenadas orientadas, preencher, sortear,
//! baú), `oa` (StructureStart) e `hl` (MapGenStructure, que estende `bz`). Hoje só as minas (`kd`, em `mineshaft.rs`) usam.
//!
//! A ordem em que os inícios de estrutura são colocados na população é a ordem de iteração do `HashMap` (`hl.d`) do Java; como cada
//! um consome o `Random` da população, essa ordem muda o mundo. `JavaLongMap` reproduz a ordem do `HashMap` do Java 8+ (o JVM do
//! oráculo) com chaves `Long`.
use mcr_core::jrandom::JavaRandom;

use crate::{
    block_data::{MATERIAL_A_LIQUID, OPAQUE_CUBE},
    world::World,
};

/// `nl` (StructureBoundingBox): cantos inclusivos.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BBox {
    pub x0: i32,
    pub y0: i32,
    pub z0: i32,
    pub x1: i32,
    pub y1: i32,
    pub z1: i32,
}

impl BBox {
    pub const fn new(x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32) -> Self {
        Self { x0, y0, z0, x1, y1, z1 }
    }

    /// `nl.a()`: caixa vazia para ir somando.
    pub const fn empty() -> Self {
        Self::new(i32::MAX, i32::MAX, i32::MAX, i32::MIN, i32::MIN, i32::MIN)
    }

    /// `nl(x0, z0, x1, z1)`: coluna inteira (y de 0 a 65536).
    pub const fn columns(x0: i32, z0: i32, x1: i32, z1: i32) -> Self {
        Self::new(x0, 0, z0, x1, 65536, z1)
    }

    /// `nl.a(nl)`: as caixas se tocam.
    pub fn intersects(&self, o: &BBox) -> bool {
        self.x1 >= o.x0 && self.x0 <= o.x1 && self.z1 >= o.z0 && self.z0 <= o.z1 && self.y1 >= o.y0 && self.y0 <= o.y1
    }

    /// `nl.a(x0, z0, x1, z1)`: toca o retângulo no plano.
    pub fn intersects_xz(&self, x0: i32, z0: i32, x1: i32, z1: i32) -> bool {
        self.x1 >= x0 && self.x0 <= x1 && self.z1 >= z0 && self.z0 <= z1
    }

    /// `nl.b(nl)`: aumenta para conter `o`.
    pub fn expand(&mut self, o: &BBox) {
        self.x0 = self.x0.min(o.x0);
        self.y0 = self.y0.min(o.y0);
        self.z0 = self.z0.min(o.z0);
        self.x1 = self.x1.max(o.x1);
        self.y1 = self.y1.max(o.y1);
        self.z1 = self.z1.max(o.z1);
    }

    /// `nl.a(dx, dy, dz)`
    pub fn offset(&mut self, dx: i32, dy: i32, dz: i32) {
        self.x0 += dx;
        self.y0 += dy;
        self.z0 += dz;
        self.x1 += dx;
        self.y1 += dy;
        self.z1 += dz;
    }

    /// `nl.b(x, y, z)`: contém o ponto.
    pub fn contains(&self, x: i32, y: i32, z: i32) -> bool {
        x >= self.x0 && x <= self.x1 && z >= self.z0 && z <= self.z1 && y >= self.y0 && y <= self.y1
    }

    /// `nl.b()`
    pub fn size_x(&self) -> i32 {
        self.x1 - self.x0 + 1
    }

    /// `nl.c()`
    pub fn size_y(&self) -> i32 {
        self.y1 - self.y0 + 1
    }

    /// `nl.d()`
    pub fn size_z(&self) -> i32 {
        self.z1 - self.z0 + 1
    }
}

/// `acm.a(x, z)`: a chave `long` do chunk.
pub fn chunk_key(x: i32, z: i32) -> i64 {
    (x as i64 & 0xFFFF_FFFF) | ((z as i64 & 0xFFFF_FFFF) << 32)
}

/// `java.util.HashMap<Long, V>` do Java 8+: guarda a ordem de inserção e itera como o original (balde crescente, depois ordem de
/// chegada no balde). Sem remoções (`hl.d` nunca remove) e sem a árvore de balde (8 colisões no mesmo balde; não acontece aqui).
pub struct JavaLongMap<V> {
    entries: Vec<(i64, V)>,
    index: std::collections::HashMap<i64, usize>,
}

impl<V> Default for JavaLongMap<V> {
    fn default() -> Self {
        Self { entries: Vec::new(), index: Default::default() }
    }
}

impl<V> JavaLongMap<V> {
    pub fn contains_key(&self, key: i64) -> bool {
        self.index.contains_key(&key)
    }

    pub fn insert(&mut self, key: i64, value: V) {
        if let Some(&i) = self.index.get(&key) {
            self.entries[i].1 = value;
        } else {
            self.index.insert(key, self.entries.len());
            self.entries.push((key, value));
        }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    /// Tamanho da tabela: começa em 16 e dobra quando passa de 3/4.
    fn capacity(&self) -> usize {
        let mut cap = 16;
        while self.entries.len() > cap / 4 * 3 {
            cap *= 2;
        }
        cap
    }

    /// `HashMap.hash(Long)`: `h ^ (h >>> 16)` sobre `Long.hashCode`.
    fn bucket(key: i64, cap: usize) -> usize {
        let h = (key ^ ((key as u64) >> 32) as i64) as i32;
        let h = h ^ ((h as u32) >> 16) as i32;
        (h as u32 as usize) & (cap - 1)
    }

    /// Os índices das entradas na ordem de `values()`.
    pub fn order(&self) -> Vec<usize> {
        let cap = self.capacity();
        let mut ids: Vec<usize> = (0..self.entries.len()).collect();
        ids.sort_by_key(|&i| (Self::bucket(self.entries[i].0, cap), i));
        ids
    }

    pub fn key_at(&self, i: usize) -> i64 {
        self.entries[i].0
    }

    pub fn get_at(&self, i: usize) -> &V {
        &self.entries[i].1
    }

    pub fn get_at_mut(&mut self, i: usize) -> &mut V {
        &mut self.entries[i].1
    }
}

/// O que `nk.a(ry, nl, ...)` precisa saber da peça para converter coordenadas locais em coordenadas do mundo.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Frame {
    /// `nk.e`
    pub bb: BBox,
    /// `nk.f`: orientação (-1 = coordenadas do mundo).
    pub orient: i32,
}

impl Frame {
    /// `nk.a(x, z)`
    pub fn wx(&self, x: i32, z: i32) -> i32 {
        match self.orient {
            0 | 2 => self.bb.x0 + x,
            1 => self.bb.x1 - z,
            3 => self.bb.x0 + z,
            _ => x,
        }
    }

    /// `nk.b(y)`
    pub fn wy(&self, y: i32) -> i32 {
        if self.orient == -1 {
            y
        } else {
            y + self.bb.y0
        }
    }

    /// `nk.b(x, z)`
    pub fn wz(&self, x: i32, z: i32) -> i32 {
        match self.orient {
            0 => self.bb.z0 + z,
            1 | 3 => self.bb.z0 + x,
            2 => self.bb.z1 - z,
            _ => z,
        }
    }

    /// `nk.c(id, meta)`: gira o metadado de trilhos, portas, escadas de mão e degraus pela orientação.
    pub fn rot_meta(&self, id: u8, meta: u8) -> u8 {
        let f = self.orient;
        match id {
            66 => {
                if f == 1 || f == 3 {
                    return if meta == 1 { 0 } else { 1 };
                }
                meta
            }
            64 | 71 => match f {
                0 => match meta {
                    0 => 2,
                    2 => 0,
                    m => m,
                },
                1 => (meta + 1) & 3,
                3 => (meta + 3) & 3,
                _ => meta,
            },
            67 | 53 | 114 | 109 => match (f, meta) {
                (0, 2) => 3,
                (0, 3) => 2,
                (1, 0) => 2,
                (1, 1) => 3,
                (1, 2) => 0,
                (1, 3) => 1,
                (3, 0) => 2,
                (3, 1) => 3,
                (3, 2) => 1,
                (3, 3) => 0,
                _ => meta,
            },
            65 => match (f, meta) {
                (0, 2) => 3,
                (0, 3) => 2,
                (1, 2) => 4,
                (1, 3) => 5,
                (1, 4) => 2,
                (1, 5) => 3,
                (3, 2) => 5,
                (3, 3) => 4,
                (3, 4) => 2,
                (3, 5) => 3,
                _ => meta,
            },
            77 => match (f, meta) {
                (0, 3) => 4,
                (0, 4) => 3,
                (1, 3) => 1,
                (1, 4) => 2,
                (1, 2) => 3,
                (1, 1) => 4,
                (3, 3) => 2,
                (3, 4) => 1,
                (3, 2) => 3,
                (3, 1) => 4,
                _ => meta,
            },
            _ => meta,
        }
    }

    /// `nk.a(ry, id, meta, x, y, z, nl)`: põe um bloco (`ry.b`, com `onBlockAdded`, sem avisar vizinhos) se cair no recorte.
    pub fn place(&self, w: &mut World, id: u8, meta: u8, x: i32, y: i32, z: i32, clip: &BBox) {
        let (wx, wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if clip.contains(wx, wy, wz) {
            w.set_block_meta_hooked(wx, wy, wz, id, meta);
        }
    }

    /// `nk.a(ry, x, y, z, nl)`: o bloco (0 fora do recorte).
    pub fn get(&self, w: &mut World, x: i32, y: i32, z: i32, clip: &BBox) -> u8 {
        let (wx, wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if !clip.contains(wx, wy, wz) {
            0
        } else {
            w.block(wx, wy, wz)
        }
    }

    /// `nk.a(ry, nl, x0, y0, z0, x1, y1, z1, borda, miolo, só_onde_há_bloco)`
    #[allow(clippy::too_many_arguments)]
    pub fn fill(&self, w: &mut World, clip: &BBox, x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32, edge: u8, inner: u8, only_solid: bool) {
        for y in y0..=y1 {
            for x in x0..=x1 {
                for z in z0..=z1 {
                    if !only_solid || self.get(w, x, y, z, clip) != 0 {
                        let id = if y != y0 && y != y1 && x != x0 && x != x1 && z != z0 && z != z1 { inner } else { edge };
                        self.place(w, id, 0, x, y, z, clip);
                    }
                }
            }
        }
    }

    /// `nk.a(ry, nl, Random, chance, x0, y0, z0, x1, y1, z1, borda, miolo, só_onde_há_bloco)`: o sorteio vem antes do teste.
    #[allow(clippy::too_many_arguments)]
    pub fn random_fill(&self, w: &mut World, clip: &BBox, chance: f32, x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32, edge: u8, inner: u8, only_solid: bool) {
        for y in y0..=y1 {
            for x in x0..=x1 {
                for z in z0..=z1 {
                    if !(w.terrain.rng.next_float() > chance) && (!only_solid || self.get(w, x, y, z, clip) != 0) {
                        let id = if y != y0 && y != y1 && x != x0 && x != x1 && z != z0 && z != z1 { inner } else { edge };
                        self.place(w, id, 0, x, y, z, clip);
                    }
                }
            }
        }
    }

    /// `nk.a(ry, nl, Random, chance, x, y, z, id, meta)`
    #[allow(clippy::too_many_arguments)]
    pub fn random_place(&self, w: &mut World, clip: &BBox, chance: f32, x: i32, y: i32, z: i32, id: u8, meta: u8) {
        if w.terrain.rng.next_float() < chance {
            self.place(w, id, meta, x, y, z, clip);
        }
    }

    /// `nk.a(ry, nl, x0, y0, z0, x1, y1, z1, id, só_onde_há_bloco)`: elipsoide (contas em `float`, como o original).
    #[allow(clippy::too_many_arguments)]
    pub fn ellipsoid(&self, w: &mut World, clip: &BBox, x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32, id: u8, only_solid: bool) {
        let sx = (x1 - x0 + 1) as f32;
        let sy = (y1 - y0 + 1) as f32;
        let sz = (z1 - z0 + 1) as f32;
        let cx = x0 as f32 + sx / 2.0;
        let cz = z0 as f32 + sz / 2.0;
        for y in y0..=y1 {
            let fy = (y - y0) as f32 / sy;
            for x in x0..=x1 {
                let fx = (x as f32 - cx) / (sx * 0.5);
                for z in z0..=z1 {
                    let fz = (z as f32 - cz) / (sz * 0.5);
                    if !only_solid || self.get(w, x, y, z, clip) != 0 {
                        let d = fx * fx + fy * fy + fz * fz;
                        if d <= 1.05 {
                            self.place(w, id, 0, x, y, z, clip);
                        }
                    }
                }
            }
        }
    }

    /// `nk.a(ry, nl)`: há líquido nas faces da caixa (alargada em 1 e cortada pelo recorte)? A peça então não é construída.
    pub fn liquid_around(&self, w: &mut World, clip: &BBox) -> bool {
        let b = &self.bb;
        let x0 = (b.x0 - 1).max(clip.x0);
        let y0 = (b.y0 - 1).max(clip.y0);
        let z0 = (b.z0 - 1).max(clip.z0);
        let x1 = (b.x1 + 1).min(clip.x1);
        let y1 = (b.y1 + 1).min(clip.y1);
        let z1 = (b.z1 + 1).min(clip.z1);
        let liquid = |w: &mut World, x: i32, y: i32, z: i32| {
            let id = w.block(x, y, z);
            id > 0 && MATERIAL_A_LIQUID[id as usize]
        };
        for x in x0..=x1 {
            for z in z0..=z1 {
                if liquid(w, x, y0, z) || liquid(w, x, y1, z) {
                    return true;
                }
            }
        }
        for x in x0..=x1 {
            for y in y0..=y1 {
                if liquid(w, x, y, z0) || liquid(w, x, y, z1) {
                    return true;
                }
            }
        }
        for z in z0..=z1 {
            for y in y0..=y1 {
                if liquid(w, x0, y, z) || liquid(w, x1, y, z) {
                    return true;
                }
            }
        }
        false
    }

    /// `nk.a(ry, nl, Random, x, y, z, agq[], n)`: um baú (`ry.g`) com `n` sorteios de saque.
    #[allow(clippy::too_many_arguments)]
    pub fn chest(&self, w: &mut World, clip: &BBox, x: i32, y: i32, z: i32, loot: &[Loot], rolls: i32) {
        let (wx, wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if clip.contains(wx, wy, wz) && w.block(wx, wy, wz) != CHEST {
            w.set_block_notify(wx, wy, wz, CHEST);
            if let Some(tile) = w.tile(wx, wy, wz) {
                fill_chest(&mut w.terrain.rng, loot, &mut tile.lock().unwrap().items, rolls);
            }
        }
    }
}

const CHEST: u8 = 54;

/// `agq` (WeightedRandomChestContent): item, dano, mínimo, máximo e peso (`abt.d`).
#[derive(Clone, Copy, Debug)]
pub struct Loot {
    pub id: u16,
    pub damage: i32,
    pub min: i32,
    pub max: i32,
    pub weight: i32,
}

/// `nk.a(Random, agq[], tu, n)` + `nc.a(Random, abt[])`
pub fn fill_chest(rng: &mut JavaRandom, loot: &[Loot], items: &mut [Option<mcr_core::inventory::ItemStack>], rolls: i32) {
    use mcr_core::inventory::ItemStack;
    let total: i32 = loot.iter().map(|l| l.weight).sum();
    for _ in 0..rolls {
        let mut pick = rng.next_int_bound(total);
        let mut chosen = None;
        for l in loot {
            pick -= l.weight;
            if pick < 0 {
                chosen = Some(*l);
                break;
            }
        }
        let l = chosen.expect("peso total positivo");
        let count = l.min + rng.next_int_bound(l.max - l.min + 1);
        let size = items.len() as i32;
        if crate::item_data::ITEM_MAX_STACK[l.id as usize] as i32 >= count {
            let slot = rng.next_int_bound(size) as usize;
            items[slot] = Some(ItemStack::new(l.id, count, l.damage));
        } else {
            for _ in 0..count {
                let slot = rng.next_int_bound(size) as usize;
                items[slot] = Some(ItemStack::new(l.id, 1, l.damage));
            }
        }
    }
}

/// `yy.m[id]`: cubo opaco (para os trilhos da mina, que só vão sobre um).
pub fn opaque_cube(id: u8) -> bool {
    OPAQUE_CUBE[id as usize]
}

impl BBox {
    /// `nl.a(x, y, z, ox, oy, oz, largura, altura, fundo, direção)`: a caixa de uma peça nova que sai de `(x, y, z)` na direção.
    #[allow(clippy::too_many_arguments)]
    pub fn oriented(x: i32, y: i32, z: i32, ox: i32, oy: i32, oz: i32, w: i32, h: i32, d: i32, dir: i32) -> Self {
        match dir {
            1 => Self::new(x - d + 1 + oz, y + oy, z + ox, x + oz, y + h - 1 + oy, z + w - 1 + ox),
            2 => Self::new(x + ox, y + oy, z - d + 1 + oz, x + w - 1 + ox, y + h - 1 + oy, z + oz),
            3 => Self::new(x + oz, y + oy, z + ox, x + d - 1 + oz, y + h - 1 + oy, z + w - 1 + ox),
            _ => Self::new(x + ox, y + oy, z + oz, x + w - 1 + ox, y + h - 1 + oy, z + d - 1 + oz),
        }
    }
}

/// `nk.a(List, nl)`: o índice da primeira caixa da lista que toca `bb`.
pub fn first_intersecting<'a>(boxes: impl IntoIterator<Item = &'a BBox>, bb: &BBox) -> Option<usize> {
    boxes.into_iter().position(|b| b.intersects(bb))
}

/// `me.a(Random, min, max)`
pub fn int_in_range(rng: &mut JavaRandom, min: i32, max: i32) -> i32 {
    if min >= max {
        min
    } else {
        rng.next_int_bound(max - min + 1) + min
    }
}

/// `qa` (o seletor de pedra das fortalezas): borda = tijolo de pedra (rachado 20%, musgoso 30%, com traça 5%), miolo = ar.
pub fn stronghold_stone(rng: &mut JavaRandom, edge: bool) -> (u8, u8) {
    if !edge {
        return (0, 0);
    }
    let f = rng.next_float();
    if f < 0.2 {
        (98, 2)
    } else if f < 0.5 {
        (98, 1)
    } else if f < 0.55 {
        (97, 2)
    } else {
        (98, 0)
    }
}

impl Frame {
    /// `nk.a(ry, nl, x0, y0, z0, x1, y1, z1, só_onde_há_bloco, Random, ox)`: preenche sorteando bloco a bloco pelo seletor
    /// (o das fortalezas é o único no 1.0).
    #[allow(clippy::too_many_arguments)]
    pub fn fill_stone(&self, w: &mut World, clip: &BBox, x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32, only_solid: bool) {
        for y in y0..=y1 {
            for x in x0..=x1 {
                for z in z0..=z1 {
                    if !only_solid || self.get(w, x, y, z, clip) != 0 {
                        let edge = y == y0 || y == y1 || x == x0 || x == x1 || z == z0 || z == z1;
                        let (id, meta) = stronghold_stone(&mut w.terrain.rng, edge);
                        self.place(w, id, meta, x, y, z, clip);
                    }
                }
            }
        }
    }

    /// `nk.b(ry, x, y, z, nl)`: abre a coluna para cima até achar ar (até `ry.d`, 127).
    pub fn clear_up(&self, w: &mut World, x: i32, y: i32, z: i32, clip: &BBox) {
        let (wx, mut wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if clip.contains(wx, wy, wz) {
            while !w.is_air(wx, wy, wz) && wy < 127 {
                w.set_block_meta_hooked(wx, wy, wz, 0, 0);
                wy += 1;
            }
        }
    }

    /// `nk.b(ry, id, meta, x, y, z, nl)`: desce enchendo enquanto houver ar ou líquido (até y 2).
    #[allow(clippy::too_many_arguments)]
    pub fn fill_down(&self, w: &mut World, id: u8, meta: u8, x: i32, y: i32, z: i32, clip: &BBox) {
        let (wx, mut wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if clip.contains(wx, wy, wz) {
            loop {
                let here = w.block(wx, wy, wz);
                if !((here == 0 || MATERIAL_A_LIQUID[here as usize]) && wy > 1) {
                    break;
                }
                w.set_block_meta_hooked(wx, wy, wz, id, meta);
                wy -= 1;
            }
        }
    }

    /// `nk.a(ry, nl, Random, x, y, z, meta)` + `zg.a(ry, x, y, z, meta, porta)`: porta de madeira de duas metades.
    #[allow(clippy::too_many_arguments)]
    pub fn wood_door(&self, w: &mut World, clip: &BBox, x: i32, y: i32, z: i32, meta: u8) {
        let (wx, wy, wz) = (self.wx(x, z), self.wy(y), self.wz(x, z));
        if clip.contains(wx, wy, wz) {
            place_door(w, wx, wy, wz, meta as i32, 64);
        }
    }
}

/// `zg.a(ry, x, y, z, meta, bloco)`: a dobradiça vai para o lado com parede (ou para longe de outra porta); as duas metades com
/// `ry.d` e os vizinhos calados (`ry.t`), depois o aviso das duas.
pub fn place_door(w: &mut World, x: i32, y: i32, z: i32, mut meta: i32, id: u8) {
    let (dx, dz) = match meta {
        0 => (0, 1),
        1 => (-1, 0),
        2 => (0, -1),
        3 => (1, 0),
        _ => (0, 0),
    };
    let left = w.is_normal_cube(x - dx, y, z - dz) as i32 + w.is_normal_cube(x - dx, y + 1, z - dz) as i32;
    let right = w.is_normal_cube(x + dx, y, z + dz) as i32 + w.is_normal_cube(x + dx, y + 1, z + dz) as i32;
    let door_left = w.block(x - dx, y, z - dz) == id || w.block(x - dx, y + 1, z - dz) == id;
    let door_right = w.block(x + dx, y, z + dz) == id || w.block(x + dx, y + 1, z + dz) == id;
    let mirror = (door_left && !door_right) || right > left;
    if mirror {
        meta = ((meta - 1) & 3) + 4;
    }
    let prev = w.suppress_notify;
    w.suppress_notify = true;
    w.set_block_meta_notify(x, y, z, id, meta as u8);
    w.set_block_meta_notify(x, y + 1, z, id, (meta + 8) as u8);
    w.suppress_notify = prev;
    w.notify_neighbors(x, y, z, id);
    w.notify_neighbors(x, y + 1, z, id);
}

/// Um início de estrutura (`oa`): caixa, validade (`oa.d()`) e construção num recorte.
pub trait StructureStart {
    fn bb(&self) -> BBox;
    fn valid(&self) -> bool {
        true
    }
    fn place(&mut self, w: &mut World, clip: &BBox);
}

/// `hl` (MapGenStructure) genérico: o `Random` do gerador (`bz.b`) e os inícios (`hl.d`).
pub struct StructureMap<S> {
    pub rng: JavaRandom,
    pub starts: JavaLongMap<S>,
}

impl<S> Default for StructureMap<S> {
    fn default() -> Self {
        Self { rng: JavaRandom::new(0), starts: JavaLongMap::default() }
    }
}

impl<S: StructureStart> StructureMap<S> {
    /// `bz.a(ej, ry, cx, cz, byte[])` + `hl.a(ry, x, z, cx, cz, byte[])`: ao gerar o chunk, registra os inícios num raio de 8.
    /// `can` é `hl.a(x, z)` e `make` é `hl.b(x, z)`; os dois recebem o `Random` do gerador.
    pub fn register_with(&mut self, seed: i64, cx: i32, cz: i32, mut can: impl FnMut(&mut JavaRandom, i32, i32) -> bool, mut make: impl FnMut(&mut JavaRandom, i32, i32) -> S) {
        let r = 8;
        self.rng.set_seed(seed);
        let a = self.rng.next_long();
        let b = self.rng.next_long();
        for x in cx - r..=cx + r {
            for z in cz - r..=cz + r {
                self.rng.set_seed((x as i64).wrapping_mul(a) ^ (z as i64).wrapping_mul(b) ^ seed);
                let key = chunk_key(x, z);
                if !self.starts.contains_key(key) {
                    self.rng.next_int();
                    if can(&mut self.rng, x, z) {
                        let start = make(&mut self.rng, x, z);
                        self.starts.insert(key, start);
                    }
                }
            }
        }
    }

    /// `hl.a(ry, Random, cx, cz)`: os inícios válidos que tocam o quadrado de `(cx·16 + 8, cz·16 + 8)` são construídos nele.
    pub fn place(&mut self, w: &mut World, cx: i32, cz: i32) -> bool {
        let (x, z) = ((cx << 4) + 8, (cz << 4) + 8);
        let clip = BBox::columns(x, z, x + 15, z + 15);
        let mut any = false;
        for i in self.starts.order() {
            let start = self.starts.get_at_mut(i);
            if start.valid() && start.bb().intersects_xz(x, z, x + 15, z + 15) {
                start.place(w, &clip);
                any = true;
            }
        }
        any
    }
}

/// `oa.a(ry, Random, recuo)`: desce o conjunto para baixo de `ry.e − recuo` (o nível do mar é 63). Devolve o deslocamento.
pub fn sink(rng: &mut JavaRandom, bb: &mut BBox, margin: i32) -> i32 {
    let top = 63 - margin;
    let mut y = bb.size_y() + 1;
    if y < top {
        y += rng.next_int_bound(top - y);
    }
    let dy = y - bb.y1;
    bb.offset(0, dy, 0);
    dy
}
