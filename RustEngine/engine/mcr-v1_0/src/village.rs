//! Vilas do 1.0: porte fiel de `xn` (MapGenVillage: uma tentativa por região de 32×32 chunks, só em planície e deserto), `yo`
//! (início), `xy` (fábrica: pesos `aan` e limites sorteados), `xf` (base: saídas, altura pelo chão, aldeões), `yp`/`aia` (poço),
//! `ahz` (estrada de cascalho), `abj` (poste com lã e tochas) e das casas `uy`, `uz` (igreja), `gs` (biblioteca), `wi`, `acz`
//! (açougue), `ec`/`agr` (plantações), `ko` (ferreiro) e `tf`.
//!
//! As peças só descobrem a altura ao serem construídas: a média do chão (`ry.f`) das colunas da peça que caem no chunk que está
//! sendo populado (`xf.b(ry, nl)`), como no original. A vila só vale (`yo.d()`) com mais de 2 peças que não sejam estrada.
use mcr_core::jrandom::JavaRandom;

use crate::{
    structure::{first_intersecting, int_in_range, BBox, Frame, StructureMap, StructureStart},
    terrain::Terrain,
    world::World,
};

const COBBLE: u8 = 4;
const PLANKS: u8 = 5;
const DIRT: u8 = 3;
const WATER: u8 = 8;
const LAVA: u8 = 10;
const GRAVEL: u8 = 13;
const LOG: u8 = 17;
const WOOL: u8 = 35;
const DOUBLE_SLAB: u8 = 43;
const SLAB: u8 = 44;
const BOOKSHELF: u8 = 47;
const TORCH: u8 = 50;
const STAIRS_WOOD: u8 = 53;
const WORKBENCH: u8 = 58;
const WHEAT: u8 = 59;
const FARMLAND: u8 = 60;
const FURNACE: u8 = 61;
const LADDER: u8 = 65;
const STAIRS_COBBLE: u8 = 67;
const PLATE: u8 = 72;
const FENCE: u8 = 85;
const IRON_BARS: u8 = 101;
const GLASS_PANE: u8 = 102;

/// `xn.e`: planície e deserto.
const BIOMES: [i32; 2] = [1, 2];

#[derive(Clone, Debug, PartialEq)]
pub enum Kind {
    /// `yp`/`aia`
    Well { height: i32 },
    /// `ahz`
    Road { length: i32 },
    /// `uy`: `roof` = terraço com cerca e escada de mão.
    Hut { height: i32, roof: bool, villagers: i32 },
    /// `uz`
    Church { height: i32, villagers: i32 },
    /// `gs`
    Library { height: i32, villagers: i32 },
    /// `wi`: `tall` = telhado mais alto, `table` = posição da mesa (0 = sem).
    SmallHouse { height: i32, tall: bool, table: i32, villagers: i32 },
    /// `acz`
    Butcher { height: i32, villagers: i32 },
    /// `ec`
    BigField { height: i32 },
    /// `agr`
    Field { height: i32 },
    /// `ko`
    Smithy { height: i32, villagers: i32 },
    /// `tf`
    House { height: i32, villagers: i32 },
    /// `abj`
    Lamp { height: i32 },
}

#[derive(Clone, Debug, PartialEq)]
pub struct Piece {
    pub frame: Frame,
    pub depth: i32,
    pub kind: Kind,
}

impl Piece {
    /// O nome da classe original (para o teste de paridade do traçado).
    pub fn class_name(&self) -> &'static str {
        match self.kind {
            Kind::Well { .. } => "yp",
            Kind::Road { .. } => "ahz",
            Kind::Hut { .. } => "uy",
            Kind::Church { .. } => "uz",
            Kind::Library { .. } => "gs",
            Kind::SmallHouse { .. } => "wi",
            Kind::Butcher { .. } => "acz",
            Kind::BigField { .. } => "ec",
            Kind::Field { .. } => "agr",
            Kind::Smithy { .. } => "ko",
            Kind::House { .. } => "tf",
            Kind::Lamp { .. } => "abj",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Type {
    Hut,
    Church,
    Library,
    SmallHouse,
    Butcher,
    BigField,
    Field,
    Smithy,
    House,
}

/// `aan`: peso, quantas já saíram e o limite.
#[derive(Clone, Copy, Debug)]
struct Weight {
    ty: Type,
    weight: i32,
    count: i32,
    limit: i32,
}

impl Weight {
    fn can_more(&self) -> bool {
        self.limit == 0 || self.count < self.limit
    }
}

/// Os campos do início `yp`.
struct Gen<'a> {
    terrain: &'a Terrain,
    /// `yp.d`
    weights: Vec<Weight>,
    /// `yp.c`
    last: Option<Type>,
    /// `yp.h` (casas) e `yp.i` (estradas) que ainda vão montar as suas saídas.
    houses: Vec<usize>,
    roads: Vec<usize>,
}

/// `xy.a(Random, 0)`: os limites de cada casa são sorteados por vila.
fn weights(rng: &mut JavaRandom) -> Vec<Weight> {
    let mut w = |ty, weight, min, max| Weight { ty, weight, count: 0, limit: int_in_range(rng, min, max) };
    let list = vec![
        w(Type::Hut, 4, 2, 4),
        w(Type::Church, 20, 0, 1),
        w(Type::Library, 20, 0, 2),
        w(Type::SmallHouse, 3, 2, 5),
        w(Type::Butcher, 15, 0, 2),
        w(Type::BigField, 3, 1, 4),
        w(Type::Field, 3, 2, 4),
        w(Type::Smithy, 15, 0, 1),
        w(Type::House, 8, 0, 3),
    ];
    list.into_iter().filter(|w| w.limit != 0).collect()
}

fn boxes(pieces: &[Piece]) -> impl Iterator<Item = &BBox> {
    pieces.iter().map(|p| &p.frame.bb)
}

fn free(pieces: &[Piece], b: &BBox) -> bool {
    first_intersecting(boxes(pieces), b).is_none()
}

/// `xy.a(aan, List, Random, x, y, z, dir, profundidade)` → `X.a(...)` de cada casa.
#[allow(clippy::too_many_arguments)]
fn make(ty: Type, pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<Piece> {
    let (w, h, d, tall_check) = match ty {
        Type::Hut => (5, 6, 5, false),
        Type::Church => (5, 12, 9, true),
        Type::Library => (9, 9, 6, true),
        Type::SmallHouse => (4, 6, 5, true),
        Type::Butcher => (9, 7, 11, true),
        Type::BigField => (13, 4, 9, true),
        Type::Field => (7, 4, 9, true),
        Type::Smithy => (10, 6, 7, true),
        Type::House => (9, 7, 12, true),
    };
    let bb = BBox::oriented(x, y, z, 0, 0, 0, w, h, d, dir);
    if (tall_check && bb.y0 <= 10) || !free(pieces, &bb) {
        return None;
    }
    let kind = match ty {
        Type::Hut => Kind::Hut { height: -1, roof: rng.next_bool(), villagers: 0 },
        Type::Church => Kind::Church { height: -1, villagers: 0 },
        Type::Library => Kind::Library { height: -1, villagers: 0 },
        Type::SmallHouse => {
            let tall = rng.next_bool();
            let table = rng.next_int_bound(3);
            Kind::SmallHouse { height: -1, tall, table, villagers: 0 }
        }
        Type::Butcher => Kind::Butcher { height: -1, villagers: 0 },
        Type::BigField => Kind::BigField { height: -1 },
        Type::Field => Kind::Field { height: -1 },
        Type::Smithy => Kind::Smithy { height: -1, villagers: 0 },
        Type::House => Kind::House { height: -1, villagers: 0 },
    };
    Some(Piece { frame: Frame { bb, orient: dir }, depth, kind })
}

/// `xy.c(yp, List, Random, x, y, z, dir, profundidade)`
#[allow(clippy::too_many_arguments)]
fn pick(g: &mut Gen, pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<Piece> {
    // `xy.a(ArrayList)`
    let any = g.weights.iter().any(|w| w.limit > 0 && w.count < w.limit);
    let total: i32 = g.weights.iter().map(|w| w.weight).sum();
    if !any || total <= 0 {
        return None;
    }
    for _ in 0..5 {
        let mut r = rng.next_int_bound(total);
        let mut i = 0;
        while i < g.weights.len() {
            let w = g.weights[i];
            r -= w.weight;
            if r < 0 {
                if !w.can_more() || (Some(w.ty) == g.last && g.weights.len() > 1) {
                    break;
                }
                if let Some(p) = make(w.ty, pieces, rng, x, y, z, dir, depth) {
                    g.weights[i].count += 1;
                    g.last = Some(w.ty);
                    if !g.weights[i].can_more() {
                        g.weights.remove(i);
                    }
                    return Some(p);
                }
            }
            i += 1;
        }
    }
    // `abj.a(...)`: o poste
    let bb = BBox::oriented(x, y, z, 0, 0, 0, 3, 4, 2, dir);
    free(pieces, &bb).then_some(Piece { frame: Frame { bb, orient: dir }, depth, kind: Kind::Lamp { height: -1 } })
}

/// A peça cabe no bioma: `vh.a(centro, max(lado)/2 + 4, xn.e)`.
fn fits(g: &Gen, bb: &BBox) -> bool {
    let cx = (bb.x0 + bb.x1) / 2;
    let cz = (bb.z0 + bb.z1) / 2;
    let size = (bb.x1 - bb.x0).max(bb.z1 - bb.z0);
    g.terrain.biomes_viable(cx, cz, size / 2 + 4, &BIOMES)
}

/// `xy.d(...)` (chamado como `xy.a`): uma casa ao lado da estrada.
#[allow(clippy::too_many_arguments)]
fn house(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<usize> {
    if depth > 50 {
        return None;
    }
    let start = pieces[0].frame.bb;
    if (x - start.x0).abs() <= 112 && (z - start.z0).abs() <= 112 {
        let p = pick(g, pieces, rng, x, y, z, dir, depth + 1)?;
        if fits(g, &p.frame.bb) {
            pieces.push(p);
            g.houses.push(pieces.len() - 1);
            return Some(pieces.len() - 1);
        }
    }
    None
}

/// `xy.e(...)` (chamado como `xy.b`): uma estrada de 21 a 35 blocos (encolhe de 7 em 7 até caber).
#[allow(clippy::too_many_arguments)]
fn road(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) {
    if depth > 3 {
        return;
    }
    let start = pieces[0].frame.bb;
    if (x - start.x0).abs() <= 112 && (z - start.z0).abs() <= 112 {
        let mut found = None;
        let mut len = 7 * int_in_range(rng, 3, 5);
        while len >= 7 {
            let bb = BBox::oriented(x, y, z, 0, 0, 0, 3, 3, len, dir);
            if free(pieces, &bb) {
                found = Some(bb);
                break;
            }
            len -= 7;
        }
        if let Some(bb) = found {
            if bb.y0 > 10 {
                let p = Piece { frame: Frame { bb, orient: dir }, depth, kind: Kind::Road { length: bb.size_x().max(bb.size_z()) } };
                if fits(g, &bb) {
                    pieces.push(p);
                    g.roads.push(pieces.len() - 1);
                }
            }
        }
    }
}

/// `nk.a(nk, List, Random)` do poço e da estrada (as casas não têm saídas).
fn build(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize) {
    let (bb, f, depth) = (pieces[i].frame.bb, pieces[i].frame.orient, pieces[i].depth);
    match pieces[i].kind {
        Kind::Well { .. } => {
            road(g, pieces, rng, bb.x0 - 1, bb.y1 - 4, bb.z0 + 1, 1, depth);
            road(g, pieces, rng, bb.x1 + 1, bb.y1 - 4, bb.z0 + 1, 3, depth);
            road(g, pieces, rng, bb.x0 + 1, bb.y1 - 4, bb.z0 - 1, 2, depth);
            road(g, pieces, rng, bb.x0 + 1, bb.y1 - 4, bb.z1 + 1, 0, depth);
        }
        Kind::Road { length } => {
            let mut any = false;
            // `xf.a(yp, List, Random, 0, k)`: casas de um lado
            let mut k = rng.next_int_bound(5);
            while k < length - 8 {
                let c = match f {
                    0 | 2 => house(g, pieces, rng, bb.x0 - 1, bb.y0, bb.z0 + k, 1, depth),
                    _ => house(g, pieces, rng, bb.x0 + k, bb.y0, bb.z0 - 1, 2, depth),
                };
                if let Some(c) = c {
                    let cb = pieces[c].frame.bb;
                    k += cb.size_x().max(cb.size_z());
                    any = true;
                }
                k += 2 + rng.next_int_bound(5);
            }
            // `xf.b(...)`: do outro lado
            let mut k = rng.next_int_bound(5);
            while k < length - 8 {
                let c = match f {
                    0 | 2 => house(g, pieces, rng, bb.x1 + 1, bb.y0, bb.z0 + k, 3, depth),
                    _ => house(g, pieces, rng, bb.x0 + k, bb.y0, bb.z1 + 1, 0, depth),
                };
                if let Some(c) = c {
                    let cb = pieces[c].frame.bb;
                    k += cb.size_x().max(cb.size_z());
                    any = true;
                }
                k += 2 + rng.next_int_bound(5);
            }
            if any && rng.next_int_bound(3) > 0 {
                match f {
                    0 => road(g, pieces, rng, bb.x0 - 1, bb.y0, bb.z1 - 2, 1, depth),
                    1 => road(g, pieces, rng, bb.x0, bb.y0, bb.z0 - 1, 2, depth),
                    2 => road(g, pieces, rng, bb.x0 - 1, bb.y0, bb.z0, 1, depth),
                    3 => road(g, pieces, rng, bb.x1 - 2, bb.y0, bb.z0 - 1, 2, depth),
                    _ => {}
                }
            }
            if any && rng.next_int_bound(3) > 0 {
                match f {
                    0 => road(g, pieces, rng, bb.x1 + 1, bb.y0, bb.z1 - 2, 3, depth),
                    1 => road(g, pieces, rng, bb.x0, bb.y0, bb.z1 + 1, 0, depth),
                    2 => road(g, pieces, rng, bb.x1 + 1, bb.y0, bb.z0, 3, depth),
                    3 => road(g, pieces, rng, bb.x1 - 2, bb.y0, bb.z1 + 1, 0, depth),
                    _ => {}
                }
            }
        }
        _ => {}
    }
}

/// `yo`: uma vila inteira.
#[derive(Clone, Debug)]
pub struct Start {
    pub bb: BBox,
    pub pieces: Vec<Piece>,
    /// `yo.c`: mais de 2 peças que não são estrada.
    pub valid: bool,
}

impl Start {
    /// `yo(ry, Random, cx, cz)`
    pub fn new(rng: &mut JavaRandom, cx: i32, cz: i32, terrain: &Terrain) -> Self {
        let weights = weights(rng);
        let (x, z) = ((cx << 4) + 2, (cz << 4) + 2);
        // `aia(int, Random, x, z)`
        let orient = rng.next_int_bound(4);
        let bb = BBox::new(x, 64, z, x + 6 - 1, 78, z + 6 - 1);
        let mut pieces = vec![Piece { frame: Frame { bb, orient }, depth: 0, kind: Kind::Well { height: -1 } }];
        let mut g = Gen { terrain, weights, last: None, houses: Vec::new(), roads: Vec::new() };
        build(&mut g, &mut pieces, rng, 0);
        while !g.roads.is_empty() || !g.houses.is_empty() {
            if !g.roads.is_empty() {
                let k = rng.next_int_bound(g.roads.len() as i32) as usize;
                let i = g.roads.remove(k);
                build(&mut g, &mut pieces, rng, i);
            } else {
                let k = rng.next_int_bound(g.houses.len() as i32) as usize;
                let i = g.houses.remove(k);
                build(&mut g, &mut pieces, rng, i);
            }
        }
        let mut bb = BBox::empty();
        for p in &pieces {
            bb.expand(&p.frame.bb);
        }
        let not_roads = pieces.iter().filter(|p| !matches!(p.kind, Kind::Road { .. })).count();
        Self { bb, pieces, valid: not_roads > 2 }
    }
}

impl StructureStart for Start {
    fn bb(&self) -> BBox {
        self.bb
    }

    fn valid(&self) -> bool {
        self.valid
    }

    fn place(&mut self, w: &mut World, clip: &BBox) {
        for p in self.pieces.iter_mut() {
            if p.frame.bb.intersects(clip) {
                place_piece(w, p, clip);
            }
        }
    }
}

/// `xf.b(ry, nl)`: a média do chão (`max(ry.f(x, z), 63)`) das colunas da peça dentro do recorte; -1 se nenhuma.
fn ground(w: &mut World, bb: &BBox, clip: &BBox) -> i32 {
    let (mut sum, mut n) = (0, 0);
    for z in bb.z0..=bb.z1 {
        for x in bb.x0..=bb.x1 {
            if clip.contains(x, 64, z) {
                sum += w.top_solid(x, z).max(63);
                n += 1;
            }
        }
    }
    if n == 0 {
        -1
    } else {
        sum / n
    }
}

/// A primeira construção da peça fixa a altura dela pelo chão: `e.a(0, altura − e.e + topo − 1, 0)`. Devolve se dá para seguir.
fn settle(w: &mut World, p: &mut Piece, clip: &BBox, top: i32) -> bool {
    let h = match &mut p.kind {
        Kind::Well { height }
        | Kind::Hut { height, .. }
        | Kind::Church { height, .. }
        | Kind::Library { height, .. }
        | Kind::SmallHouse { height, .. }
        | Kind::Butcher { height, .. }
        | Kind::BigField { height }
        | Kind::Field { height }
        | Kind::Smithy { height, .. }
        | Kind::House { height, .. }
        | Kind::Lamp { height } => height,
        Kind::Road { .. } => return true,
    };
    if *h < 0 {
        let g = ground(w, &p.frame.bb, clip);
        *h = g;
        if g < 0 {
            return false;
        }
        let dy = g - p.frame.bb.y1 + top - 1;
        p.frame.bb.offset(0, dy, 0);
    }
    true
}

/// `xf.a(ry, nl, x, y, z, n)`: até `n` aldeões, um por bloco ao longo de x; o app os faz nascer (`World::villagers`).
#[allow(clippy::too_many_arguments)]
fn villagers(w: &mut World, f: &Frame, clip: &BBox, spawned: &mut i32, x: i32, y: i32, z: i32, n: i32, profession: impl Fn(i32) -> i32) {
    while *spawned < n {
        let i = *spawned;
        let (wx, wy, wz) = (f.wx(x + i, z), f.wy(y), f.wz(x + i, z));
        if !clip.contains(wx, wy, wz) {
            break;
        }
        *spawned += 1;
        w.villagers.push(([wx as f64 + 0.5, wy as f64, wz as f64 + 0.5], profession(i)));
    }
}

/// `nk.a(ry, Random, nl)` de cada peça (as da vila sempre dão certo).
fn place_piece(w: &mut World, piece: &mut Piece, clip: &BBox) {
    let top = match piece.kind {
        Kind::Well { .. } => 4,
        Kind::Hut { .. } | Kind::SmallHouse { .. } | Kind::Smithy { .. } => 6,
        Kind::Church { .. } => 12,
        Kind::Library { .. } => 9,
        Kind::Butcher { .. } | Kind::House { .. } => 7,
        Kind::BigField { .. } | Kind::Field { .. } | Kind::Lamp { .. } => 4,
        Kind::Road { .. } => 0,
    };
    if !settle(w, piece, clip, top) {
        return;
    }
    let f = piece.frame;
    let p = |w: &mut World, id: u8, meta: u8, x: i32, y: i32, z: i32| f.place(w, id, meta, x, y, z, clip);
    let fl = |w: &mut World, x0: i32, y0: i32, z0: i32, x1: i32, y1: i32, z1: i32, id: u8| f.fill(w, clip, x0, y0, z0, x1, y1, z1, id, id, false);
    // a escada de pedra na frente da porta, se ali for ar sobre chão
    let step = |w: &mut World, x: i32| {
        if f.get(w, x, 0, -1, clip) == 0 && f.get(w, x, -1, -1, clip) != 0 {
            let m = f.rot_meta(STAIRS_COBBLE, 3);
            p(w, STAIRS_COBBLE, m, x, 0, -1);
        }
    };
    // `nk.b(...)` nas colunas: abre o ar em cima e enche o chão embaixo
    let base = |w: &mut World, x0: i32, x1: i32, z0: i32, z1: i32, up: i32, fill: u8| {
        for z in z0..z1 {
            for x in x0..x1 {
                f.clear_up(w, x, up, z, clip);
                f.fill_down(w, fill, 0, x, -1, z, clip);
            }
        }
    };
    match &mut piece.kind {
        Kind::Well { .. } => {
            f.fill(w, clip, 1, 0, 1, 4, 12, 4, COBBLE, WATER, false);
            p(w, 0, 0, 2, 12, 2);
            p(w, 0, 0, 3, 12, 2);
            p(w, 0, 0, 2, 12, 3);
            p(w, 0, 0, 3, 12, 3);
            for &(x, y, z) in &[(1, 13, 1), (1, 14, 1), (4, 13, 1), (4, 14, 1), (1, 13, 4), (1, 14, 4), (4, 13, 4), (4, 14, 4)] {
                p(w, FENCE, 0, x, y, z);
            }
            fl(w, 1, 15, 1, 4, 15, 4, COBBLE);
            for z in 0..=5 {
                for x in 0..=5 {
                    if x == 0 || x == 5 || z == 0 || z == 5 {
                        p(w, GRAVEL, 0, x, 11, z);
                        f.clear_up(w, x, 12, z, clip);
                    }
                }
            }
        }
        Kind::Road { .. } => {
            let b = f.bb;
            for x in b.x0..=b.x1 {
                for z in b.z0..=b.z1 {
                    if clip.contains(x, 64, z) {
                        let y = w.top_solid(x, z) - 1;
                        w.set_block(x, y, z, GRAVEL);
                    }
                }
            }
        }
        Kind::Hut { roof, villagers: v, .. } => {
            fl(w, 0, 0, 0, 4, 0, 4, COBBLE);
            fl(w, 0, 4, 0, 4, 4, 4, LOG);
            fl(w, 1, 4, 1, 3, 4, 3, PLANKS);
            for &(x, y, z) in &[(0, 1, 0), (0, 2, 0), (0, 3, 0), (4, 1, 0), (4, 2, 0), (4, 3, 0), (0, 1, 4), (0, 2, 4), (0, 3, 4), (4, 1, 4), (4, 2, 4), (4, 3, 4)] {
                p(w, COBBLE, 0, x, y, z);
            }
            fl(w, 0, 1, 1, 0, 3, 3, PLANKS);
            fl(w, 4, 1, 1, 4, 3, 3, PLANKS);
            fl(w, 1, 1, 4, 3, 3, 4, PLANKS);
            p(w, GLASS_PANE, 0, 0, 2, 2);
            p(w, GLASS_PANE, 0, 2, 2, 4);
            p(w, GLASS_PANE, 0, 4, 2, 2);
            for &(x, y) in &[(1, 1), (1, 2), (1, 3), (2, 3), (3, 3), (3, 2), (3, 1)] {
                p(w, PLANKS, 0, x, y, 0);
            }
            step(w, 2);
            fl(w, 1, 1, 1, 3, 3, 3, 0);
            if *roof {
                for x in 0..5 {
                    p(w, FENCE, 0, x, 5, 0);
                }
                for x in 0..5 {
                    p(w, FENCE, 0, x, 5, 4);
                }
                for z in 1..4 {
                    p(w, FENCE, 0, 4, 5, z);
                }
                for z in 1..4 {
                    p(w, FENCE, 0, 0, 5, z);
                }
                let m = f.rot_meta(LADDER, 3);
                for y in 1..=4 {
                    p(w, LADDER, m, 3, y, 3);
                }
            }
            p(w, TORCH, 0, 2, 3, 1);
            base(w, 0, 5, 0, 5, 6, COBBLE);
            villagers(w, &f, clip, v, 1, 1, 2, 1, |_| 0);
        }
        Kind::Church { villagers: v, .. } => {
            fl(w, 1, 1, 1, 3, 3, 7, 0);
            fl(w, 1, 5, 1, 3, 9, 3, 0);
            fl(w, 1, 0, 0, 3, 0, 8, COBBLE);
            fl(w, 1, 1, 0, 3, 10, 0, COBBLE);
            fl(w, 0, 1, 1, 0, 10, 3, COBBLE);
            fl(w, 4, 1, 1, 4, 10, 3, COBBLE);
            fl(w, 0, 0, 4, 0, 4, 7, COBBLE);
            fl(w, 4, 0, 4, 4, 4, 7, COBBLE);
            fl(w, 1, 1, 8, 3, 4, 8, COBBLE);
            fl(w, 1, 5, 4, 3, 10, 4, COBBLE);
            fl(w, 1, 5, 5, 3, 5, 7, COBBLE);
            fl(w, 0, 9, 0, 4, 9, 4, COBBLE);
            fl(w, 0, 4, 0, 4, 4, 4, COBBLE);
            for &(x, y, z) in &[(0, 11, 2), (4, 11, 2), (2, 11, 0), (2, 11, 4), (1, 1, 6), (1, 1, 7), (2, 1, 7), (3, 1, 6), (3, 1, 7)] {
                p(w, COBBLE, 0, x, y, z);
            }
            let m3 = f.rot_meta(STAIRS_COBBLE, 3);
            p(w, STAIRS_COBBLE, m3, 1, 1, 5);
            p(w, STAIRS_COBBLE, m3, 2, 1, 6);
            p(w, STAIRS_COBBLE, m3, 3, 1, 5);
            let m1 = f.rot_meta(STAIRS_COBBLE, 1);
            p(w, STAIRS_COBBLE, m1, 1, 2, 7);
            let m0 = f.rot_meta(STAIRS_COBBLE, 0);
            p(w, STAIRS_COBBLE, m0, 3, 2, 7);
            for &(x, y, z) in &[(0, 2, 2), (0, 3, 2), (4, 2, 2), (4, 3, 2), (0, 6, 2), (0, 7, 2), (4, 6, 2), (4, 7, 2), (2, 6, 0), (2, 7, 0), (2, 6, 4), (2, 7, 4), (0, 3, 6), (4, 3, 6), (2, 3, 8)] {
                p(w, GLASS_PANE, 0, x, y, z);
            }
            for &(x, y, z) in &[(2, 4, 7), (1, 4, 6), (3, 4, 6), (2, 4, 5)] {
                p(w, TORCH, 0, x, y, z);
            }
            let m = f.rot_meta(LADDER, 4);
            for y in 1..=9 {
                p(w, LADDER, m, 3, y, 3);
            }
            p(w, 0, 0, 2, 1, 0);
            p(w, 0, 0, 2, 2, 0);
            let dm = f.rot_meta(64, 1);
            f.wood_door(w, clip, 2, 1, 0, dm);
            step(w, 2);
            base(w, 0, 5, 0, 9, 12, COBBLE);
            villagers(w, &f, clip, v, 2, 1, 2, 1, |_| 2);
        }
        Kind::Library { villagers: v, .. } => {
            fl(w, 1, 1, 1, 7, 5, 4, 0);
            fl(w, 0, 0, 0, 8, 0, 5, COBBLE);
            fl(w, 0, 5, 0, 8, 5, 5, COBBLE);
            fl(w, 0, 6, 1, 8, 6, 4, COBBLE);
            fl(w, 0, 7, 2, 8, 7, 3, COBBLE);
            let m3 = f.rot_meta(STAIRS_WOOD, 3);
            let m2 = f.rot_meta(STAIRS_WOOD, 2);
            for k in -1..=2 {
                for x in 0..=8 {
                    p(w, STAIRS_WOOD, m3, x, 6 + k, k);
                    p(w, STAIRS_WOOD, m2, x, 6 + k, 5 - k);
                }
            }
            fl(w, 0, 1, 0, 0, 1, 5, COBBLE);
            fl(w, 1, 1, 5, 8, 1, 5, COBBLE);
            fl(w, 8, 1, 0, 8, 1, 4, COBBLE);
            fl(w, 2, 1, 0, 7, 1, 0, COBBLE);
            fl(w, 0, 2, 0, 0, 4, 0, COBBLE);
            fl(w, 0, 2, 5, 0, 4, 5, COBBLE);
            fl(w, 8, 2, 5, 8, 4, 5, COBBLE);
            fl(w, 8, 2, 0, 8, 4, 0, COBBLE);
            fl(w, 0, 2, 1, 0, 4, 4, PLANKS);
            fl(w, 1, 2, 5, 7, 4, 5, PLANKS);
            fl(w, 8, 2, 1, 8, 4, 4, PLANKS);
            fl(w, 1, 2, 0, 7, 4, 0, PLANKS);
            for &(x, y, z) in &[(4, 2, 0), (5, 2, 0), (6, 2, 0), (4, 3, 0), (5, 3, 0), (6, 3, 0), (0, 2, 2), (0, 2, 3), (0, 3, 2), (0, 3, 3), (8, 2, 2), (8, 2, 3), (8, 3, 2), (8, 3, 3), (2, 2, 5), (3, 2, 5), (5, 2, 5), (6, 2, 5)] {
                p(w, GLASS_PANE, 0, x, y, z);
            }
            fl(w, 1, 4, 1, 7, 4, 1, PLANKS);
            fl(w, 1, 4, 4, 7, 4, 4, PLANKS);
            fl(w, 1, 3, 4, 7, 3, 4, BOOKSHELF);
            p(w, PLANKS, 0, 7, 1, 4);
            let m0 = f.rot_meta(STAIRS_WOOD, 0);
            p(w, STAIRS_WOOD, m0, 7, 1, 3);
            let m = f.rot_meta(STAIRS_WOOD, 3);
            for x in [6, 5, 4, 3] {
                p(w, STAIRS_WOOD, m, x, 1, 4);
            }
            p(w, FENCE, 0, 6, 1, 3);
            p(w, PLATE, 0, 6, 2, 3);
            p(w, FENCE, 0, 4, 1, 3);
            p(w, PLATE, 0, 4, 2, 3);
            p(w, WORKBENCH, 0, 7, 1, 1);
            p(w, 0, 0, 1, 1, 0);
            p(w, 0, 0, 1, 2, 0);
            let dm = f.rot_meta(64, 1);
            f.wood_door(w, clip, 1, 1, 0, dm);
            step(w, 1);
            base(w, 0, 9, 0, 6, 9, COBBLE);
            villagers(w, &f, clip, v, 2, 1, 2, 1, |_| 1);
        }
        Kind::SmallHouse { tall, table, villagers: v, .. } => {
            fl(w, 1, 1, 1, 3, 5, 4, 0);
            fl(w, 0, 0, 0, 3, 0, 4, COBBLE);
            fl(w, 1, 0, 1, 2, 0, 3, DIRT);
            if *tall {
                fl(w, 1, 4, 1, 2, 4, 3, LOG);
            } else {
                fl(w, 1, 5, 1, 2, 5, 3, LOG);
            }
            for &(x, y, z) in &[(1, 4, 0), (2, 4, 0), (1, 4, 4), (2, 4, 4), (0, 4, 1), (0, 4, 2), (0, 4, 3), (3, 4, 1), (3, 4, 2), (3, 4, 3)] {
                p(w, LOG, 0, x, y, z);
            }
            fl(w, 0, 1, 0, 0, 3, 0, LOG);
            fl(w, 3, 1, 0, 3, 3, 0, LOG);
            fl(w, 0, 1, 4, 0, 3, 4, LOG);
            fl(w, 3, 1, 4, 3, 3, 4, LOG);
            fl(w, 0, 1, 1, 0, 3, 3, PLANKS);
            fl(w, 3, 1, 1, 3, 3, 3, PLANKS);
            fl(w, 1, 1, 0, 2, 3, 0, PLANKS);
            fl(w, 1, 1, 4, 2, 3, 4, PLANKS);
            p(w, GLASS_PANE, 0, 0, 2, 2);
            p(w, GLASS_PANE, 0, 3, 2, 2);
            if *table > 0 {
                p(w, FENCE, 0, *table, 1, 3);
                p(w, PLATE, 0, *table, 2, 3);
            }
            p(w, 0, 0, 1, 1, 0);
            p(w, 0, 0, 1, 2, 0);
            let dm = f.rot_meta(64, 1);
            f.wood_door(w, clip, 1, 1, 0, dm);
            step(w, 1);
            base(w, 0, 4, 0, 5, 6, COBBLE);
            villagers(w, &f, clip, v, 1, 1, 2, 1, |_| 0);
        }
        Kind::Butcher { villagers: v, .. } => {
            fl(w, 1, 1, 1, 7, 4, 4, 0);
            fl(w, 2, 1, 6, 8, 4, 10, 0);
            fl(w, 2, 0, 6, 8, 0, 10, DIRT);
            p(w, COBBLE, 0, 6, 0, 6);
            fl(w, 2, 1, 6, 2, 1, 10, FENCE);
            fl(w, 8, 1, 6, 8, 1, 10, FENCE);
            fl(w, 3, 1, 10, 7, 1, 10, FENCE);
            fl(w, 1, 0, 1, 7, 0, 4, PLANKS);
            fl(w, 0, 0, 0, 0, 3, 5, COBBLE);
            fl(w, 8, 0, 0, 8, 3, 5, COBBLE);
            fl(w, 1, 0, 0, 7, 1, 0, COBBLE);
            fl(w, 1, 0, 5, 7, 1, 5, COBBLE);
            fl(w, 1, 2, 0, 7, 3, 0, PLANKS);
            fl(w, 1, 2, 5, 7, 3, 5, PLANKS);
            fl(w, 0, 4, 1, 8, 4, 1, PLANKS);
            fl(w, 0, 4, 4, 8, 4, 4, PLANKS);
            fl(w, 0, 5, 2, 8, 5, 3, PLANKS);
            for &(x, y, z) in &[(0, 4, 2), (0, 4, 3), (8, 4, 2), (8, 4, 3)] {
                p(w, PLANKS, 0, x, y, z);
            }
            let m3 = f.rot_meta(STAIRS_WOOD, 3);
            let m2 = f.rot_meta(STAIRS_WOOD, 2);
            for k in -1..=2 {
                for x in 0..=8 {
                    p(w, STAIRS_WOOD, m3, x, 4 + k, k);
                    p(w, STAIRS_WOOD, m2, x, 4 + k, 5 - k);
                }
            }
            for &(x, y, z) in &[(0, 2, 1), (0, 2, 4), (8, 2, 1), (8, 2, 4)] {
                p(w, LOG, 0, x, y, z);
            }
            for &(x, y, z) in &[(0, 2, 2), (0, 2, 3), (8, 2, 2), (8, 2, 3), (2, 2, 5), (3, 2, 5), (5, 2, 0), (6, 2, 5)] {
                p(w, GLASS_PANE, 0, x, y, z);
            }
            p(w, FENCE, 0, 2, 1, 3);
            p(w, PLATE, 0, 2, 2, 3);
            p(w, PLANKS, 0, 1, 1, 4);
            let m = f.rot_meta(STAIRS_WOOD, 3);
            p(w, STAIRS_WOOD, m, 2, 1, 4);
            let m = f.rot_meta(STAIRS_WOOD, 1);
            p(w, STAIRS_WOOD, m, 1, 1, 3);
            fl(w, 5, 0, 1, 7, 0, 3, DOUBLE_SLAB);
            p(w, DOUBLE_SLAB, 0, 6, 1, 1);
            p(w, DOUBLE_SLAB, 0, 6, 1, 2);
            p(w, 0, 0, 2, 1, 0);
            p(w, 0, 0, 2, 2, 0);
            p(w, TORCH, 0, 2, 3, 1);
            let dm = f.rot_meta(64, 1);
            f.wood_door(w, clip, 2, 1, 0, dm);
            step(w, 2);
            p(w, 0, 0, 6, 1, 5);
            p(w, 0, 0, 6, 2, 5);
            p(w, TORCH, 0, 6, 3, 4);
            f.wood_door(w, clip, 6, 1, 5, dm);
            base(w, 0, 9, 0, 5, 7, COBBLE);
            villagers(w, &f, clip, v, 4, 1, 2, 2, |i| if i == 0 { 4 } else { 0 });
        }
        Kind::BigField { .. } => {
            fl(w, 0, 1, 0, 12, 4, 8, 0);
            fl(w, 1, 0, 1, 2, 0, 7, FARMLAND);
            fl(w, 4, 0, 1, 5, 0, 7, FARMLAND);
            fl(w, 7, 0, 1, 8, 0, 7, FARMLAND);
            fl(w, 10, 0, 1, 11, 0, 7, FARMLAND);
            fl(w, 0, 0, 0, 0, 0, 8, LOG);
            fl(w, 6, 0, 0, 6, 0, 8, LOG);
            fl(w, 12, 0, 0, 12, 0, 8, LOG);
            fl(w, 1, 0, 0, 11, 0, 0, LOG);
            fl(w, 1, 0, 8, 11, 0, 8, LOG);
            fl(w, 3, 0, 1, 3, 0, 7, WATER);
            fl(w, 9, 0, 1, 9, 0, 7, WATER);
            for z in 1..=7 {
                for x in [1, 2, 4, 5, 7, 8, 10, 11] {
                    let m = int_in_range(&mut w.terrain.rng, 2, 7) as u8;
                    p(w, WHEAT, m, x, 1, z);
                }
            }
            base(w, 0, 13, 0, 9, 4, DIRT);
        }
        Kind::Field { .. } => {
            fl(w, 0, 1, 0, 6, 4, 8, 0);
            fl(w, 1, 0, 1, 2, 0, 7, FARMLAND);
            fl(w, 4, 0, 1, 5, 0, 7, FARMLAND);
            fl(w, 0, 0, 0, 0, 0, 8, LOG);
            fl(w, 6, 0, 0, 6, 0, 8, LOG);
            fl(w, 1, 0, 0, 5, 0, 0, LOG);
            fl(w, 1, 0, 8, 5, 0, 8, LOG);
            fl(w, 3, 0, 1, 3, 0, 7, WATER);
            for z in 1..=7 {
                for x in [1, 2, 4, 5] {
                    let m = int_in_range(&mut w.terrain.rng, 2, 7) as u8;
                    p(w, WHEAT, m, x, 1, z);
                }
            }
            base(w, 0, 7, 0, 9, 4, DIRT);
        }
        Kind::Smithy { villagers: v, .. } => {
            fl(w, 0, 1, 0, 9, 4, 6, 0);
            fl(w, 0, 0, 0, 9, 0, 6, COBBLE);
            fl(w, 0, 4, 0, 9, 4, 6, COBBLE);
            fl(w, 0, 5, 0, 9, 5, 6, SLAB);
            fl(w, 1, 5, 1, 8, 5, 5, 0);
            fl(w, 1, 1, 0, 2, 3, 0, PLANKS);
            fl(w, 0, 1, 0, 0, 4, 0, LOG);
            fl(w, 3, 1, 0, 3, 4, 0, LOG);
            fl(w, 0, 1, 6, 0, 4, 6, LOG);
            p(w, PLANKS, 0, 3, 3, 1);
            fl(w, 3, 1, 2, 3, 3, 2, PLANKS);
            fl(w, 4, 1, 3, 5, 3, 3, PLANKS);
            fl(w, 0, 1, 1, 0, 3, 5, PLANKS);
            fl(w, 1, 1, 6, 5, 3, 6, PLANKS);
            fl(w, 5, 1, 0, 5, 3, 0, FENCE);
            fl(w, 9, 1, 0, 9, 3, 0, FENCE);
            fl(w, 6, 1, 4, 9, 4, 6, COBBLE);
            p(w, LAVA, 0, 7, 1, 5);
            p(w, LAVA, 0, 8, 1, 5);
            p(w, IRON_BARS, 0, 9, 2, 5);
            p(w, IRON_BARS, 0, 9, 2, 4);
            fl(w, 7, 2, 4, 8, 2, 5, 0);
            p(w, COBBLE, 0, 6, 1, 3);
            p(w, FURNACE, 0, 6, 2, 3);
            p(w, FURNACE, 0, 6, 3, 3);
            p(w, DOUBLE_SLAB, 0, 8, 1, 1);
            for &(x, y, z) in &[(0, 2, 2), (0, 2, 4), (2, 2, 6), (4, 2, 6)] {
                p(w, GLASS_PANE, 0, x, y, z);
            }
            p(w, FENCE, 0, 2, 1, 4);
            p(w, PLATE, 0, 2, 2, 4);
            p(w, PLANKS, 0, 1, 1, 5);
            let m = f.rot_meta(STAIRS_WOOD, 3);
            p(w, STAIRS_WOOD, m, 2, 1, 5);
            let m = f.rot_meta(STAIRS_WOOD, 1);
            p(w, STAIRS_WOOD, m, 1, 1, 4);
            for x in 6..=8 {
                step(w, x);
            }
            base(w, 0, 10, 0, 7, 6, COBBLE);
            villagers(w, &f, clip, v, 7, 1, 1, 1, |_| 3);
        }
        Kind::House { villagers: v, .. } => {
            fl(w, 1, 1, 1, 7, 4, 4, 0);
            fl(w, 2, 1, 6, 8, 4, 10, 0);
            fl(w, 2, 0, 5, 8, 0, 10, PLANKS);
            fl(w, 1, 0, 1, 7, 0, 4, PLANKS);
            fl(w, 0, 0, 0, 0, 3, 5, COBBLE);
            fl(w, 8, 0, 0, 8, 3, 10, COBBLE);
            fl(w, 1, 0, 0, 7, 2, 0, COBBLE);
            fl(w, 1, 0, 5, 2, 1, 5, COBBLE);
            fl(w, 2, 0, 6, 2, 3, 10, COBBLE);
            fl(w, 3, 0, 10, 7, 3, 10, COBBLE);
            fl(w, 1, 2, 0, 7, 3, 0, PLANKS);
            fl(w, 1, 2, 5, 2, 3, 5, PLANKS);
            fl(w, 0, 4, 1, 8, 4, 1, PLANKS);
            fl(w, 0, 4, 4, 3, 4, 4, PLANKS);
            fl(w, 0, 5, 2, 8, 5, 3, PLANKS);
            for &(x, y, z) in &[(0, 4, 2), (0, 4, 3), (8, 4, 2), (8, 4, 3), (8, 4, 4)] {
                p(w, PLANKS, 0, x, y, z);
            }
            let m3 = f.rot_meta(STAIRS_WOOD, 3);
            let m2 = f.rot_meta(STAIRS_WOOD, 2);
            for k in -1..=2 {
                for x in 0..=8 {
                    p(w, STAIRS_WOOD, m3, x, 4 + k, k);
                    if (k > -1 || x <= 1) && (k > 0 || x <= 3) && (k > 1 || x <= 4 || x >= 6) {
                        p(w, STAIRS_WOOD, m2, x, 4 + k, 5 - k);
                    }
                }
            }
            fl(w, 3, 4, 5, 3, 4, 10, PLANKS);
            fl(w, 7, 4, 2, 7, 4, 10, PLANKS);
            fl(w, 4, 5, 4, 4, 5, 10, PLANKS);
            fl(w, 6, 5, 4, 6, 5, 10, PLANKS);
            fl(w, 5, 6, 3, 5, 6, 10, PLANKS);
            let m0 = f.rot_meta(STAIRS_WOOD, 0);
            for k in (1..=4).rev() {
                p(w, PLANKS, 0, k, 2 + k, 7 - k);
                for z in (8 - k)..=10 {
                    p(w, STAIRS_WOOD, m0, k, 2 + k, z);
                }
            }
            let m1 = f.rot_meta(STAIRS_WOOD, 1);
            p(w, PLANKS, 0, 6, 6, 3);
            p(w, PLANKS, 0, 7, 5, 4);
            p(w, STAIRS_WOOD, m1, 6, 6, 4);
            for x in 6..=8 {
                for z in 5..=10 {
                    p(w, STAIRS_WOOD, m1, x, 12 - x, z);
                }
            }
            for &(id, x, y, z) in &[
                (LOG, 0, 2, 1),
                (LOG, 0, 2, 4),
                (GLASS_PANE, 0, 2, 2),
                (GLASS_PANE, 0, 2, 3),
                (LOG, 4, 2, 0),
                (GLASS_PANE, 5, 2, 0),
                (LOG, 6, 2, 0),
                (LOG, 8, 2, 1),
                (GLASS_PANE, 8, 2, 2),
                (GLASS_PANE, 8, 2, 3),
                (LOG, 8, 2, 4),
                (PLANKS, 8, 2, 5),
                (LOG, 8, 2, 6),
                (GLASS_PANE, 8, 2, 7),
                (GLASS_PANE, 8, 2, 8),
                (LOG, 8, 2, 9),
                (LOG, 2, 2, 6),
                (GLASS_PANE, 2, 2, 7),
                (GLASS_PANE, 2, 2, 8),
                (LOG, 2, 2, 9),
                (LOG, 4, 4, 10),
                (GLASS_PANE, 5, 4, 10),
                (LOG, 6, 4, 10),
                (PLANKS, 5, 5, 10),
            ] {
                p(w, id, 0, x, y, z);
            }
            p(w, 0, 0, 2, 1, 0);
            p(w, 0, 0, 2, 2, 0);
            p(w, TORCH, 0, 2, 3, 1);
            let dm = f.rot_meta(64, 1);
            f.wood_door(w, clip, 2, 1, 0, dm);
            fl(w, 1, 0, -1, 3, 2, -1, 0);
            step(w, 2);
            base(w, 0, 9, 0, 5, 7, COBBLE);
            base(w, 2, 9, 5, 11, 7, COBBLE);
            villagers(w, &f, clip, v, 4, 1, 2, 2, |_| 0);
        }
        Kind::Lamp { .. } => {
            fl(w, 0, 0, 0, 2, 3, 1, 0);
            p(w, FENCE, 0, 1, 0, 0);
            p(w, FENCE, 0, 1, 1, 0);
            p(w, FENCE, 0, 1, 2, 0);
            p(w, WOOL, 15, 1, 3, 0);
            p(w, TORCH, 15, 0, 3, 0);
            p(w, TORCH, 15, 1, 3, 1);
            p(w, TORCH, 15, 2, 3, 0);
            p(w, TORCH, 15, 1, 3, -1);
        }
    }
}

/// `xn`: os inícios de vila conhecidos.
pub type Villages = StructureMap<Start>;

impl StructureMap<Start> {
    /// `xn.a(x, z)`: a região de 32×32 chunks escolhe um chunk (com o `ry.w` ressemeado por `ry.x(rx, rz, 10387312)`), que só
    /// vale se a coluna `(x·16 + 8, z·16 + 8)` é de planície ou deserto.
    fn is_spot(world_rng: &mut JavaRandom, terrain: &Terrain, seed: i64, x: i32, z: i32) -> bool {
        let (spacing, sep) = (32, 8);
        let (mut rx, mut rz) = (x, z);
        if rx < 0 {
            rx -= spacing - 1;
        }
        if rz < 0 {
            rz -= spacing - 1;
        }
        let (rx, rz) = (rx / spacing, rz / spacing);
        // `ry.x(int, int, int)`
        world_rng.set_seed((rx as i64).wrapping_mul(341873128712).wrapping_add((rz as i64).wrapping_mul(132897987541)).wrapping_add(seed).wrapping_add(10387312));
        let cx = rx * spacing + world_rng.next_int_bound(spacing - sep);
        let cz = rz * spacing + world_rng.next_int_bound(spacing - sep);
        x == cx && z == cz && terrain.biomes_viable(x * 16 + 8, z * 16 + 8, 0, &BIOMES)
    }

    /// Registra os inícios em volta do chunk gerado (`e.a(this, ry, cx, cz, byte[])` no `xj.b`).
    pub fn register(&mut self, seed: i64, cx: i32, cz: i32, terrain: &Terrain, world_rng: &mut JavaRandom) {
        self.register_with(seed, cx, cz, |_, x, z| Self::is_spot(world_rng, terrain, seed, x, z), |rng, x, z| Start::new(rng, x, z, terrain));
    }
}
