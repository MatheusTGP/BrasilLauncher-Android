//! Interação do jogador com blocos no 1.0: o raio de seleção (`ry.a(fb, fb, bool, bool)` + `yy.a(ry, x, y, z, fb, fb)`), o progresso de
//! quebra (`yy.a(vi)` e o laço de `dm`, o controlador do modo local) e as regras de colocação (`uw.a`, `ry.a(id, x, y, z, bool, face)`).
//! Não há inventário nem itens ainda: a mão vazia quebra com força 1,0 e o bloco colocado vem de uma barra escolhida pelo chamador.
use crate::{
    block_data::{BOUNDS, BOUNDS_BY_META, COLLISION, HAND_HARVEST, HARDNESS, MATERIAL_I_REPLACEABLE, MATERIAL_B_SOLID, PICKABLE},
    physics::{Aabb, BlockSource},
};

const H: i32 = 128;
const REACH: f64 = 4.0;

#[inline]
fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Hit {
    pub x: i32,
    pub y: i32,
    pub z: i32,
    /// 0 = baixo, 1 = cima, 2 = norte (-z), 3 = sul (+z), 4 = oeste (-x), 5 = leste (+x)
    pub face: u8,
    pub point: [f64; 3],
}

type V = [f64; 3];

/// `fb.a/b/c(fb, plano)`: onde o segmento `a→b` cruza o plano `eixo = valor`, ou None.
fn plane(a: V, b: V, axis: usize, value: f64) -> Option<V> {
    let d = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
    if d[axis] * d[axis] < 1.0E-7f32 as f64 {
        return None;
    }
    let t = (value - a[axis]) / d[axis];
    if t < 0.0 || t > 1.0 {
        return None;
    }
    Some([a[0] + d[0] * t, a[1] + d[1] * t, a[2] + d[2] * t])
}

/// `fb.d(fb)`: distância como `float` (`me.a(double)` devolve `float`).
fn dist(a: V, b: V) -> f32 {
    let (x, y, z) = (b[0] - a[0], b[1] - a[1], b[2] - a[2]);
    (x * x + y * y + z * z).sqrt() as f32
}

/// `yy.a(ry, x, y, z, fb, fb)`: o raio contra a caixa de seleção do bloco.
/// A caixa de seleção do bloco; para os que mudam com o metadado (vinha, porta, neve...) usa a tabela por metadado.
fn bounds_of(id: u8, meta: u8) -> [f64; 6] {
    BOUNDS_BY_META.iter().find(|(i, _)| *i == id).map(|(_, t)| t[(meta & 15) as usize]).unwrap_or(BOUNDS[id as usize])
}

fn trace_block(id: u8, meta: u8, cell: (i32, i32, i32), from: V, to: V) -> Option<Hit> {
    let b = bounds_of(id, meta);
    let f = [from[0] - cell.0 as f64, from[1] - cell.1 as f64, from[2] - cell.2 as f64];
    let t = [to[0] - cell.0 as f64, to[1] - cell.1 as f64, to[2] - cell.2 as f64];
    // (plano, eixo, face, intervalo nos outros dois eixos)
    let candidates = [
        (plane(f, t, 0, b[0]), 4u8),
        (plane(f, t, 0, b[3]), 5),
        (plane(f, t, 1, b[1]), 0),
        (plane(f, t, 1, b[4]), 1),
        (plane(f, t, 2, b[2]), 2),
        (plane(f, t, 2, b[5]), 3),
    ];
    let inside = |p: V, face: u8| -> bool {
        match face {
            4 | 5 => p[1] >= b[1] && p[1] <= b[4] && p[2] >= b[2] && p[2] <= b[5],
            0 | 1 => p[0] >= b[0] && p[0] <= b[3] && p[2] >= b[2] && p[2] <= b[5],
            _ => p[0] >= b[0] && p[0] <= b[3] && p[1] >= b[1] && p[1] <= b[4],
        }
    };
    let mut best: Option<(V, u8)> = None;
    for (p, face) in candidates {
        if let Some(p) = p {
            if inside(p, face) && best.map_or(true, |(bp, _)| dist(f, p) < dist(f, bp)) {
                best = Some((p, face));
            }
        }
    }
    best.map(|(p, face)| Hit { x: cell.0, y: cell.1, z: cell.2, face, point: [p[0] + cell.0 as f64, p[1] + cell.1 as f64, p[2] + cell.2 as f64] })
}

/// `ry.a(fb from, fb to, false, false)`: o primeiro bloco selecionável no caminho (200 passos no máximo).
pub fn raycast(world: &dyn BlockSource, from: V, to: V) -> Option<Hit> {
    if from.iter().any(|v| v.is_nan()) || to.iter().any(|v| v.is_nan()) {
        return None;
    }
    let mut p = from;
    let end = (floor(to[0]), floor(to[1]), floor(to[2]));
    let mut cell = (floor(p[0]), floor(p[1]), floor(p[2]));
    let pickable = |w: &dyn BlockSource, c: (i32, i32, i32)| -> Option<u8> {
        let id = w.block_at(c.0, c.1, c.2);
        (id > 0 && PICKABLE[id as usize]).then_some(id)
    };
    if let Some(id) = pickable(world, cell) {
        if let Some(hit) = trace_block(id, world.meta_at(cell.0, cell.1, cell.2), cell, p, to) {
            return Some(hit);
        }
    }
    for _ in 0..=200 {
        if p.iter().any(|v| v.is_nan()) || cell == end {
            return None;
        }
        let mut use_x = true;
        let mut use_y = true;
        let mut use_z = true;
        let (mut nx, mut ny, mut nz) = (999.0, 999.0, 999.0);
        if end.0 > cell.0 {
            nx = cell.0 as f64 + 1.0;
        } else if end.0 < cell.0 {
            nx = cell.0 as f64 + 0.0;
        } else {
            use_x = false;
        }
        if end.1 > cell.1 {
            ny = cell.1 as f64 + 1.0;
        } else if end.1 < cell.1 {
            ny = cell.1 as f64 + 0.0;
        } else {
            use_y = false;
        }
        if end.2 > cell.2 {
            nz = cell.2 as f64 + 1.0;
        } else if end.2 < cell.2 {
            nz = cell.2 as f64 + 0.0;
        } else {
            use_z = false;
        }
        let (mut tx, mut ty, mut tz) = (999.0, 999.0, 999.0);
        let d = [to[0] - p[0], to[1] - p[1], to[2] - p[2]];
        if use_x {
            tx = (nx - p[0]) / d[0];
        }
        if use_y {
            ty = (ny - p[1]) / d[1];
        }
        if use_z {
            tz = (nz - p[2]) / d[2];
        }
        let face;
        if tx < ty && tx < tz {
            face = if end.0 > cell.0 { 4 } else { 5 };
            p = [nx, p[1] + d[1] * tx, p[2] + d[2] * tx];
        } else if ty < tz {
            face = if end.1 > cell.1 { 0 } else { 1 };
            p = [p[0] + d[0] * ty, ny, p[2] + d[2] * ty];
        } else {
            face = if end.2 > cell.2 { 2 } else { 3 };
            p = [p[0] + d[0] * tz, p[1] + d[1] * tz, nz];
        }
        cell = (floor(p[0]), floor(p[1]), floor(p[2]));
        if face == 5 {
            cell.0 -= 1;
        }
        if face == 1 {
            cell.1 -= 1;
        }
        if face == 3 {
            cell.2 -= 1;
        }
        if let Some(id) = pickable(world, cell) {
            if let Some(hit) = trace_block(id, world.meta_at(cell.0, cell.1, cell.2), cell, p, to) {
                return Some(hit);
            }
        }
    }
    None
}

/// O alcance do modo local (`dm.c()` = 4,0): de `eye` na direção `look` (unitária).
pub fn pick(world: &dyn BlockSource, eye: V, look: V) -> Option<Hit> {
    let to = [eye[0] + look[0] * REACH, eye[1] + look[1] * REACH, eye[2] + look[2] * REACH];
    raycast(world, eye, to)
}

/// `yy.a(vi)`: quanto da quebra um tique soma, com a mão vazia.
/// A ferramenta na mão contra um bloco: `acy.a(dk, yy)` (força) e `dk.b(yy)` (colhe o bloco). A mão nua é `(1,0, falso)`.
#[derive(Clone, Copy, Debug)]
pub struct ToolVs {
    pub strength: f32,
    pub harvests: bool,
}

pub const BARE_HAND: ToolVs = ToolVs { strength: 1.0, harvests: false };

pub fn dig_strength(id: u8, on_ground: bool, head_in_water: bool, tool: ToolVs) -> f32 {
    let hardness = HARDNESS[id as usize];
    if hardness < 0.0 {
        return 0.0;
    }
    if !(HAND_HARVEST[id as usize] || tool.harvests) {
        1.0f32 / hardness / 100.0f32
    } else {
        // `vi.a(yy)`: força da ferramenta (1,0 sem ela); /5 com a cabeça na água; /5 no ar
        let mut s = tool.strength;
        if head_in_water {
            s /= 5.0f32;
        }
        if !on_ground {
            s /= 5.0f32;
        }
        s / hardness / 30.0f32
    }
}

/// O estado de quebra de `dm` (campos `c/d/e` alvo, `f` progresso, `h` contador, `i` espera).
#[derive(Default, Clone, Debug)]
pub struct Mining {
    target: Option<(i32, i32, i32)>,
    pub progress: f32,
    hits: f32,
    delay: i32,
}

impl Mining {
    /// `dm.b()`: soltou o botão.
    pub fn release(&mut self) {
        self.progress = 0.0;
        self.delay = 0;
    }

    /// `dm.b(x, y, z, face)`: o clique. Quebra na hora se a força já passa de 1,0.
    pub fn press(&mut self, world: &dyn BlockSource, cell: (i32, i32, i32), on_ground: bool, head_in_water: bool, tool: &dyn Fn(u8) -> ToolVs) -> bool {
        let id = world.block_at(cell.0, cell.1, cell.2);
        id > 0 && dig_strength(id, on_ground, head_in_water, tool(id)) >= 1.0
    }

    /// `dm.c(x, y, z, face)`: um tique com o botão apertado. Devolve a célula quando o bloco quebra.
    pub fn hold(&mut self, world: &dyn BlockSource, cell: (i32, i32, i32), on_ground: bool, head_in_water: bool, tool: &dyn Fn(u8) -> ToolVs) -> Option<(i32, i32, i32)> {
        if self.delay > 0 {
            self.delay -= 1;
            return None;
        }
        if self.target == Some(cell) {
            let id = world.block_at(cell.0, cell.1, cell.2);
            if id == 0 {
                return None;
            }
            self.progress += dig_strength(id, on_ground, head_in_water, tool(id));
            self.hits += 1.0;
            if self.progress >= 1.0 {
                self.progress = 0.0;
                self.hits = 0.0;
                self.delay = 5;
                return Some(cell);
            }
        } else {
            self.progress = 0.0;
            self.hits = 0.0;
            self.target = Some(cell);
        }
        None
    }
}

/// `uw.a` + `ry.a(id, x, y, z, false, face)`: onde o bloco `id` seria colocado ao clicar a face `hit`, ou None se não pode.
pub fn place_position(world: &dyn BlockSource, player_box: &Aabb, id: u8, hit: &Hit) -> Option<(i32, i32, i32)> {
    let (mut x, mut y, mut z) = (hit.x, hit.y, hit.z);
    let mut face = hit.face;
    let here = world.block_at(x, y, z);
    if here == 78 {
        face = 0; // camada de neve: coloca no mesmo lugar
    } else if here != 106 {
        match face {
            0 => y -= 1,
            1 => y += 1,
            2 => z -= 1,
            3 => z += 1,
            4 => x -= 1,
            _ => x += 1,
        }
    }
    let _ = face;
    if id == 0 {
        return None;
    }
    if y == H - 1 && MATERIAL_B_SOLID[id as usize] {
        return None;
    }
    // `ry.a(id, x, y, z, false, face)`
    let current = world.block_at(x, y, z);
    if let Some(b) = COLLISION[id as usize] {
        let bb = Aabb::new(x as f64 + b[0], y as f64 + b[1], z as f64 + b[2], x as f64 + b[3], y as f64 + b[4], z as f64 + b[5]);
        if bb.intersects(player_box) {
            return None;
        }
    }
    let replaceable = matches!(current, 8 | 9 | 10 | 11 | 51 | 78 | 106);
    if current != 0 && !replaceable {
        return None;
    }
    // `yy.d(ry, x, y, z, face)` = `yy.c`: ar ou material substituível
    if current == 0 || MATERIAL_I_REPLACEABLE[current as usize] {
        Some((x, y, z))
    } else {
        None
    }
}
