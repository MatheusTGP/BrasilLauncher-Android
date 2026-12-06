//! Formas de bloco que não são cubos, como no `RenderBlocks` do 1.0: plantas em X, plantações, tochas, escadas de mão, trilhos, cactus,
//! cercas, degraus, portas, líquidos com altura, trepadeiras, vitória-régia, vidraças e caixas parciais (lajes, neve, plataformas...).
//! Cada forma escreve quadriláteros em `MeshData` com a luz da própria célula.
use crate::{
    assets::Atlas,
    block::{BlockId, BlockInfo, BlockRegistry, Render, Shape, Tint},
    mesh::{ChunkMesh, MeshData, Vertex, FOLIAGE, GRASS},
    world::World,
};

/// Tudo que uma forma precisa saber do bloco que desenha.
pub struct Ctx<'a> {
    pub world: &'a World,
    pub registry: &'a BlockRegistry,
    pub atlas: &'a Atlas,
    pub id: BlockId,
    pub info: &'a BlockInfo,
    pub meta: u8,
    pub x: i32,
    pub y: i32,
    pub z: i32,
}

type V3 = [f32; 3];

impl Ctx<'_> {
    fn rect(&self, face: usize) -> [f32; 4] {
        self.atlas.uv.get(self.registry.tile(self.id, face, self.meta) as usize).copied().unwrap_or([0.0, 0.0, 1.0, 1.0])
    }

    fn light(&self) -> [f32; 2] {
        let (s, b) = self.world.light(self.x, self.y, self.z);
        [s as f32, b as f32]
    }

    fn mesh<'m>(&self, out: &'m mut ChunkMesh) -> &'m mut MeshData {
        if self.info.render == Render::Translucent { &mut out.translucent } else { &mut out.opaque }
    }

    fn tint(&self, top: bool) -> [f32; 3] {
        match if top { self.info.tint_top } else { self.info.tint_side } {
            Tint::None => [1.0; 3],
            Tint::Grass => GRASS,
            Tint::Foliage => FOLIAGE,
        }
    }

    fn hides(&self, dx: i32, dy: i32, dz: i32) -> bool {
        self.registry.hides_neighbor(self.world.block(self.x + dx, self.y + dy, self.z + dz))
    }
}

/// Um quadrilátero: 4 cantos no espaço do mundo, o retângulo da textura `[u0, v0, u1, v1]` e, para cada canto, `(fu, fv)` em 0..1 dentro dele.
fn quad(mesh: &mut MeshData, p: [V3; 4], rect: [f32; 4], f: [[f32; 2]; 4], color: V3, light: [f32; 2]) {
    let base = mesh.vertices.len() as u32;
    for i in 0..4 {
        mesh.vertices.push(Vertex { pos: p[i], uv: [rect[0] + (rect[2] - rect[0]) * f[i][0], rect[1] + (rect[3] - rect[1]) * f[i][1]], color, light });
    }
    mesh.indices.extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
}

const FULL: [[f32; 2]; 4] = [[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]];

/// Uma caixa `[x0, y0, z0, x1, y1, z1]` (relativa à célula), com a textura de cada face (topo, base, norte, sul, oeste, leste).
/// `crop`: a textura é recortada pelas dimensões da caixa (lajes mostram meia textura); senão cada face leva a textura inteira.
/// Faces que encostam no limite da célula e têm vizinho opaco são omitidas.
fn emit_box(c: &Ctx, out: &mut ChunkMesh, b: [f32; 6], crop: bool) {
    let [x0, y0, z0, x1, y1, z1] = b;
    let (wx, wy, wz) = (c.x as f32, c.y as f32, c.z as f32);
    let light = c.light();
    let mesh = c.mesh(out);
    let p = |x: f32, y: f32, z: f32| [wx + x, wy + y, wz + z];
    // (face, shade, cantos, (u, v) de cada canto)
    let faces: [(usize, f32, [V3; 4], [[f32; 2]; 4], bool); 6] = [
        (0, 1.0, [p(x0, y1, z0), p(x1, y1, z0), p(x1, y1, z1), p(x0, y1, z1)], [[x0, z0], [x1, z0], [x1, z1], [x0, z1]], y1 >= 1.0 && c.hides(0, 1, 0)),
        (1, 0.5, [p(x0, y0, z1), p(x1, y0, z1), p(x1, y0, z0), p(x0, y0, z0)], [[x0, 1.0 - z1], [x1, 1.0 - z1], [x1, 1.0 - z0], [x0, 1.0 - z0]], y0 <= 0.0 && c.hides(0, -1, 0)),
        (2, 0.8, [p(x1, y1, z0), p(x0, y1, z0), p(x0, y0, z0), p(x1, y0, z0)], [[1.0 - x1, 1.0 - y1], [1.0 - x0, 1.0 - y1], [1.0 - x0, 1.0 - y0], [1.0 - x1, 1.0 - y0]], z0 <= 0.0 && c.hides(0, 0, -1)),
        (3, 0.8, [p(x0, y1, z1), p(x1, y1, z1), p(x1, y0, z1), p(x0, y0, z1)], [[x0, 1.0 - y1], [x1, 1.0 - y1], [x1, 1.0 - y0], [x0, 1.0 - y0]], z1 >= 1.0 && c.hides(0, 0, 1)),
        (4, 0.6, [p(x0, y1, z0), p(x0, y1, z1), p(x0, y0, z1), p(x0, y0, z0)], [[z0, 1.0 - y1], [z1, 1.0 - y1], [z1, 1.0 - y0], [z0, 1.0 - y0]], x0 <= 0.0 && c.hides(-1, 0, 0)),
        (5, 0.6, [p(x1, y1, z1), p(x1, y1, z0), p(x1, y0, z0), p(x1, y0, z1)], [[1.0 - z1, 1.0 - y1], [1.0 - z0, 1.0 - y1], [1.0 - z0, 1.0 - y0], [1.0 - z1, 1.0 - y0]], x1 >= 1.0 && c.hides(1, 0, 0)),
    ];
    for (face, shade, corners, uvs, hidden) in faces {
        if hidden {
            continue;
        }
        let rect = c.rect(face);
        let tint = c.tint(face == 0);
        let f = if crop { uvs } else { FULL };
        quad(mesh, corners, rect, f, [tint[0] * shade, tint[1] * shade, tint[2] * shade], light);
    }
}

/// Plantas em X: dois quadrados diagonais, de 0,45 de meia-largura.
fn emit_cross(c: &Ctx, out: &mut ChunkMesh, y_off: f32) {
    let (wx, wy, wz) = (c.x as f32, c.y as f32 + y_off, c.z as f32);
    let (a, b) = (0.5 - 0.45, 0.5 + 0.45);
    let tint = if c.id == 31 { GRASS } else { c.tint(false) };
    let rect = c.rect(2);
    let light = c.light();
    let mesh = c.mesh(out);
    quad(mesh, [[wx + a, wy + 1.0, wz + a], [wx + b, wy + 1.0, wz + b], [wx + b, wy, wz + b], [wx + a, wy, wz + a]], rect, FULL, tint, light);
    quad(mesh, [[wx + a, wy + 1.0, wz + b], [wx + b, wy + 1.0, wz + a], [wx + b, wy, wz + a], [wx + a, wy, wz + b]], rect, FULL, tint, light);
}

/// Plantações: 4 planos em #, a 0,25 e 0,75 da célula, um pouco abaixo do chão.
fn emit_crops(c: &Ctx, out: &mut ChunkMesh) {
    let (wx, wy, wz) = (c.x as f32, c.y as f32 - 0.0625, c.z as f32);
    let rect = c.rect(2);
    let light = c.light();
    let mesh = c.mesh(out);
    for t in [0.25f32, 0.75] {
        quad(mesh, [[wx + t, wy + 1.0, wz], [wx + t, wy + 1.0, wz + 1.0], [wx + t, wy, wz + 1.0], [wx + t, wy, wz]], rect, FULL, [1.0; 3], light);
        quad(mesh, [[wx, wy + 1.0, wz + t], [wx + 1.0, wy + 1.0, wz + t], [wx + 1.0, wy, wz + t], [wx, wy, wz + t]], rect, FULL, [1.0; 3], light);
    }
}

/// Tochas: um espeto de 2×2 px, em pé ou inclinado para fora da parede (metas 1 a 4); a base fica junto da parede.
fn emit_torch(c: &Ctx, out: &mut ChunkMesh) {
    let (wx, wy, wz) = (c.x as f32 + 0.5, c.y as f32, c.z as f32 + 0.5);
    // a parede (de onde a tocha se afasta) e o quanto ela se inclina
    let (away_x, away_z) = match c.meta {
        1 => (1.0, 0.0),
        2 => (-1.0, 0.0),
        3 => (0.0, 1.0),
        4 => (0.0, -1.0),
        _ => (0.0, 0.0),
    };
    let tilted = away_x != 0.0 || away_z != 0.0;
    let (base_x, base_z, base_y) = if tilted { (wx - away_x * 0.35, wz - away_z * 0.35, wy + 0.2) } else { (wx, wz, wy) };
    let (tx, tz) = (away_x * 0.4, away_z * 0.4);
    let r = c.rect(2);
    let (u0, u1) = (r[0] + (r[2] - r[0]) * 7.0 / 16.0, r[0] + (r[2] - r[0]) * 9.0 / 16.0);
    let light = c.light();
    let mesh = c.mesh(out);
    let w = 0.0625;
    // `h` em 0..1 da altura do espeto: o deslocamento cresce com ela
    let at = |sx: f32, sz: f32, h: f32| [base_x + sx * w + tx * h, base_y + h, base_z + sz * w + tz * h];
    let side = |mesh: &mut MeshData, a: (f32, f32), b: (f32, f32)| {
        let rect = [u0, r[1], u1, r[3]];
        quad(mesh, [at(a.0, a.1, 1.0), at(b.0, b.1, 1.0), at(b.0, b.1, 0.0), at(a.0, a.1, 0.0)], rect, FULL, [1.0; 3], light);
    };
    side(mesh, (-1.0, -1.0), (1.0, -1.0));
    side(mesh, (1.0, -1.0), (1.0, 1.0));
    side(mesh, (1.0, 1.0), (-1.0, 1.0));
    side(mesh, (-1.0, 1.0), (-1.0, -1.0));
    // a cabeça (topo) a 10/16 da altura: 2×2 px do meio da textura
    let top = [u0, r[1] + (r[3] - r[1]) * 6.0 / 16.0, u1, r[1] + (r[3] - r[1]) * 8.0 / 16.0];
    quad(mesh, [at(-1.0, -1.0, 0.625), at(1.0, -1.0, 0.625), at(1.0, 1.0, 0.625), at(-1.0, 1.0, 0.625)], top, FULL, [1.0; 3], light);
}

/// Escadas de mão: um plano rente à parede (metas 2 a 5 = norte, sul, oeste, leste).
fn emit_ladder(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32, c.z as f32);
    let o = 0.0625;
    let rect = c.rect(2);
    let light = c.light();
    let p = match c.meta {
        2 => [[x, y + 1.0, z + 1.0 - o], [x + 1.0, y + 1.0, z + 1.0 - o], [x + 1.0, y, z + 1.0 - o], [x, y, z + 1.0 - o]],
        3 => [[x, y + 1.0, z + o], [x + 1.0, y + 1.0, z + o], [x + 1.0, y, z + o], [x, y, z + o]],
        4 => [[x + 1.0 - o, y + 1.0, z], [x + 1.0 - o, y + 1.0, z + 1.0], [x + 1.0 - o, y, z + 1.0], [x + 1.0 - o, y, z]],
        _ => [[x + o, y + 1.0, z], [x + o, y + 1.0, z + 1.0], [x + o, y, z + 1.0], [x + o, y, z]],
    };
    quad(c.mesh(out), p, rect, FULL, [1.0; 3], light);
}

/// Trilhos: um plano a 1/16 do chão; as metas 2 a 5 sobem para um lado, as 6 a 9 são curvas.
fn emit_rail(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32 + 0.0625, c.z as f32);
    let rect = c.rect(0);
    let light = c.light();
    // altura de cada canto (noroeste, nordeste, sudeste, sudoeste) para as rampas
    let up = 1.0;
    let h = match c.meta {
        2 => [0.0, up, up, 0.0],  // sobe para +x
        3 => [up, 0.0, 0.0, up],  // sobe para -x
        4 => [up, up, 0.0, 0.0],  // sobe para -z
        5 => [0.0, 0.0, up, up],  // sobe para +z
        _ => [0.0; 4],
    };
    // rotação da textura: leste-oeste e as curvas giram de 90 em 90 graus
    let rot = match c.meta {
        1 | 2 | 3 => 1,
        7 => 1,
        8 => 2,
        9 => 3,
        _ => 0,
    };
    let mut f = FULL;
    f.rotate_left(rot);
    let corners = [[x, y + h[0], z], [x + 1.0, y + h[1], z], [x + 1.0, y + h[2], z + 1.0], [x, y + h[3], z + 1.0]];
    quad(c.mesh(out), corners, rect, f, [1.0; 3], light);
}

/// Cactus: as quatro laterais 1/16 para dentro, com a textura inteira, e o topo.
fn emit_cactus(c: &Ctx, out: &mut ChunkMesh) {
    emit_box(c, out, [0.0625, 0.0, 0.0625, 0.9375, 1.0, 0.9375], false);
}

/// Cercas: o poste de 4×4 px e, para cada lado com cerca ou bloco sólido, duas barras.
fn emit_fence(c: &Ctx, out: &mut ChunkMesh) {
    emit_box(c, out, [0.375, 0.0, 0.375, 0.625, 1.0, 0.625], true);
    let connects = |dx: i32, dz: i32| {
        let n = c.world.block(c.x + dx, c.y, c.z + dz);
        n == c.id || c.registry.hides_neighbor(n)
    };
    for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
        if !connects(dx, dz) {
            continue;
        }
        for (y0, y1) in [(0.375, 0.5625), (0.75, 0.9375)] {
            let b = match (dx, dz) {
                (1, 0) => [0.625, y0, 0.4375, 1.0, y1, 0.5625],
                (-1, 0) => [0.0, y0, 0.4375, 0.375, y1, 0.5625],
                (0, 1) => [0.4375, y0, 0.625, 0.5625, y1, 1.0],
                _ => [0.4375, y0, 0.0, 0.5625, y1, 0.375],
            };
            emit_box(c, out, b, true);
        }
    }
}

/// Degraus: a laje de baixo e o degrau de cima, do lado que a meta indica.
fn emit_stairs(c: &Ctx, out: &mut ChunkMesh) {
    emit_box(c, out, [0.0, 0.0, 0.0, 1.0, 0.5, 1.0], true);
    let top = match c.meta & 3 {
        0 => [0.5, 0.5, 0.0, 1.0, 1.0, 1.0],
        1 => [0.0, 0.5, 0.0, 0.5, 1.0, 1.0],
        2 => [0.0, 0.5, 0.5, 1.0, 1.0, 1.0],
        _ => [0.0, 0.5, 0.0, 1.0, 1.0, 0.5],
    };
    emit_box(c, out, top, true);
}

/// Portas: uma placa de 3/16 num dos lados; aberta, gira um quarto de volta.
fn emit_door(c: &Ctx, out: &mut ChunkMesh) {
    let mut dir = (c.meta & 3) as i32;
    if c.meta & 4 != 0 {
        dir = (dir + 3) & 3;
    }
    let t = 0.1875;
    let b = match dir {
        0 => [0.0, 0.0, 0.0, t, 1.0, 1.0],
        1 => [0.0, 0.0, 0.0, 1.0, 1.0, t],
        2 => [1.0 - t, 0.0, 0.0, 1.0, 1.0, 1.0],
        _ => [0.0, 0.0, 1.0 - t, 1.0, 1.0, 1.0],
    };
    emit_box(c, out, b, true);
}

/// Vidraças e grades: o poste do meio e os braços para os lados com vidraça ou bloco sólido.
fn emit_pane(c: &Ctx, out: &mut ChunkMesh) {
    let connects = |dx: i32, dz: i32| {
        let n = c.world.block(c.x + dx, c.y, c.z + dz);
        n == c.id || c.registry.hides_neighbor(n)
    };
    let (e, w, s, n) = (connects(1, 0), connects(-1, 0), connects(0, 1), connects(0, -1));
    let any = e || w || s || n;
    if !any || ((e || w) && (s || n)) || (!e && !w && !s && !n) {
        emit_box(c, out, [0.4375, 0.0, 0.4375, 0.5625, 1.0, 0.5625], true);
    }
    if e {
        emit_box(c, out, [0.5625, 0.0, 0.4375, 1.0, 1.0, 0.5625], true);
    }
    if w {
        emit_box(c, out, [0.0, 0.0, 0.4375, 0.4375, 1.0, 0.5625], true);
    }
    if s {
        emit_box(c, out, [0.4375, 0.0, 0.5625, 0.5625, 1.0, 1.0], true);
    }
    if n {
        emit_box(c, out, [0.4375, 0.0, 0.0, 0.5625, 1.0, 0.4375], true);
    }
}

/// Trepadeiras: um plano rente a cada parede marcada nos bits do metadado (1 sul, 2 oeste, 4 norte, 8 leste).
fn emit_vine(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32, c.z as f32);
    let o = 0.0625;
    let rect = c.rect(2);
    let light = c.light();
    let mesh = c.mesh(out);
    let t = FOLIAGE;
    if c.meta & 1 != 0 {
        quad(mesh, [[x, y + 1.0, z + 1.0 - o], [x + 1.0, y + 1.0, z + 1.0 - o], [x + 1.0, y, z + 1.0 - o], [x, y, z + 1.0 - o]], rect, FULL, t, light);
    }
    if c.meta & 2 != 0 {
        quad(mesh, [[x + o, y + 1.0, z], [x + o, y + 1.0, z + 1.0], [x + o, y, z + 1.0], [x + o, y, z]], rect, FULL, t, light);
    }
    if c.meta & 4 != 0 {
        quad(mesh, [[x, y + 1.0, z + o], [x + 1.0, y + 1.0, z + o], [x + 1.0, y, z + o], [x, y, z + o]], rect, FULL, t, light);
    }
    if c.meta & 8 != 0 {
        quad(mesh, [[x + 1.0 - o, y + 1.0, z], [x + 1.0 - o, y + 1.0, z + 1.0], [x + 1.0 - o, y, z + 1.0], [x + 1.0 - o, y, z]], rect, FULL, t, light);
    }
}

/// Vitória-régia: um plano rente à água, em verde fixo.
fn emit_lilypad(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32 + 0.015625, c.z as f32);
    let rect = c.rect(0);
    quad(c.mesh(out), [[x, y, z], [x + 1.0, y, z], [x + 1.0, y, z + 1.0], [x, y, z + 1.0]], rect, FULL, [0.125, 0.5, 0.19], c.light());
}

/// `ry.a`: o líquido do tipo `id` (água 8/9, lava 10/11) na célula.
fn same_liquid(a: BlockId, b: BlockId) -> bool {
    let kind = |i: BlockId| match i {
        8 | 9 => 1,
        10 | 11 => 2,
        _ => 0,
    };
    kind(a) != 0 && kind(a) == kind(b)
}

/// Altura de um líquido pelo metadado: a fonte tem 8/9; quanto maior o metadado, mais baixo; 8 em diante (caindo) é cheio.
fn fluid_depth(meta: u8) -> f32 {
    let m = if meta >= 8 { 0 } else { meta };
    (m as f32 + 1.0) / 9.0
}

/// A altura da superfície no canto `(cx, cz)` da célula: média das 4 células que o tocam (`RenderBlocks.getFluidHeight`).
fn corner_height(c: &Ctx, cx: i32, cz: i32) -> f32 {
    let mut count = 0;
    let mut total = 0.0f32;
    for i in 0..4 {
        let (px, pz) = (c.x - (i & 1) + cx, c.z - (i >> 1 & 1) + cz);
        if same_liquid(c.id, c.world.block(px, c.y + 1, pz)) {
            return 1.0;
        }
        let n = c.world.block(px, c.y, pz);
        if same_liquid(c.id, n) {
            let m = c.world.meta(px, c.y, pz);
            if m >= 8 || m == 0 {
                total += fluid_depth(m) * 10.0;
                count += 10;
            }
            total += fluid_depth(m);
            count += 1;
        } else if !c.registry.is_solid(n) {
            total += 1.0;
            count += 1;
        }
    }
    1.0 - total / count.max(1) as f32
}

/// Líquidos: a superfície inclinada pelos 4 cantos, e as laterais/base que não encostam em líquido igual nem em bloco opaco.
fn emit_liquid(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32, c.z as f32);
    let (h00, h10, h11, h01) = (corner_height(c, 0, 0), corner_height(c, 1, 0), corner_height(c, 1, 1), corner_height(c, 0, 1));
    let light = c.light();
    let tile_side = c.rect(2);
    let tile_top = c.rect(0);
    let hide = |dx: i32, dy: i32, dz: i32| {
        let n = c.world.block(c.x + dx, c.y + dy, c.z + dz);
        same_liquid(c.id, n) || c.registry.hides_neighbor(n)
    };
    let mesh = c.mesh(out);
    if !hide(0, 1, 0) {
        quad(mesh, [[x, y + h00, z], [x + 1.0, y + h10, z], [x + 1.0, y + h11, z + 1.0], [x, y + h01, z + 1.0]], tile_top, FULL, [1.0; 3], light);
    }
    if !hide(0, -1, 0) {
        quad(mesh, [[x, y, z + 1.0], [x + 1.0, y, z + 1.0], [x + 1.0, y, z], [x, y, z]], tile_top, FULL, [0.5; 3], light);
    }
    // laterais: (vizinho, canto A, canto B, sombra)
    let sides: [((i32, i32), (f32, f32, f32), (f32, f32, f32), f32); 4] = [
        ((0, -1), (x + 1.0, h10, z), (x, h00, z), 0.8),
        ((0, 1), (x, h01, z + 1.0), (x + 1.0, h11, z + 1.0), 0.8),
        ((-1, 0), (x, h00, z), (x, h01, z + 1.0), 0.6),
        ((1, 0), (x + 1.0, h11, z + 1.0), (x + 1.0, h10, z), 0.6),
    ];
    for ((dx, dz), a, b, shade) in sides {
        if hide(dx, 0, dz) {
            continue;
        }
        let v = |p: (f32, f32, f32), yy: f32| [p.0, y + yy, p.2];
        quad(mesh, [v(a, a.1), v(b, b.1), v(b, 0.0), v(a, 0.0)], tile_side, [[0.0, 1.0 - a.1], [1.0, 1.0 - b.1], [1.0, 1.0], [0.0, 1.0]], [shade; 3], light);
    }
}

/// Desenha o bloco de forma não cúbica.
pub fn emit(c: &Ctx, out: &mut ChunkMesh) {
    match c.info.shape {
        Shape::Cube => {}
        Shape::Boxed => emit_box(c, out, c.registry.bounds(c.id, c.meta), true),
        Shape::Cross => emit_cross(c, out, 0.0),
        Shape::Crops => emit_crops(c, out),
        Shape::Torch => emit_torch(c, out),
        Shape::Ladder => emit_ladder(c, out),
        Shape::Rail => emit_rail(c, out),
        Shape::Cactus => emit_cactus(c, out),
        Shape::Fence => emit_fence(c, out),
        Shape::Stairs => emit_stairs(c, out),
        Shape::Door => emit_door(c, out),
        Shape::Liquid => emit_liquid(c, out),
        Shape::Vine => emit_vine(c, out),
        Shape::LilyPad => emit_lilypad(c, out),
        Shape::Pane => emit_pane(c, out),
        Shape::Wire => emit_wire(c, out),
        Shape::Fire => emit_fire(c, out),
        Shape::Sign => emit_sign(c, out),
        Shape::Chest => emit_box(c, out, [0.0625, 0.0, 0.0625, 0.9375, 0.875, 0.9375], false),
    }
}

/// Fio de redstone: um plano rente ao chão com a cruz ou a linha, avermelhado conforme a energia (`meta` 0 a 15); sobe pelas paredes ligadas.
fn emit_wire(c: &Ctx, out: &mut ChunkMesh) {
    let level = c.meta as f32 / 15.0;
    let r = if c.meta == 0 { 0.3 } else { level * 0.6 + 0.4 };
    let g = (level * level * 0.7 - 0.5).clamp(0.0, 1.0);
    let b = (level * level * 0.6 - 0.7).clamp(0.0, 1.0);
    let color = [r, g, b];
    let (x, y, z) = (c.x as f32, c.y as f32 + 0.015625, c.z as f32);
    let link = |dx: i32, dz: i32| {
        let w = c.world;
        w.block(c.x + dx, c.y, c.z + dz) == c.id || w.block(c.x + dx, c.y - 1, c.z + dz) == c.id || (w.block(c.x + dx, c.y + 1, c.z + dz) == c.id && !c.registry.hides_neighbor(w.block(c.x, c.y + 1, c.z)))
    };
    let (w_, e, n, s) = (link(-1, 0), link(1, 0), link(0, -1), link(0, 1));
    let count = w_ as u8 + e as u8 + n as u8 + s as u8;
    let straight = count > 0 && count <= 2 && (w_ == e && n == s && (w_ != n)) || count == 1;
    let line_x = (w_ || e) && !(n || s);
    let tile = if count == 0 || !straight { 164 } else { 165 };
    let rect = c.atlas.uv.get(tile).copied().unwrap_or([0.0, 0.0, 1.0, 1.0]);
    let light = c.light();
    let mesh = c.mesh(out);
    let f = if tile == 165 && !line_x { [[0.0, 1.0], [0.0, 0.0], [1.0, 0.0], [1.0, 1.0]] } else { FULL };
    quad(mesh, [[x, y, z], [x + 1.0, y, z], [x + 1.0, y, z + 1.0], [x, y, z + 1.0]], rect, f, color, light);
    // as paredes: o pó sobe pelo bloco ao lado quando há outro por cima
    for (dx, dz, on) in [(-1, 0, w_), (1, 0, e), (0, -1, n), (0, 1, s)] {
        if on && c.world.block(c.x + dx, c.y + 1, c.z + dz) == c.id {
            let rect = c.atlas.uv.get(165).copied().unwrap_or([0.0, 0.0, 1.0, 1.0]);
            let o = if dx < 0 { 0.015625 } else if dx > 0 { 0.984375 } else { 0.0 };
            let oz = if dz < 0 { 0.015625 } else if dz > 0 { 0.984375 } else { 0.0 };
            let p = if dx != 0 {
                [[x + o, y + 1.0, z], [x + o, y + 1.0, z + 1.0], [x + o, y, z + 1.0], [x + o, y, z]]
            } else {
                [[x, y + 1.0, z + oz], [x + 1.0, y + 1.0, z + oz], [x + 1.0, y, z + oz], [x, y, z + oz]]
            };
            quad(mesh, p, rect, FULL, color, light);
        }
    }
}

/// Fogo (`cv.h`): quatro planos inclinados que se cruzam, 1,4 de altura, alternando as duas texturas de chama (tiles 31 e 47).
fn emit_fire(c: &Ctx, out: &mut ChunkMesh) {
    let (x, y, z) = (c.x as f32, c.y as f32, c.z as f32);
    let first = c.registry.tile(c.id, 2, c.meta) as usize;
    let rect = |i: usize| c.atlas.uv.get(first + 16 * i).or_else(|| c.atlas.uv.get(first)).copied().unwrap_or([0.0, 0.0, 1.0, 1.0]);
    let light = [15.0, 15.0];
    let h = 1.4;
    let mesh = c.mesh(out);
    let white = [1.0; 3];
    // (base, topo) no eixo que inclina: duas chamas em X e duas em Z
    for (i, (b, t)) in [(0.7f32, 0.2f32), (0.3, 0.8)].into_iter().enumerate() {
        quad(mesh, [[x + t, y + h, z], [x + t, y + h, z + 1.0], [x + b, y, z + 1.0], [x + b, y, z]], rect(i), FULL, white, light);
        quad(mesh, [[x, y + h, z + t], [x + 1.0, y + h, z + t], [x + 1.0, y, z + b], [x, y, z + b]], rect(1 - i), FULL, white, light);
    }
}

/// Uma caixa girada em torno do eixo vertical: `center` e meio-tamanho `half` no sistema (direita, cima, frente) da placa, onde "frente" é
/// `(fx, fz)` (unitário) e "direita" é perpendicular a ele. As seis faces levam a textura inteira.
#[allow(clippy::too_many_arguments)]
fn rotated_box(c: &Ctx, out: &mut ChunkMesh, center: [f32; 3], half: [f32; 3], front: (f32, f32), rect: [f32; 4]) {
    let (fx, fz) = front;
    let (rx, rz) = (-fz, fx);
    let light = c.light();
    let mesh = c.mesh(out);
    let at = |a: f32, b: f32, d: f32| [center[0] + rx * a + fx * d, center[1] + b, center[2] + rz * a + fz * d];
    let (hx, hy, hz) = (half[0], half[1], half[2]);
    // frente, trás, direita, esquerda, topo, base
    let faces: [([V3; 4], f32); 6] = [
        ([at(-hx, hy, hz), at(hx, hy, hz), at(hx, -hy, hz), at(-hx, -hy, hz)], 0.8),
        ([at(hx, hy, -hz), at(-hx, hy, -hz), at(-hx, -hy, -hz), at(hx, -hy, -hz)], 0.8),
        ([at(hx, hy, hz), at(hx, hy, -hz), at(hx, -hy, -hz), at(hx, -hy, hz)], 0.6),
        ([at(-hx, hy, -hz), at(-hx, hy, hz), at(-hx, -hy, hz), at(-hx, -hy, -hz)], 0.6),
        ([at(-hx, hy, -hz), at(hx, hy, -hz), at(hx, hy, hz), at(-hx, hy, hz)], 1.0),
        ([at(-hx, -hy, hz), at(hx, -hy, hz), at(hx, -hy, -hz), at(-hx, -hy, -hz)], 0.5),
    ];
    for (p, shade) in faces {
        quad(mesh, p, rect, FULL, [shade; 3], light);
    }
}

/// Placa (`ahf`): em pé, a tábua de 1×0,5×(1/12) sobre um poste de 1/12, girada em 16 passos (`meta`); na parede, só a tábua rente ao bloco.
/// A textura é a das tábuas (`terrain.png`); a do original (`item/sign.png`) fica fora do atlas.
fn emit_sign(c: &Ctx, out: &mut ChunkMesh) {
    let rect = c.atlas.uv.get(4).copied().unwrap_or([0.0, 0.0, 1.0, 1.0]);
    let (x, y, z) = (c.x as f32, c.y as f32, c.z as f32);
    if c.id == 63 {
        let a = c.meta as f32 * std::f32::consts::PI * 2.0 / 16.0;
        let front = (a.sin() * -1.0, a.cos());
        rotated_box(c, out, [x + 0.5, y + 0.8333, z + 0.5], [0.5, 0.25, 0.0417], front, rect);
        rotated_box(c, out, [x + 0.5, y + 0.29, z + 0.5], [0.0417, 0.29, 0.0417], front, rect);
    } else {
        let (front, off) = match c.meta {
            2 => ((0.0, -1.0), (0.0, 0.5 - 0.0417)),
            3 => ((0.0, 1.0), (0.0, -0.5 + 0.0417)),
            4 => ((-1.0, 0.0), (0.5 - 0.0417, 0.0)),
            _ => ((1.0, 0.0), (-0.5 + 0.0417, 0.0)),
        };
        rotated_box(c, out, [x + 0.5 + off.0, y + 0.5, z + 0.5 + off.1], [0.5, 0.25, 0.0417], front, rect);
    }
}
