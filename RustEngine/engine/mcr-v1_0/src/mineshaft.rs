//! Minas abandonadas do 1.0: porte fiel de `kd` (MapGenMineshaft), `ns` (início), `aez` (fábrica de peças e saque), `uk` (sala),
//! `aba` (corredor), `id` (cruzamento) e `ra` (escada).
//!
//! Duas fases, como no original:
//! - ao GERAR um chunk (`xj.b` → `hl.a(ej, ry, x, z, byte[])`), cada chunk num raio de 8 sorteia, com o `Random` próprio do
//!   gerador (`bz.b`), se começa uma mina; o início monta todas as peças de uma vez (só caixas, nenhum bloco);
//! - ao POPULAR um chunk (`xj.a(ej, x, z)` → `hl.a(ry, Random, x, z)`), cada mina que toca o quadrado 16×16 da população constrói
//!   ali as peças que caem nele, com o `Random` da população (`xj.n`).
use mcr_core::jrandom::JavaRandom;

use crate::{
    structure::{opaque_cube, sink, BBox, Frame, Loot, StructureMap, StructureStart},
    world::World,
};

const DIRT: u8 = 3;
const PLANKS: u8 = 5;
const WEB: u8 = 30;
const TORCH: u8 = 50;
const SPAWNER: u8 = 52;
const RAIL: u8 = 66;
const FENCE: u8 = 85;

/// `aez.a`: o saque dos baús da mina (item, dano, mínimo, máximo, peso).
pub const LOOT: [Loot; 11] = [
    Loot { id: 265, damage: 0, min: 1, max: 5, weight: 10 },
    Loot { id: 266, damage: 0, min: 1, max: 3, weight: 5 },
    Loot { id: 331, damage: 0, min: 4, max: 9, weight: 5 },
    Loot { id: 351, damage: 4, min: 4, max: 9, weight: 5 },
    Loot { id: 264, damage: 0, min: 1, max: 2, weight: 3 },
    Loot { id: 263, damage: 0, min: 3, max: 8, weight: 10 },
    Loot { id: 297, damage: 0, min: 1, max: 3, weight: 15 },
    Loot { id: 257, damage: 0, min: 1, max: 1, weight: 1 },
    Loot { id: 66, damage: 0, min: 4, max: 8, weight: 1 },
    Loot { id: 362, damage: 0, min: 2, max: 4, weight: 10 },
    Loot { id: 361, damage: 0, min: 2, max: 4, weight: 10 },
];

#[derive(Clone, Debug, PartialEq)]
pub enum Kind {
    /// `uk`: sala com chão de terra; `exits` são as aberturas (as caixas NÃO acompanham o deslocamento vertical do início,
    /// como no original).
    Room { exits: Vec<BBox> },
    /// `aba`: `rails` (`a`), `spiders` (`b`, teias e gerador de aranha da caverna), `spawner_done` (`c`) e `sections` (`d`).
    Corridor { rails: bool, spiders: bool, spawner_done: bool, sections: i32 },
    /// `id`: `dir` (`a`) e dois andares (`b`).
    Crossing { dir: i32, tall: bool },
    /// `ra`
    Stairs,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Piece {
    pub frame: Frame,
    /// `nk.g`
    pub depth: i32,
    pub kind: Kind,
}

/// `oa`/`ns`: uma mina inteira.
#[derive(Clone, Debug)]
pub struct Start {
    pub bb: BBox,
    pub pieces: Vec<Piece>,
}

/// `nk.a(List, nl)`: a primeira peça que toca a caixa.
fn find_intersecting(pieces: &[Piece], bb: &BBox) -> bool {
    pieces.iter().any(|p| p.frame.bb.intersects(bb))
}

/// `id.a(List, Random, x, y, z, dir)`
fn crossing_box(pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32) -> Option<BBox> {
    let mut b = BBox::new(x, y, z, x, y + 2, z);
    if rng.next_int_bound(4) == 0 {
        b.y1 += 4;
    }
    match dir {
        0 => {
            b.x0 = x - 1;
            b.x1 = x + 3;
            b.z1 = z + 4;
        }
        1 => {
            b.x0 = x - 4;
            b.z0 = z - 1;
            b.z1 = z + 3;
        }
        2 => {
            b.x0 = x - 1;
            b.x1 = x + 3;
            b.z0 = z - 4;
        }
        3 => {
            b.x1 = x + 4;
            b.z0 = z - 1;
            b.z1 = z + 3;
        }
        _ => {}
    }
    (!find_intersecting(pieces, &b)).then_some(b)
}

/// `ra.a(List, Random, x, y, z, dir)`
fn stairs_box(pieces: &[Piece], x: i32, y: i32, z: i32, dir: i32) -> Option<BBox> {
    let mut b = BBox::new(x, y - 5, z, x, y + 2, z);
    match dir {
        0 => {
            b.x1 = x + 2;
            b.z1 = z + 8;
        }
        1 => {
            b.x0 = x - 8;
            b.z1 = z + 2;
        }
        2 => {
            b.x1 = x + 2;
            b.z0 = z - 8;
        }
        3 => {
            b.x1 = x + 8;
            b.z1 = z + 2;
        }
        _ => {}
    }
    (!find_intersecting(pieces, &b)).then_some(b)
}

/// `aba.a(List, Random, x, y, z, dir)`: tenta 4, 3 e 2 seções (sorteia de 2 a 4) até caber.
fn corridor_box(pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32) -> Option<BBox> {
    let mut b = BBox::new(x, y, z, x, y + 2, z);
    let mut n = rng.next_int_bound(3) + 2;
    while n > 0 {
        let len = n * 5;
        match dir {
            0 => {
                b.x1 = x + 2;
                b.z1 = z + (len - 1);
            }
            1 => {
                b.x0 = x - (len - 1);
                b.z1 = z + 2;
            }
            2 => {
                b.x1 = x + 2;
                b.z0 = z - (len - 1);
            }
            3 => {
                b.x1 = x + (len - 1);
                b.z1 = z + 2;
            }
            _ => {}
        }
        if !find_intersecting(pieces, &b) {
            break;
        }
        n -= 1;
    }
    (n > 0).then_some(b)
}

/// `aez.a(List, Random, x, y, z, dir, profundidade)`: sorteia o tipo da próxima peça (20% cruzamento, 10% escada, 70% corredor).
fn pick(pieces: &[Piece], rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<Piece> {
    let roll = rng.next_int_bound(100);
    if roll >= 80 {
        let bb = crossing_box(pieces, rng, x, y, z, dir)?;
        // `id(int, Random, nl, int)`: a orientação `f` fica -1 (coordenadas do mundo)
        Some(Piece { frame: Frame { bb, orient: -1 }, depth, kind: Kind::Crossing { dir, tall: bb.size_y() > 3 } })
    } else if roll >= 70 {
        let bb = stairs_box(pieces, x, y, z, dir)?;
        Some(Piece { frame: Frame { bb, orient: dir }, depth, kind: Kind::Stairs })
    } else {
        let bb = corridor_box(pieces, rng, x, y, z, dir)?;
        let rails = rng.next_int_bound(3) == 0;
        let spiders = !rails && rng.next_int_bound(23) == 0;
        let sections = if dir != 2 && dir != 0 { bb.size_x() / 5 } else { bb.size_z() / 5 };
        Some(Piece { frame: Frame { bb, orient: dir }, depth, kind: Kind::Corridor { rails, spiders, spawner_done: false, sections } })
    }
}

/// `aez.b(nk, List, Random, x, y, z, dir, profundidade)` (chamado como `aez.a`): até 8 de profundidade e 80 blocos da sala;
/// a peça nova entra na lista e já monta as suas (recursão). Devolve o índice da peça.
#[allow(clippy::too_many_arguments)]
fn next(start: &BBox, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, x: i32, y: i32, z: i32, dir: i32, depth: i32) -> Option<usize> {
    if depth > 8 {
        return None;
    }
    if (x - start.x0).abs() <= 80 && (z - start.z0).abs() <= 80 {
        let piece = pick(pieces, rng, x, y, z, dir, depth + 1)?;
        pieces.push(piece);
        let i = pieces.len() - 1;
        build(start, pieces, rng, i);
        Some(i)
    } else {
        None
    }
}

/// `nk.a(nk, List, Random)` de cada peça: as peças que saem dela.
fn build(start: &BBox, pieces: &mut Vec<Piece>, rng: &mut JavaRandom, i: usize) {
    let (bb, depth, orient) = (pieces[i].frame.bb, pieces[i].depth, pieces[i].frame.orient);
    match pieces[i].kind.clone() {
        Kind::Room { .. } => {
            let mut room_h = bb.size_y() - 3 - 1;
            if room_h <= 0 {
                room_h = 1;
            }
            let mut exits = Vec::new();
            // lado z0 (dir 2), lado z1 (dir 0), lado x0 (dir 1), lado x1 (dir 3)
            for side in 0..4 {
                let along = if side < 2 { bb.size_x() } else { bb.size_z() };
                let mut k = 0;
                while k < along {
                    k += rng.next_int_bound(along);
                    if k + 3 > along {
                        break;
                    }
                    let y = bb.y0 + rng.next_int_bound(room_h) + 1;
                    let child = match side {
                        0 => next(start, pieces, rng, bb.x0 + k, y, bb.z0 - 1, 2, depth),
                        1 => next(start, pieces, rng, bb.x0 + k, y, bb.z1 + 1, 0, depth),
                        2 => next(start, pieces, rng, bb.x0 - 1, y, bb.z0 + k, 1, depth),
                        _ => next(start, pieces, rng, bb.x1 + 1, y, bb.z0 + k, 3, depth),
                    };
                    if let Some(c) = child {
                        let cb = pieces[c].frame.bb;
                        exits.push(match side {
                            0 => BBox::new(cb.x0, cb.y0, bb.z0, cb.x1, cb.y1, bb.z0 + 1),
                            1 => BBox::new(cb.x0, cb.y0, bb.z1 - 1, cb.x1, cb.y1, bb.z1),
                            2 => BBox::new(bb.x0, cb.y0, cb.z0, bb.x0 + 1, cb.y1, cb.z1),
                            _ => BBox::new(bb.x1 - 1, cb.y0, cb.z0, bb.x1, cb.y1, cb.z1),
                        });
                    }
                    k += 4;
                }
            }
            if let Kind::Room { exits: e } = &mut pieces[i].kind {
                e.extend(exits);
            }
        }
        Kind::Corridor { .. } => {
            let r = rng.next_int_bound(4);
            let ry = |rng: &mut JavaRandom| bb.y0 - 1 + rng.next_int_bound(3);
            match orient {
                0 => {
                    if r <= 1 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0, y, bb.z1 + 1, orient, depth);
                    } else if r == 2 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0 - 1, y, bb.z1 - 3, 1, depth);
                    } else {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x1 + 1, y, bb.z1 - 3, 3, depth);
                    }
                }
                1 => {
                    if r <= 1 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0 - 1, y, bb.z0, orient, depth);
                    } else if r == 2 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0, y, bb.z0 - 1, 2, depth);
                    } else {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0, y, bb.z1 + 1, 0, depth);
                    }
                }
                2 => {
                    if r <= 1 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0, y, bb.z0 - 1, orient, depth);
                    } else if r == 2 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x0 - 1, y, bb.z0, 1, depth);
                    } else {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x1 + 1, y, bb.z0, 3, depth);
                    }
                }
                3 => {
                    if r <= 1 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x1 + 1, y, bb.z0, orient, depth);
                    } else if r == 2 {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x1 - 3, y, bb.z0 - 1, 2, depth);
                    } else {
                        let y = ry(rng);
                        next(start, pieces, rng, bb.x1 - 3, y, bb.z1 + 1, 0, depth);
                    }
                }
                _ => {}
            }
            if depth < 8 {
                if orient != 2 && orient != 0 {
                    let mut x = bb.x0 + 3;
                    while x + 3 <= bb.x1 {
                        let s = rng.next_int_bound(5);
                        if s == 0 {
                            next(start, pieces, rng, x, bb.y0, bb.z0 - 1, 2, depth + 1);
                        } else if s == 1 {
                            next(start, pieces, rng, x, bb.y0, bb.z1 + 1, 0, depth + 1);
                        }
                        x += 5;
                    }
                } else {
                    let mut z = bb.z0 + 3;
                    while z + 3 <= bb.z1 {
                        let s = rng.next_int_bound(5);
                        if s == 0 {
                            next(start, pieces, rng, bb.x0 - 1, bb.y0, z, 1, depth + 1);
                        } else if s == 1 {
                            next(start, pieces, rng, bb.x1 + 1, bb.y0, z, 3, depth + 1);
                        }
                        z += 5;
                    }
                }
            }
        }
        Kind::Crossing { dir, tall } => {
            let (x0, y0, z0, x1, z1) = (bb.x0, bb.y0, bb.z0, bb.x1, bb.z1);
            match dir {
                0 => {
                    next(start, pieces, rng, x0 + 1, y0, z1 + 1, 0, depth);
                    next(start, pieces, rng, x0 - 1, y0, z0 + 1, 1, depth);
                    next(start, pieces, rng, x1 + 1, y0, z0 + 1, 3, depth);
                }
                1 => {
                    next(start, pieces, rng, x0 + 1, y0, z0 - 1, 2, depth);
                    next(start, pieces, rng, x0 + 1, y0, z1 + 1, 0, depth);
                    next(start, pieces, rng, x0 - 1, y0, z0 + 1, 1, depth);
                }
                2 => {
                    next(start, pieces, rng, x0 + 1, y0, z0 - 1, 2, depth);
                    next(start, pieces, rng, x0 - 1, y0, z0 + 1, 1, depth);
                    next(start, pieces, rng, x1 + 1, y0, z0 + 1, 3, depth);
                }
                3 => {
                    next(start, pieces, rng, x0 + 1, y0, z0 - 1, 2, depth);
                    next(start, pieces, rng, x0 + 1, y0, z1 + 1, 0, depth);
                    next(start, pieces, rng, x1 + 1, y0, z0 + 1, 3, depth);
                }
                _ => {}
            }
            if tall {
                if rng.next_bool() {
                    next(start, pieces, rng, x0 + 1, y0 + 3 + 1, z0 - 1, 2, depth);
                }
                if rng.next_bool() {
                    next(start, pieces, rng, x0 - 1, y0 + 3 + 1, z0 + 1, 1, depth);
                }
                if rng.next_bool() {
                    next(start, pieces, rng, x1 + 1, y0 + 3 + 1, z0 + 1, 3, depth);
                }
                if rng.next_bool() {
                    next(start, pieces, rng, x0 + 1, y0 + 3 + 1, z1 + 1, 0, depth);
                }
            }
        }
        Kind::Stairs => match orient {
            0 => {
                next(start, pieces, rng, bb.x0, bb.y0, bb.z1 + 1, 0, depth);
            }
            1 => {
                next(start, pieces, rng, bb.x0 - 1, bb.y0, bb.z0, 1, depth);
            }
            2 => {
                next(start, pieces, rng, bb.x0, bb.y0, bb.z0 - 1, 2, depth);
            }
            3 => {
                next(start, pieces, rng, bb.x1 + 1, bb.y0, bb.z0, 3, depth);
            }
            _ => {}
        },
    }
}

impl Start {
    /// `ns(ry, Random, cx, cz)`: a sala em `(cx·16 + 2, 50, cz·16 + 2)`, as peças em volta, e o conjunto descido para baixo do
    /// nível do mar (`oa.a(ry, Random, 10)`).
    pub fn new(rng: &mut JavaRandom, cx: i32, cz: i32) -> Self {
        let (x, z) = ((cx << 4) + 2, (cz << 4) + 2);
        let x1 = x + 7 + rng.next_int_bound(6);
        let y1 = 54 + rng.next_int_bound(6);
        let z1 = z + 7 + rng.next_int_bound(6);
        let room = BBox::new(x, 50, z, x1, y1, z1);
        let mut pieces = vec![Piece { frame: Frame { bb: room, orient: -1 }, depth: 0, kind: Kind::Room { exits: Vec::new() } }];
        build(&room, &mut pieces, rng, 0);
        // `oa.c()`
        let mut bb = BBox::empty();
        for p in &pieces {
            bb.expand(&p.frame.bb);
        }
        // `oa.a(ry, Random, 10)`
        let dy = sink(rng, &mut bb, 10);
        for p in &mut pieces {
            p.frame.bb.offset(0, dy, 0);
        }
        Self { bb, pieces }
    }

    /// `oa.a(ry, Random, nl)`: constrói as peças que tocam o recorte; a que encontra líquido sai da lista de vez.
    fn place_in(&mut self, w: &mut World, clip: &BBox) {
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

/// `nk.a(ry, Random, nl)` de cada peça.
fn place_piece(w: &mut World, p: &mut Piece, clip: &BBox) -> bool {
    let f = p.frame;
    if f.liquid_around(w, clip) {
        return false;
    }
    let b = f.bb;
    match &mut p.kind {
        Kind::Room { exits } => {
            f.fill(w, clip, b.x0, b.y0, b.z0, b.x1, b.y0, b.z1, DIRT, 0, true);
            f.fill(w, clip, b.x0, b.y0 + 1, b.z0, b.x1, (b.y0 + 3).min(b.y1), b.z1, 0, 0, false);
            for e in exits.iter() {
                f.fill(w, clip, e.x0, e.y1 - 2, e.z0, e.x1, e.y1, e.z1, 0, 0, false);
            }
            f.ellipsoid(w, clip, b.x0, b.y0 + 4, b.z0, b.x1, b.y1, b.z1, 0, false);
        }
        Kind::Corridor { rails, spiders, spawner_done, sections } => {
            let len = *sections * 5 - 1;
            f.fill(w, clip, 0, 0, 0, 2, 1, len, 0, 0, false);
            f.random_fill(w, clip, 0.8, 0, 2, 0, 2, 2, len, 0, 0, false);
            if *spiders {
                f.random_fill(w, clip, 0.6, 0, 0, 0, 2, 1, len, WEB, 0, false);
            }
            for s in 0..*sections {
                let z = 2 + s * 5;
                f.fill(w, clip, 0, 0, z, 0, 1, z, FENCE, 0, false);
                f.fill(w, clip, 2, 0, z, 2, 1, z, FENCE, 0, false);
                if w.terrain.rng.next_int_bound(4) != 0 {
                    f.fill(w, clip, 0, 2, z, 2, 2, z, PLANKS, 0, false);
                } else {
                    f.fill(w, clip, 0, 2, z, 0, 2, z, PLANKS, 0, false);
                    f.fill(w, clip, 2, 2, z, 2, 2, z, PLANKS, 0, false);
                }
                f.random_place(w, clip, 0.1, 0, 2, z - 1, WEB, 0);
                f.random_place(w, clip, 0.1, 2, 2, z - 1, WEB, 0);
                f.random_place(w, clip, 0.1, 0, 2, z + 1, WEB, 0);
                f.random_place(w, clip, 0.1, 2, 2, z + 1, WEB, 0);
                f.random_place(w, clip, 0.05, 0, 2, z - 2, WEB, 0);
                f.random_place(w, clip, 0.05, 2, 2, z - 2, WEB, 0);
                f.random_place(w, clip, 0.05, 0, 2, z + 2, WEB, 0);
                f.random_place(w, clip, 0.05, 2, 2, z + 2, WEB, 0);
                f.random_place(w, clip, 0.05, 1, 2, z - 1, TORCH, 0);
                f.random_place(w, clip, 0.05, 1, 2, z + 1, TORCH, 0);
                if w.terrain.rng.next_int_bound(100) == 0 {
                    let rolls = 3 + w.terrain.rng.next_int_bound(4);
                    f.chest(w, clip, 2, 0, z - 1, &LOOT, rolls);
                }
                if w.terrain.rng.next_int_bound(100) == 0 {
                    let rolls = 3 + w.terrain.rng.next_int_bound(4);
                    f.chest(w, clip, 0, 0, z + 1, &LOOT, rolls);
                }
                if *spiders && !*spawner_done {
                    let y = f.wy(0);
                    let lz = z - 1 + w.terrain.rng.next_int_bound(3);
                    let x = f.wx(1, lz);
                    let wz = f.wz(1, lz);
                    if clip.contains(x, y, wz) {
                        *spawner_done = true;
                        // `ze.a("CaveSpider")`: o tipo do monstro do gerador ainda não é guardado
                        w.set_block_notify(x, y, wz, SPAWNER);
                    }
                }
            }
            if *rails {
                for z in 0..=len {
                    let below = f.get(w, 1, -1, z, clip);
                    if below > 0 && opaque_cube(below) {
                        let meta = f.rot_meta(RAIL, 0);
                        f.random_place(w, clip, 0.7, 1, 0, z, RAIL, meta);
                    }
                }
            }
        }
        Kind::Crossing { tall, .. } => {
            if *tall {
                f.fill(w, clip, b.x0 + 1, b.y0, b.z0, b.x1 - 1, b.y0 + 3 - 1, b.z1, 0, 0, false);
                f.fill(w, clip, b.x0, b.y0, b.z0 + 1, b.x1, b.y0 + 3 - 1, b.z1 - 1, 0, 0, false);
                f.fill(w, clip, b.x0 + 1, b.y1 - 2, b.z0, b.x1 - 1, b.y1, b.z1, 0, 0, false);
                f.fill(w, clip, b.x0, b.y1 - 2, b.z0 + 1, b.x1, b.y1, b.z1 - 1, 0, 0, false);
                f.fill(w, clip, b.x0 + 1, b.y0 + 3, b.z0 + 1, b.x1 - 1, b.y0 + 3, b.z1 - 1, 0, 0, false);
            } else {
                f.fill(w, clip, b.x0 + 1, b.y0, b.z0, b.x1 - 1, b.y1, b.z1, 0, 0, false);
                f.fill(w, clip, b.x0, b.y0, b.z0 + 1, b.x1, b.y1, b.z1 - 1, 0, 0, false);
            }
            f.fill(w, clip, b.x0 + 1, b.y0, b.z0 + 1, b.x0 + 1, b.y1, b.z0 + 1, PLANKS, 0, false);
            f.fill(w, clip, b.x0 + 1, b.y0, b.z1 - 1, b.x0 + 1, b.y1, b.z1 - 1, PLANKS, 0, false);
            f.fill(w, clip, b.x1 - 1, b.y0, b.z0 + 1, b.x1 - 1, b.y1, b.z0 + 1, PLANKS, 0, false);
            f.fill(w, clip, b.x1 - 1, b.y0, b.z1 - 1, b.x1 - 1, b.y1, b.z1 - 1, PLANKS, 0, false);
        }
        Kind::Stairs => {
            f.fill(w, clip, 0, 5, 0, 2, 7, 1, 0, 0, false);
            f.fill(w, clip, 0, 0, 7, 2, 2, 8, 0, 0, false);
            for i in 0..5 {
                f.fill(w, clip, 0, 5 - i - if i < 4 { 1 } else { 0 }, 2 + i, 2, 7 - i, 2 + i, 0, 0, false);
            }
        }
    }
    true
}

/// `kd` + `hl`: os inícios de mina conhecidos (`hl.d`) e o `Random` do gerador (`bz.b`).
/// `kd` + `hl`: os inícios de mina conhecidos (`hl.d`) e o `Random` do gerador (`bz.b`).
pub type Mineshafts = StructureMap<Start>;

impl StructureStart for Start {
    fn bb(&self) -> BBox {
        self.bb
    }

    fn place(&mut self, w: &mut World, clip: &BBox) {
        self.place_in(w, clip);
    }
}

impl StructureMap<Start> {
    /// Registra os inícios de mina em volta do chunk gerado. `kd.a(x, z)`: 1 em 100, e mais raro perto da origem (a 80 chunks já
    /// não há desconto); `kd.b` = `ns`.
    pub fn register(&mut self, seed: i64, cx: i32, cz: i32) {
        self.register_with(seed, cx, cz, |rng, x, z| rng.next_int_bound(100) == 0 && rng.next_int_bound(80) < x.abs().max(z.abs()), Start::new);
    }
}
