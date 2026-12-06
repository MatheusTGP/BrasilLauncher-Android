//! Fortalezas do 1.0: porte fiel de `dc` (MapGenStronghold: 3 posições num anel), `kg` (início), `tc` (fábrica de peças com pesos
//! e limites `ci`/`iz`/`th`), `os` (base: portas `mj`, saídas para frente/esquerda/direita) e das peças `vl`/`aeh` (escada em
//! caracol, o início), `gp` (corredor), `fj` (prisão), `hq` (curva), `jt` (sala de cruzamento), `so` (escada reta), `kt`
//! (cruzamento de 5 saídas), `ys` (corredor do baú), `zc` (biblioteca), `ir` (sala do portal) e `vn` (tampão).
//!
//! Peculiaridade reproduzida: `xg` (curva para o outro lado) não tem `xg.a(...)` próprio, então a fábrica chama o `hq.a(...)`
//! herdado e cria uma `hq`: no 1.0 todas as curvas são `hq`.
use mcr_core::jrandom::JavaRandom;

use crate::{
    structure::{first_intersecting, sink, BBox, Frame, Loot, StructureMap, StructureStart},
    terrain::Terrain,
    world::World,
};

const STONE_BRICK: u8 = 98;
const IRON_BARS: u8 = 101;
const WOOD_DOOR: u8 = 64;
const IRON_DOOR: u8 = 71;
const BUTTON: u8 = 77;
const SLAB: u8 = 44;
const DOUBLE_SLAB: u8 = 43;
const TORCH: u8 = 50;
const WATER: u8 = 8;
const COBBLE: u8 = 4;
const PLANKS: u8 = 5;
const LADDER: u8 = 65;
const STAIRS_COBBLE: u8 = 67;
const STAIRS_BRICK: u8 = 109;
const WEB: u8 = 30;
const BOOKSHELF: u8 = 47;
const FENCE: u8 = 85;
const LAVA: u8 = 10;
const END_FRAME: u8 = 120;
const SPAWNER: u8 = 52;

/// `jt.c`: o baú da sala de cruzamento.
const ROOM_LOOT: [Loot; 7] = [
    Loot { id: 265, damage: 0, min: 1, max: 5, weight: 10 },
    Loot { id: 266, damage: 0, min: 1, max: 3, weight: 5 },
    Loot { id: 331, damage: 0, min: 4, max: 9, weight: 5 },
    Loot { id: 263, damage: 0, min: 3, max: 8, weight: 10 },
    Loot { id: 297, damage: 0, min: 1, max: 3, weight: 15 },
    Loot { id: 260, damage: 0, min: 1, max: 3, weight: 15 },
    Loot { id: 257, damage: 0, min: 1, max: 1, weight: 1 },
];

/// `ys.a`: o baú do corredor.
const CORRIDOR_LOOT: [Loot; 14] = [
    Loot { id: 368, damage: 0, min: 1, max: 1, weight: 10 },
    Loot { id: 264, damage: 0, min: 1, max: 3, weight: 3 },
    Loot { id: 265, damage: 0, min: 1, max: 5, weight: 10 },
    Loot { id: 266, damage: 0, min: 1, max: 3, weight: 5 },
    Loot { id: 331, damage: 0, min: 4, max: 9, weight: 5 },
    Loot { id: 297, damage: 0, min: 1, max: 3, weight: 15 },
    Loot { id: 260, damage: 0, min: 1, max: 3, weight: 15 },
    Loot { id: 257, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 267, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 307, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 306, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 308, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 309, damage: 0, min: 1, max: 1, weight: 5 },
    Loot { id: 322, damage: 0, min: 1, max: 1, weight: 1 },
];

/// `zc.b`: o baú da biblioteca.
const LIBRARY_LOOT: [Loot; 4] = [
    Loot { id: 340, damage: 0, min: 1, max: 3, weight: 20 },
    Loot { id: 339, damage: 0, min: 2, max: 7, weight: 20 },
    Loot { id: 358, damage: 0, min: 1, max: 1, weight: 1 },
    Loot { id: 345, damage: 0, min: 1, max: 1, weight: 1 },
];

/// `mj`: a passagem de uma peça para a seguinte.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Door {
    Open,
    Wood,
    Grates,
    Iron,
}

/// `os.a(Random)`: 40% aberta, 20% de madeira, 20% grade, 20% de ferro.
fn roll_door(rng: &mut JavaRandom) -> Door {
    match rng.next_int_bound(5) {
        2 => Door::Wood,
        3 => Door::Grates,
        4 => Door::Iron,
        _ => Door::Open,
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Kind {
    /// `vl` (e o início `aeh`): escada em caracol; `source` = é o início.
    Stairs { source: bool, door: Door },
    /// `gp`: corredor com saídas laterais opcionais.
    Straight { door: Door, left: bool, right: bool },
    /// `fj`
    Prison { door: Door },
    /// `hq`
    Turn { door: Door },
    /// `jt`: `kind` (`b`, 0 a 4) escolhe o miolo (pilar, fonte, mezanino com baú...).
    RoomCrossing { door: Door, kind: i32 },
    /// `so`
    StairsStraight { door: Door },
    /// `kt`: as quatro saídas laterais (`b c d h`).
    Crossing { door: Door, exits: [bool; 4] },
    /// `ys`
    ChestCorridor { door: Door, chest_done: bool },
    /// `zc`
    Library { door: Door, tall: bool },
    /// `ir`
    PortalRoom { spawner_done: bool },
    /// `vn`: tampão de `steps` blocos que fecha um corredor sem saída.
    Filler { steps: i32 },
}

#[derive(Clone, Debug, PartialEq)]
pub struct Piece {
    pub frame: Frame,
    pub depth: i32,
    pub kind: Kind,
}

impl Piece {
    /// O nome da classe original (para o teste de paridade do traçado).
    pub fn class_name(&self, index: usize) -> &'static str {
        match self.kind {
            Kind::Stairs { .. } if index == 0 => "aeh",
            Kind::Stairs { .. } => "vl",
            Kind::Straight { .. } => "gp",
            Kind::Prison { .. } => "fj",
            Kind::Turn { .. } => "hq",
            Kind::RoomCrossing { .. } => "jt",
            Kind::StairsStraight { .. } => "so",
            Kind::Crossing { .. } => "kt",
            Kind::ChestCorridor { .. } => "ys",
            Kind::Library { .. } => "zc",
            Kind::PortalRoom { .. } => "ir",
            Kind::Filler { .. } => "vn",
        }
    }
}

/// Os tipos sorteáveis de `tc.b` (na ordem do original).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Type {
    Straight,
    Prison,
    LeftTurn,
    RightTurn,
    RoomCrossing,
    StairsStraight,
    Stairs,
    Crossing,
    ChestCorridor,
    Library,
    PortalRoom,
}

/// `ci` (e `iz`/`th`): peso, quantas já saíram e o limite.
#[derive(Clone, Copy, Debug)]
struct Weight {
    ty: Type,
    weight: i32,
    count: i32,
    limit: i32,
}

impl Weight {
    /// `ci.a(int)`: a biblioteca (`iz`) só depois da profundidade 4, a sala do portal (`th`) depois da 5.
    fn can_at(&self, depth: i32) -> bool {
        let more = self.limit == 0 || self.count < self.limit;
        match self.ty {
            Type::Library => more && depth > 4,
            Type::PortalRoom => more && depth > 5,
            _ => more,
        }
    }

    /// `ci.a()`
    fn can_more(&self) -> bool {
        self.limit == 0 || self.count < self.limit
    }
}

/// O estado estático de `tc` (refeito a cada início por `tc.a()`) e os campos do início `aeh`.
struct Gen {
    weights: Vec<Weight>,
    total: i32,
    /// `tc.d`: a próxima peça já escolhida (o início força um cruzamento `kt`).
    forced: Option<Type>,
    /// `aeh.a`: o último peso usado (a mesma peça não sai duas vezes seguidas).
    last: Option<Type>,
    /// `aeh.b`: a sala do portal.
    portal: Option<usize>,
    /// `aeh.c`: as peças que ainda vão montar as suas saídas.
    pending: Vec<usize>,
}

impl Gen {
    /// `tc.a()`
    fn new() -> Self {
        let w = |ty, weight, limit| Weight { ty, weight, count: 0, limit };
        Self {
            weights: vec![
                w(Type::Straight, 40, 0),
                w(Type::Prison, 5, 5),
                w(Type::LeftTurn, 20, 0),
                w(Type::RightTurn, 20, 0),
                w(Type::RoomCrossing, 10, 6),
                w(Type::StairsStraight, 5, 5),
                w(Type::Stairs, 5, 5),
                w(Type::Crossing, 5, 4),
                w(Type::ChestCorridor, 5, 4),
                w(Type::Library, 10, 2),
                w(Type::PortalRoom, 20, 1),
            ],
            total: 0,
            forced: None,
            last: None,
            portal: None,
            pending: Vec::new(),
        }
    }

    /// `tc.c()`: soma os pesos; devolve se ainda há alguma peça limitada por sair.
    fn check(&mut self) -> bool {
        let mut any = false;
        self.total = 0;
        for w in &self.weights {
            if w.limit > 0 && w.count < w.limit {
                any = true;
            }
            self.total += w.weight;
        }
        any
    }
}

fn valid_box(b: &BBox) -> bool {
    b.y0 > 10
}

fn boxes(pieces: &[Piece]) -> impl Iterator<Item = &BBox> {
    pieces.iter().map(|p| &p.frame.bb)
}

fn free(pieces: &[Piece], b: &BBox) -> bool {
    first_intersecting(boxes(pieces), b).is_none()
}

/// `tc.a(Class, List, Random, x, y, z, dir, profundidade)` → `X.a(...)` de cada tipo.
#[allow(clippy::too_many_arguments)]
fn make(ty: Type, pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<Piece> {
    let piece = |bb: BBox, kind: Kind| Some(Piece { frame: Frame { bb, orient: dir }, depth, kind });
    match ty {
        Type::Straight => {
            let bb = BBox::oriented(x, y, z, -1, -1, 0, 5, 5, 7, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            let door = roll_door(rng);
            let left = rng.next_int_bound(2) == 0;
            let right = rng.next_int_bound(2) == 0;
            piece(bb, Kind::Straight { door, left, right })
        }
        Type::Prison => {
            let bb = BBox::oriented(x, y, z, -1, -1, 0, 9, 5, 11, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::Prison { door: roll_door(rng) })
        }
        // `xg.a` é o `hq.a` herdado: as duas curvas criam `hq`
        Type::LeftTurn | Type::RightTurn => {
            let bb = BBox::oriented(x, y, z, -1, -1, 0, 5, 5, 5, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::Turn { door: roll_door(rng) })
        }
        Type::RoomCrossing => {
            let bb = BBox::oriented(x, y, z, -4, -1, 0, 11, 7, 11, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            let door = roll_door(rng);
            let kind = rng.next_int_bound(5);
            piece(bb, Kind::RoomCrossing { door, kind })
        }
        Type::StairsStraight => {
            let bb = BBox::oriented(x, y, z, -1, -7, 0, 5, 11, 8, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::StairsStraight { door: roll_door(rng) })
        }
        Type::Stairs => {
            let bb = BBox::oriented(x, y, z, -1, -7, 0, 5, 11, 5, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::Stairs { source: false, door: roll_door(rng) })
        }
        Type::Crossing => {
            let bb = BBox::oriented(x, y, z, -4, -3, 0, 10, 9, 11, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            let door = roll_door(rng);
            let a = rng.next_bool();
            let b = rng.next_bool();
            let c = rng.next_bool();
            let d = rng.next_int_bound(3) > 0;
            piece(bb, Kind::Crossing { door, exits: [a, b, c, d] })
        }
        Type::ChestCorridor => {
            let bb = BBox::oriented(x, y, z, -1, -1, 0, 5, 5, 7, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::ChestCorridor { door: roll_door(rng), chest_done: false })
        }
        Type::Library => {
            let mut bb = BBox::oriented(x, y, z, -4, -1, 0, 14, 11, 15, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                bb = BBox::oriented(x, y, z, -4, -1, 0, 14, 6, 15, dir);
                if !(valid_box(&bb) && free(pieces, &bb)) {
                    return None;
                }
            }
            let door = roll_door(rng);
            piece(bb, Kind::Library { door, tall: bb.size_y() > 6 })
        }
        Type::PortalRoom => {
            let bb = BBox::oriented(x, y, z, -4, -1, 0, 11, 8, 16, dir);
            if !(valid_box(&bb) && free(pieces, &bb)) {
                return None;
            }
            piece(bb, Kind::PortalRoom { spawner_done: false })
        }
    }
}

/// `vn.a(List, Random, x, y, z, dir)`: o tampão encosta na peça que ocupa a frente, com 3 a 1 blocos de fundo.
fn filler_box(pieces: &[Piece], x: i32, y: i32, z: i32, dir: i32) -> Option<BBox> {
    let bb = BBox::oriented(x, y, z, -1, -1, 0, 5, 5, 4, dir);
    let hit = first_intersecting(boxes(pieces), &bb)?;
    let other = pieces[hit].frame.bb;
    if other.y0 == bb.y0 {
        for i in (1..=3).rev() {
            let shorter = BBox::oriented(x, y, z, -1, -1, 0, 5, 5, i - 1, dir);
            if !other.intersects(&shorter) {
                return Some(BBox::oriented(x, y, z, -1, -1, 0, 5, 5, i, dir));
            }
        }
    }
    None
}

/// `tc.b(aeh, List, Random, x, y, z, dir, profundidade)`
#[allow(clippy::too_many_arguments)]
fn pick(g: &mut Gen, pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<Piece> {
    if !g.check() {
        return None;
    }
    if let Some(ty) = g.forced.take() {
        if let Some(p) = make(ty, pieces, rng, x, y, z, dir, depth) {
            return Some(p);
        }
    }
    for _ in 0..5 {
        let mut r = rng.next_int_bound(g.total);
        let mut i = 0;
        while i < g.weights.len() {
            let w = g.weights[i];
            r -= w.weight;
            if r < 0 {
                if !w.can_at(depth) || Some(w.ty) == g.last {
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
    let bb = filler_box(pieces, x, y, z, dir)?;
    if bb.y0 > 1 {
        let steps = if dir != 2 && dir != 0 { bb.size_x() } else { bb.size_z() };
        Some(Piece { frame: Frame { bb, orient: dir }, depth, kind: Kind::Filler { steps } })
    } else {
        None
    }
}

/// `tc.c(aeh, List, Random, x, y, z, dir, profundidade)` (chamado como `tc.a`): até profundidade 50 e 112 blocos do início.
#[allow(clippy::too_many_arguments)]
fn next(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) {
    if depth > 50 {
        return;
    }
    let start = pieces[0].frame.bb;
    if (x - start.x0).abs() <= 112 && (z - start.z0).abs() <= 112 {
        if let Some(p) = pick(g, pieces, rng, x, y, z, dir, depth + 1) {
            pieces.push(p);
            g.pending.push(pieces.len() - 1);
        }
    }
}

/// `os.a/b/c(aeh, List, Random, a, b)`: saída para frente, para a esquerda e para a direita.
fn forward(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize, a: i32, b: i32) {
    let (bb, f, d) = (pieces[i].frame.bb, pieces[i].frame.orient, pieces[i].depth);
    match f {
        0 => next(g, pieces, rng, bb.x0 + a, bb.y0 + b, bb.z1 + 1, f, d),
        1 => next(g, pieces, rng, bb.x0 - 1, bb.y0 + b, bb.z0 + a, f, d),
        2 => next(g, pieces, rng, bb.x0 + a, bb.y0 + b, bb.z0 - 1, f, d),
        3 => next(g, pieces, rng, bb.x1 + 1, bb.y0 + b, bb.z0 + a, f, d),
        _ => {}
    }
}

fn left(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize, a: i32, b: i32) {
    let (bb, f, d) = (pieces[i].frame.bb, pieces[i].frame.orient, pieces[i].depth);
    match f {
        0 | 2 => next(g, pieces, rng, bb.x0 - 1, bb.y0 + a, bb.z0 + b, 1, d),
        1 | 3 => next(g, pieces, rng, bb.x0 + b, bb.y0 + a, bb.z0 - 1, 2, d),
        _ => {}
    }
}

fn right(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize, a: i32, b: i32) {
    let (bb, f, d) = (pieces[i].frame.bb, pieces[i].frame.orient, pieces[i].depth);
    match f {
        0 | 2 => next(g, pieces, rng, bb.x1 + 1, bb.y0 + a, bb.z0 + b, 3, d),
        1 | 3 => next(g, pieces, rng, bb.x0 + b, bb.y0 + a, bb.z1 + 1, 0, d),
        _ => {}
    }
}

/// `nk.a(nk, List, Random)` de cada peça: as saídas.
fn build(g: &mut Gen, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize) {
    let f = pieces[i].frame.orient;
    match pieces[i].kind.clone() {
        Kind::Stairs { source, .. } => {
            if source {
                g.forced = Some(Type::Crossing);
            }
            forward(g, pieces, rng, i, 1, 1);
        }
        Kind::Straight { left: l, right: r, .. } => {
            forward(g, pieces, rng, i, 1, 1);
            if l {
                left(g, pieces, rng, i, 1, 2);
            }
            if r {
                right(g, pieces, rng, i, 1, 2);
            }
        }
        Kind::Prison { .. } | Kind::StairsStraight { .. } | Kind::ChestCorridor { .. } => forward(g, pieces, rng, i, 1, 1),
        Kind::Turn { .. } => {
            if f != 2 && f != 3 {
                right(g, pieces, rng, i, 1, 1);
            } else {
                left(g, pieces, rng, i, 1, 1);
            }
        }
        Kind::RoomCrossing { .. } => {
            forward(g, pieces, rng, i, 4, 1);
            left(g, pieces, rng, i, 1, 4);
            right(g, pieces, rng, i, 1, 4);
        }
        Kind::Crossing { exits, .. } => {
            let (mut a, mut b) = (3, 5);
            if f == 1 || f == 2 {
                a = 8 - a;
                b = 8 - b;
            }
            forward(g, pieces, rng, i, 5, 1);
            if exits[0] {
                left(g, pieces, rng, i, a, 1);
            }
            if exits[1] {
                left(g, pieces, rng, i, b, 7);
            }
            if exits[2] {
                right(g, pieces, rng, i, a, 1);
            }
            if exits[3] {
                right(g, pieces, rng, i, b, 7);
            }
        }
        Kind::PortalRoom { .. } => g.portal = Some(i),
        Kind::Library { .. } | Kind::Filler { .. } => {}
    }
}

/// `kg`: uma fortaleza inteira.
#[derive(Clone, Debug)]
pub struct Start {
    pub bb: BBox,
    pub pieces: Vec<Piece>,
}

impl Start {
    /// `kg(ry, Random, cx, cz)`: a escada inicial em `(cx·16 + 2, 64, cz·16 + 2)`, as peças sorteadas da fila, e o conjunto descido
    /// para baixo do nível do mar. Devolve também se saiu a sala do portal (`dc.b` repete até sair).
    fn build_once(rng: &mut JavaRandom, cx: i32, cz: i32) -> (Self, bool) {
        let mut g = Gen::new();
        let (x, z) = ((cx << 4) + 2, (cz << 4) + 2);
        // `vl(int, Random, x, z)`: orientação sorteada, porta aberta
        let orient = rng.next_int_bound(4);
        let bb = BBox::new(x, 64, z, x + 5 - 1, 74, z + 5 - 1);
        let mut pieces = vec![Piece { frame: Frame { bb, orient }, depth: 0, kind: Kind::Stairs { source: true, door: Door::Open } }];
        build(&mut g, &mut pieces, rng, 0);
        while !g.pending.is_empty() {
            let k = rng.next_int_bound(g.pending.len() as i32) as usize;
            let i = g.pending.remove(k);
            build(&mut g, &mut pieces, rng, i);
        }
        let mut bb = BBox::empty();
        for p in &pieces {
            bb.expand(&p.frame.bb);
        }
        let dy = sink(rng, &mut bb, 10);
        for p in &mut pieces {
            p.frame.bb.offset(0, dy, 0);
        }
        (Self { bb, pieces }, g.portal.is_some())
    }

    /// `dc.b(cx, cz)`
    pub fn new(rng: &mut JavaRandom, cx: i32, cz: i32) -> Self {
        loop {
            let (s, portal) = Self::build_once(rng, cx, cz);
            if !s.pieces.is_empty() && portal {
                return s;
            }
        }
    }
}

impl StructureStart for Start {
    fn bb(&self) -> BBox {
        self.bb
    }

    /// `oa.a(ry, Random, nl)`: a peça que encontra líquido sai da lista de vez.
    fn place(&mut self, w: &mut World, clip: &BBox) {
        let mut i = 0;
        while i < self.pieces.len() {
            if self.pieces[i].frame.bb.intersects(clip) && !place_piece(w, &mut self.pieces[i], clip) {
                self.pieces.remove(i);
            } else {
                i += 1;
            }
        }
    }
}

/// `os.a(ry, Random, nl, mj, x, y, z)`: a passagem 3×3 na parede.
fn door(w: &mut World, f: &Frame, clip: &BBox, door: Door, x: i32, y: i32, z: i32) {
    let p = |w: &mut World, id: u8, meta: u8, dx: i32, dy: i32, dz: i32| f.place(w, id, meta, x + dx, y + dy, z + dz, clip);
    match door {
        Door::Open => f.fill(w, clip, x, y, z, x + 3 - 1, y + 3 - 1, z, 0, 0, false),
        Door::Wood | Door::Iron => {
            for (dx, dy) in [(0, 0), (0, 1), (0, 2), (1, 2), (2, 2), (2, 1), (2, 0)] {
                p(w, STONE_BRICK, 0, dx, dy, 0);
            }
            let id = if door == Door::Wood { WOOD_DOOR } else { IRON_DOOR };
            p(w, id, 0, 1, 0, 0);
            p(w, id, 8, 1, 1, 0);
            if door == Door::Iron {
                let m4 = f.rot_meta(BUTTON, 4);
                let m3 = f.rot_meta(BUTTON, 3);
                p(w, BUTTON, m4, 2, 1, 1);
                p(w, BUTTON, m3, 2, 1, -1);
            }
        }
        Door::Grates => {
            p(w, 0, 0, 1, 0, 0);
            p(w, 0, 0, 1, 1, 0);
            for (dx, dy) in [(0, 0), (0, 1), (0, 2), (1, 2), (2, 2), (2, 1), (2, 0)] {
                p(w, IRON_BARS, 0, dx, dy, 0);
            }
        }
    }
}

/// `nk.a(ry, Random, nl)` de cada peça.
fn place_piece(w: &mut World, piece: &mut Piece, clip: &BBox) -> bool {
    let f = piece.frame;
    // a sala do portal (`ir`) não confere líquido
    if !matches!(piece.kind, Kind::PortalRoom { .. }) && f.liquid_around(w, clip) {
        return false;
    }
    let p = |w: &mut World, id: u8, meta: u8, x: i32, y: i32, z: i32| f.place(w, id, meta, x, y, z, clip);
    match &mut piece.kind {
        Kind::Stairs { door: d, .. } => {
            f.fill_stone(w, clip, 0, 0, 0, 4, 10, 4, true);
            door(w, &f, clip, *d, 1, 7, 0);
            door(w, &f, clip, Door::Open, 1, 1, 4);
            for &(id, x, y, z) in &[
                (STONE_BRICK, 2, 6, 1),
                (STONE_BRICK, 1, 5, 1),
                (SLAB, 1, 6, 1),
                (STONE_BRICK, 1, 5, 2),
                (STONE_BRICK, 1, 4, 3),
                (SLAB, 1, 5, 3),
                (STONE_BRICK, 2, 4, 3),
                (STONE_BRICK, 3, 3, 3),
                (SLAB, 3, 4, 3),
                (STONE_BRICK, 3, 3, 2),
                (STONE_BRICK, 3, 2, 1),
                (SLAB, 3, 3, 1),
                (STONE_BRICK, 2, 2, 1),
                (STONE_BRICK, 1, 1, 1),
                (SLAB, 1, 2, 1),
                (STONE_BRICK, 1, 1, 2),
                (SLAB, 1, 1, 3),
            ] {
                p(w, id, 0, x, y, z);
            }
        }
        Kind::Straight { door: d, left, right } => {
            f.fill_stone(w, clip, 0, 0, 0, 4, 4, 6, true);
            door(w, &f, clip, *d, 1, 1, 0);
            door(w, &f, clip, Door::Open, 1, 1, 6);
            f.random_place(w, clip, 0.1, 1, 2, 1, TORCH, 0);
            f.random_place(w, clip, 0.1, 3, 2, 1, TORCH, 0);
            f.random_place(w, clip, 0.1, 1, 2, 5, TORCH, 0);
            f.random_place(w, clip, 0.1, 3, 2, 5, TORCH, 0);
            if *left {
                f.fill(w, clip, 0, 1, 2, 0, 3, 4, 0, 0, false);
            }
            if *right {
                f.fill(w, clip, 4, 1, 2, 4, 3, 4, 0, 0, false);
            }
        }
        Kind::Prison { door: d } => {
            f.fill_stone(w, clip, 0, 0, 0, 8, 4, 10, true);
            door(w, &f, clip, *d, 1, 1, 0);
            f.fill(w, clip, 1, 1, 10, 3, 3, 10, 0, 0, false);
            f.fill_stone(w, clip, 4, 1, 1, 4, 3, 1, false);
            f.fill_stone(w, clip, 4, 1, 3, 4, 3, 3, false);
            f.fill_stone(w, clip, 4, 1, 7, 4, 3, 7, false);
            f.fill_stone(w, clip, 4, 1, 9, 4, 3, 9, false);
            f.fill(w, clip, 4, 1, 4, 4, 3, 6, IRON_BARS, IRON_BARS, false);
            f.fill(w, clip, 5, 1, 5, 7, 3, 5, IRON_BARS, IRON_BARS, false);
            p(w, IRON_BARS, 0, 4, 3, 2);
            p(w, IRON_BARS, 0, 4, 3, 8);
            let m = f.rot_meta(IRON_DOOR, 3);
            p(w, IRON_DOOR, m, 4, 1, 2);
            p(w, IRON_DOOR, m + 8, 4, 2, 2);
            p(w, IRON_DOOR, m, 4, 1, 8);
            p(w, IRON_DOOR, m + 8, 4, 2, 8);
        }
        Kind::Turn { door: d } => {
            f.fill_stone(w, clip, 0, 0, 0, 4, 4, 4, true);
            door(w, &f, clip, *d, 1, 1, 0);
            if f.orient != 2 && f.orient != 3 {
                f.fill(w, clip, 4, 1, 1, 4, 3, 3, 0, 0, false);
            } else {
                f.fill(w, clip, 0, 1, 1, 0, 3, 3, 0, 0, false);
            }
        }
        Kind::RoomCrossing { door: d, kind } => {
            f.fill_stone(w, clip, 0, 0, 0, 10, 6, 10, true);
            door(w, &f, clip, *d, 4, 1, 0);
            f.fill(w, clip, 4, 1, 10, 6, 3, 10, 0, 0, false);
            f.fill(w, clip, 0, 1, 4, 0, 3, 6, 0, 0, false);
            f.fill(w, clip, 10, 1, 4, 10, 3, 6, 0, 0, false);
            match *kind {
                0 => {
                    for &(id, x, y, z) in &[
                        (STONE_BRICK, 5, 1, 5),
                        (STONE_BRICK, 5, 2, 5),
                        (STONE_BRICK, 5, 3, 5),
                        (TORCH, 4, 3, 5),
                        (TORCH, 6, 3, 5),
                        (TORCH, 5, 3, 4),
                        (TORCH, 5, 3, 6),
                        (SLAB, 4, 1, 4),
                        (SLAB, 4, 1, 5),
                        (SLAB, 4, 1, 6),
                        (SLAB, 6, 1, 4),
                        (SLAB, 6, 1, 5),
                        (SLAB, 6, 1, 6),
                        (SLAB, 5, 1, 4),
                        (SLAB, 5, 1, 6),
                    ] {
                        p(w, id, 0, x, y, z);
                    }
                }
                1 => {
                    for k in 0..5 {
                        p(w, STONE_BRICK, 0, 3, 1, 3 + k);
                        p(w, STONE_BRICK, 0, 7, 1, 3 + k);
                        p(w, STONE_BRICK, 0, 3 + k, 1, 3);
                        p(w, STONE_BRICK, 0, 3 + k, 1, 7);
                    }
                    p(w, STONE_BRICK, 0, 5, 1, 5);
                    p(w, STONE_BRICK, 0, 5, 2, 5);
                    p(w, STONE_BRICK, 0, 5, 3, 5);
                    p(w, WATER, 0, 5, 4, 5);
                }
                2 => {
                    for k in 1..=9 {
                        p(w, COBBLE, 0, 1, 3, k);
                        p(w, COBBLE, 0, 9, 3, k);
                    }
                    for k in 1..=9 {
                        p(w, COBBLE, 0, k, 3, 1);
                        p(w, COBBLE, 0, k, 3, 9);
                    }
                    for &(x, y, z) in &[(5, 1, 4), (5, 1, 6), (5, 3, 4), (5, 3, 6), (4, 1, 5), (6, 1, 5), (4, 3, 5), (6, 3, 5)] {
                        p(w, COBBLE, 0, x, y, z);
                    }
                    for k in 1..=3 {
                        p(w, COBBLE, 0, 4, k, 4);
                        p(w, COBBLE, 0, 6, k, 4);
                        p(w, COBBLE, 0, 4, k, 6);
                        p(w, COBBLE, 0, 6, k, 6);
                    }
                    p(w, TORCH, 0, 5, 3, 5);
                    for k in 2..=8 {
                        p(w, PLANKS, 0, 2, 3, k);
                        p(w, PLANKS, 0, 3, 3, k);
                        if k <= 3 || k >= 7 {
                            p(w, PLANKS, 0, 4, 3, k);
                            p(w, PLANKS, 0, 5, 3, k);
                            p(w, PLANKS, 0, 6, 3, k);
                        }
                        p(w, PLANKS, 0, 7, 3, k);
                        p(w, PLANKS, 0, 8, 3, k);
                    }
                    let m = f.rot_meta(LADDER, 4);
                    p(w, LADDER, m, 9, 1, 3);
                    p(w, LADDER, m, 9, 2, 3);
                    p(w, LADDER, m, 9, 3, 3);
                    let rolls = 1 + w.terrain.rng.next_int_bound(4);
                    f.chest(w, clip, 3, 4, 8, &ROOM_LOOT, rolls);
                }
                _ => {}
            }
        }
        Kind::StairsStraight { door: d } => {
            f.fill_stone(w, clip, 0, 0, 0, 4, 10, 7, true);
            door(w, &f, clip, *d, 1, 7, 0);
            door(w, &f, clip, Door::Open, 1, 1, 7);
            let m = f.rot_meta(STAIRS_COBBLE, 2);
            for k in 0..6 {
                p(w, STAIRS_COBBLE, m, 1, 6 - k, 1 + k);
                p(w, STAIRS_COBBLE, m, 2, 6 - k, 1 + k);
                p(w, STAIRS_COBBLE, m, 3, 6 - k, 1 + k);
                if k < 5 {
                    p(w, STONE_BRICK, 0, 1, 5 - k, 1 + k);
                    p(w, STONE_BRICK, 0, 2, 5 - k, 1 + k);
                    p(w, STONE_BRICK, 0, 3, 5 - k, 1 + k);
                }
            }
        }
        Kind::Crossing { door: d, exits } => {
            f.fill_stone(w, clip, 0, 0, 0, 9, 8, 10, true);
            door(w, &f, clip, *d, 4, 3, 0);
            if exits[0] {
                f.fill(w, clip, 0, 3, 1, 0, 5, 3, 0, 0, false);
            }
            if exits[2] {
                f.fill(w, clip, 9, 3, 1, 9, 5, 3, 0, 0, false);
            }
            if exits[1] {
                f.fill(w, clip, 0, 5, 7, 0, 7, 9, 0, 0, false);
            }
            if exits[3] {
                f.fill(w, clip, 9, 5, 7, 9, 7, 9, 0, 0, false);
            }
            f.fill(w, clip, 5, 1, 10, 7, 3, 10, 0, 0, false);
            f.fill_stone(w, clip, 1, 2, 1, 8, 2, 6, false);
            f.fill_stone(w, clip, 4, 1, 5, 4, 4, 9, false);
            f.fill_stone(w, clip, 8, 1, 5, 8, 4, 9, false);
            f.fill_stone(w, clip, 1, 4, 7, 3, 4, 9, false);
            f.fill_stone(w, clip, 1, 3, 5, 3, 3, 6, false);
            f.fill(w, clip, 1, 3, 4, 3, 3, 4, SLAB, SLAB, false);
            f.fill(w, clip, 1, 4, 6, 3, 4, 6, SLAB, SLAB, false);
            f.fill_stone(w, clip, 5, 1, 7, 7, 1, 8, false);
            f.fill(w, clip, 5, 1, 9, 7, 1, 9, SLAB, SLAB, false);
            f.fill(w, clip, 5, 2, 7, 7, 2, 7, SLAB, SLAB, false);
            f.fill(w, clip, 4, 5, 7, 4, 5, 9, SLAB, SLAB, false);
            f.fill(w, clip, 8, 5, 7, 8, 5, 9, SLAB, SLAB, false);
            f.fill(w, clip, 5, 5, 7, 7, 5, 9, DOUBLE_SLAB, DOUBLE_SLAB, false);
            p(w, TORCH, 0, 6, 5, 6);
        }
        Kind::ChestCorridor { door: d, chest_done } => {
            f.fill_stone(w, clip, 0, 0, 0, 4, 4, 6, true);
            door(w, &f, clip, *d, 1, 1, 0);
            door(w, &f, clip, Door::Open, 1, 1, 6);
            f.fill(w, clip, 3, 1, 2, 3, 1, 4, STONE_BRICK, STONE_BRICK, false);
            p(w, SLAB, 5, 3, 1, 1);
            p(w, SLAB, 5, 3, 1, 5);
            p(w, SLAB, 5, 3, 2, 2);
            p(w, SLAB, 5, 3, 2, 4);
            for k in 2..=4 {
                p(w, SLAB, 5, 2, 1, k);
            }
            if !*chest_done {
                let (y, x, z) = (f.wy(2), f.wx(3, 3), f.wz(3, 3));
                if clip.contains(x, y, z) {
                    *chest_done = true;
                    let rolls = 2 + w.terrain.rng.next_int_bound(2);
                    f.chest(w, clip, 3, 2, 3, &CORRIDOR_LOOT, rolls);
                }
            }
        }
        Kind::Library { door: d, tall } => {
            let tall = *tall;
            let top = if tall { 11 } else { 6 };
            f.fill_stone(w, clip, 0, 0, 0, 13, top - 1, 14, true);
            door(w, &f, clip, *d, 4, 1, 0);
            f.random_fill(w, clip, 0.07, 2, 1, 1, 11, 4, 13, WEB, WEB, false);
            for k in 1..=13 {
                if (k - 1) % 4 == 0 {
                    f.fill(w, clip, 1, 1, k, 1, 4, k, PLANKS, PLANKS, false);
                    f.fill(w, clip, 12, 1, k, 12, 4, k, PLANKS, PLANKS, false);
                    p(w, TORCH, 0, 2, 3, k);
                    p(w, TORCH, 0, 11, 3, k);
                    if tall {
                        f.fill(w, clip, 1, 6, k, 1, 9, k, PLANKS, PLANKS, false);
                        f.fill(w, clip, 12, 6, k, 12, 9, k, PLANKS, PLANKS, false);
                    }
                } else {
                    f.fill(w, clip, 1, 1, k, 1, 4, k, BOOKSHELF, BOOKSHELF, false);
                    f.fill(w, clip, 12, 1, k, 12, 4, k, BOOKSHELF, BOOKSHELF, false);
                    if tall {
                        f.fill(w, clip, 1, 6, k, 1, 9, k, BOOKSHELF, BOOKSHELF, false);
                        f.fill(w, clip, 12, 6, k, 12, 9, k, BOOKSHELF, BOOKSHELF, false);
                    }
                }
            }
            let mut k = 3;
            while k < 12 {
                f.fill(w, clip, 3, 1, k, 4, 3, k, BOOKSHELF, BOOKSHELF, false);
                f.fill(w, clip, 6, 1, k, 7, 3, k, BOOKSHELF, BOOKSHELF, false);
                f.fill(w, clip, 9, 1, k, 10, 3, k, BOOKSHELF, BOOKSHELF, false);
                k += 2;
            }
            if tall {
                f.fill(w, clip, 1, 5, 1, 3, 5, 13, PLANKS, PLANKS, false);
                f.fill(w, clip, 10, 5, 1, 12, 5, 13, PLANKS, PLANKS, false);
                f.fill(w, clip, 4, 5, 1, 9, 5, 2, PLANKS, PLANKS, false);
                f.fill(w, clip, 4, 5, 12, 9, 5, 13, PLANKS, PLANKS, false);
                p(w, PLANKS, 0, 9, 5, 11);
                p(w, PLANKS, 0, 8, 5, 11);
                p(w, PLANKS, 0, 9, 5, 10);
                f.fill(w, clip, 3, 6, 2, 3, 6, 12, FENCE, FENCE, false);
                f.fill(w, clip, 10, 6, 2, 10, 6, 10, FENCE, FENCE, false);
                f.fill(w, clip, 4, 6, 2, 9, 6, 2, FENCE, FENCE, false);
                f.fill(w, clip, 4, 6, 12, 8, 6, 12, FENCE, FENCE, false);
                p(w, FENCE, 0, 9, 6, 11);
                p(w, FENCE, 0, 8, 6, 11);
                p(w, FENCE, 0, 9, 6, 10);
                let m = f.rot_meta(LADDER, 3);
                for y in 1..=7 {
                    p(w, LADDER, m, 10, y, 13);
                }
                let (cx, cz) = (7, 7);
                for &(id, x, y, z) in &[
                    (FENCE, cx - 1, 9, cz),
                    (FENCE, cx, 9, cz),
                    (FENCE, cx - 1, 8, cz),
                    (FENCE, cx, 8, cz),
                    (FENCE, cx - 1, 7, cz),
                    (FENCE, cx, 7, cz),
                    (FENCE, cx - 2, 7, cz),
                    (FENCE, cx + 1, 7, cz),
                    (FENCE, cx - 1, 7, cz - 1),
                    (FENCE, cx - 1, 7, cz + 1),
                    (FENCE, cx, 7, cz - 1),
                    (FENCE, cx, 7, cz + 1),
                    (TORCH, cx - 2, 8, cz),
                    (TORCH, cx + 1, 8, cz),
                    (TORCH, cx - 1, 8, cz - 1),
                    (TORCH, cx - 1, 8, cz + 1),
                    (TORCH, cx, 8, cz - 1),
                    (TORCH, cx, 8, cz + 1),
                ] {
                    p(w, id, 0, x, y, z);
                }
            }
            let rolls = 1 + w.terrain.rng.next_int_bound(4);
            f.chest(w, clip, 3, 3, 5, &LIBRARY_LOOT, rolls);
            if tall {
                p(w, 0, 0, 12, 9, 1);
                let rolls = 1 + w.terrain.rng.next_int_bound(4);
                f.chest(w, clip, 12, 8, 1, &LIBRARY_LOOT, rolls);
            }
        }
        Kind::PortalRoom { spawner_done } => {
            f.fill_stone(w, clip, 0, 0, 0, 10, 7, 15, false);
            door(w, &f, clip, Door::Grates, 4, 1, 0);
            let h = 6;
            f.fill_stone(w, clip, 1, h, 1, 1, h, 14, false);
            f.fill_stone(w, clip, 9, h, 1, 9, h, 14, false);
            f.fill_stone(w, clip, 2, h, 1, 8, h, 2, false);
            f.fill_stone(w, clip, 2, h, 14, 8, h, 14, false);
            f.fill_stone(w, clip, 1, 1, 1, 2, 1, 4, false);
            f.fill_stone(w, clip, 8, 1, 1, 9, 1, 4, false);
            f.fill(w, clip, 1, 1, 1, 1, 1, 3, LAVA, LAVA, false);
            f.fill(w, clip, 9, 1, 1, 9, 1, 3, LAVA, LAVA, false);
            f.fill_stone(w, clip, 3, 1, 8, 7, 1, 12, false);
            f.fill(w, clip, 4, 1, 9, 6, 1, 11, LAVA, LAVA, false);
            let mut k = 3;
            while k < 14 {
                f.fill(w, clip, 0, 3, k, 0, 4, k, IRON_BARS, IRON_BARS, false);
                f.fill(w, clip, 10, 3, k, 10, 4, k, IRON_BARS, IRON_BARS, false);
                k += 2;
            }
            let mut k = 2;
            while k < 9 {
                f.fill(w, clip, k, 3, 15, k, 4, 15, IRON_BARS, IRON_BARS, false);
                k += 2;
            }
            let m = f.rot_meta(STAIRS_BRICK, 3);
            f.fill_stone(w, clip, 4, 1, 5, 6, 1, 7, false);
            f.fill_stone(w, clip, 4, 2, 6, 6, 2, 7, false);
            f.fill_stone(w, clip, 4, 3, 7, 6, 3, 7, false);
            for x in 4..=6 {
                p(w, STAIRS_BRICK, m, x, 1, 4);
                p(w, STAIRS_BRICK, m, x, 2, 5);
                p(w, STAIRS_BRICK, m, x, 3, 6);
            }
            let (mut a, mut b, mut c, mut d) = (2u8, 0u8, 3u8, 1u8);
            match f.orient {
                0 => {
                    a = 0;
                    b = 2;
                }
                1 => {
                    a = 1;
                    b = 3;
                    c = 0;
                    d = 2;
                }
                3 => {
                    a = 3;
                    b = 1;
                    c = 0;
                    d = 2;
                }
                _ => {}
            }
            let eye = |w: &mut World| if w.terrain.rng.next_float() > 0.9 { 4u8 } else { 0 };
            for &(base, x, z) in &[(a, 4, 8), (a, 5, 8), (a, 6, 8), (b, 4, 12), (b, 5, 12), (b, 6, 12), (c, 3, 9), (c, 3, 10), (c, 3, 11), (d, 7, 9), (d, 7, 10), (d, 7, 11)] {
                let meta = base + eye(w);
                p(w, END_FRAME, meta, x, 3, z);
            }
            if !*spawner_done {
                let (y, x, z) = (f.wy(3), f.wx(5, 6), f.wz(5, 6));
                if clip.contains(x, y, z) {
                    *spawner_done = true;
                    // `ze.a("Silverfish")`: o tipo do monstro do gerador ainda não é guardado
                    w.set_block_notify(x, y, z, SPAWNER);
                }
            }
        }
        Kind::Filler { steps } => {
            for z in 0..*steps {
                for x in 0..5 {
                    p(w, STONE_BRICK, 0, x, 0, z);
                }
                for y in 1..=3 {
                    p(w, STONE_BRICK, 0, 0, y, z);
                    p(w, 0, 0, 1, y, z);
                    p(w, 0, 0, 2, y, z);
                    p(w, 0, 0, 3, y, z);
                    p(w, STONE_BRICK, 0, 4, y, z);
                }
                for x in 0..5 {
                    p(w, STONE_BRICK, 0, x, 4, z);
                }
            }
        }
    }
    true
}

/// `dc`: os inícios conhecidos e as 3 posições sorteadas uma vez por mundo (`dc.g`, `dc.f`).
#[derive(Default)]
pub struct Strongholds {
    pub map: StructureMap<Start>,
    pub spots: Option<[(i32, i32); 3]>,
}

/// `dc.e`: deserto, floresta, montanhas, pântano, taiga, planície de gelo, montanhas de gelo.
const BIOMES: [i32; 7] = [2, 4, 3, 6, 5, 12, 13];

impl Strongholds {
    /// `dc.a(x, z)`: na primeira consulta sorteia o anel (ângulo, distância de 40 a 72 chunks) e ajusta cada posição para um
    /// bioma permitido num raio de 112 blocos.
    fn is_spot(spots: &mut Option<[(i32, i32); 3]>, terrain: &Terrain, seed: i64, rng: &mut JavaRandom, x: i32, z: i32) -> bool {
        if spots.is_none() {
            rng.set_seed(seed);
            let mut angle = rng.next_double() * std::f64::consts::PI * 2.0;
            let mut out = [(0, 0); 3];
            for spot in out.iter_mut() {
                let dist = (1.25 + rng.next_double()) * 32.0;
                let mut cx = java_round(angle.cos() * dist);
                let mut cz = java_round(angle.sin() * dist);
                if let Some((bx, bz)) = terrain.find_biome((cx << 4) + 8, (cz << 4) + 8, 112, &BIOMES, rng) {
                    cx = bx >> 4;
                    cz = bz >> 4;
                }
                *spot = (cx, cz);
                angle += std::f64::consts::PI * 2.0 / 3.0;
            }
            *spots = Some(out);
        }
        spots.unwrap().iter().any(|&(sx, sz)| sx == x && sz == z)
    }

    /// Registra os inícios em volta do chunk gerado (`d.a(this, ry, cx, cz, byte[])` no `xj.b`).
    pub fn register(&mut self, seed: i64, cx: i32, cz: i32, terrain: &Terrain) {
        let spots = &mut self.spots;
        self.map.register_with(seed, cx, cz, |rng, x, z| Self::is_spot(spots, terrain, seed, rng, x, z), Start::new);
    }
}

/// `Math.round(double)` → int (`(int) Math.floor(v + 0.5)`, com o corte do `long` para `int` do `(int)` do original).
fn java_round(v: f64) -> i32 {
    (v + 0.5).floor() as i64 as i32
}
