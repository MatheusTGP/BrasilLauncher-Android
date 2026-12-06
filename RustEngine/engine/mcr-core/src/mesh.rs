//! Malha de um chunk: só faces visíveis, com a textura do atlas e um sombreamento simples por direção.
use crate::{
    assets::Atlas,
    block::{BlockRegistry, Render, Tint},
    chunk::CHUNK_W,
    world::World,
};

#[repr(C)]
#[derive(Clone, Copy, Debug, bytemuck::Pod, bytemuck::Zeroable)]
pub struct Vertex {
    pub pos: [f32; 3],
    pub uv: [f32; 2],
    pub color: [f32; 3],
    /// Luz `[céu, bloco]` de 0 a 15 da célula à frente da face.
    pub light: [f32; 2],
}

#[derive(Default)]
pub struct MeshData {
    pub vertices: Vec<Vertex>,
    pub indices: Vec<u32>,
}

impl MeshData {
    pub fn is_empty(&self) -> bool {
        self.indices.is_empty()
    }
}

#[derive(Default)]
pub struct ChunkMesh {
    pub opaque: MeshData,
    pub translucent: MeshData,
}

/// Cores do bioma (ainda um bioma só, o "temperado" médio).
pub const GRASS: [f32; 3] = [0.48, 0.74, 0.30];
pub const FOLIAGE: [f32; 3] = [0.28, 0.66, 0.12];

/// Direção de cada face: vizinho, sombreamento e os 4 cantos `(x, y, z, usa_u1, usa_v1)`.
struct Face {
    d: [i32; 3],
    shade: f32,
    corners: [[f32; 3]; 4],
    uv: [[bool; 2]; 4],
}

const FACES: [Face; 6] = [
    // topo
    Face { d: [0, 1, 0], shade: 1.0, corners: [[0., 1., 0.], [1., 1., 0.], [1., 1., 1.], [0., 1., 1.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
    // base
    Face { d: [0, -1, 0], shade: 0.5, corners: [[0., 0., 1.], [1., 0., 1.], [1., 0., 0.], [0., 0., 0.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
    // norte (-z)
    Face { d: [0, 0, -1], shade: 0.8, corners: [[1., 1., 0.], [0., 1., 0.], [0., 0., 0.], [1., 0., 0.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
    // sul (+z)
    Face { d: [0, 0, 1], shade: 0.8, corners: [[0., 1., 1.], [1., 1., 1.], [1., 0., 1.], [0., 0., 1.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
    // oeste (-x)
    Face { d: [-1, 0, 0], shade: 0.6, corners: [[0., 1., 0.], [0., 1., 1.], [0., 0., 1.], [0., 0., 0.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
    // leste (+x)
    Face { d: [1, 0, 0], shade: 0.6, corners: [[1., 1., 1.], [1., 1., 0.], [1., 0., 0.], [1., 0., 1.]], uv: [[false, false], [true, false], [true, true], [false, true]] },
];

fn tint_color(t: Tint) -> [f32; 3] {
    match t {
        Tint::None => [1.0; 3],
        Tint::Grass => GRASS,
        Tint::Foliage => FOLIAGE,
    }
}

/// Luz suave (`renderStandardBlockWithAmbientOcclusion`): em cada canto da face, a média da luz e da oclusão das 4 células que o tocam
/// (a célula da face, as duas vizinhas de aresta e a diagonal; se as duas de aresta são opacas, a diagonal repete a primeira).
fn smooth_vertex(world: &World, registry: &BlockRegistry, cell: [i32; 3], d: [i32; 3], corner: [f32; 3], color: [f32; 3], light: [f32; 2]) -> ([f32; 3], [f32; 2]) {
    let axis = (0..3).find(|&a| d[a] != 0).unwrap_or(1);
    let (u, v) = match axis {
        0 => (1, 2),
        1 => (0, 2),
        _ => (0, 1),
    };
    let su = if corner[u] > 0.5 { 1 } else { -1 };
    let sv = if corner[v] > 0.5 { 1 } else { -1 };
    let at = |du: i32, dv: i32| {
        let mut p = [cell[0] + d[0], cell[1] + d[1], cell[2] + d[2]];
        p[u] += du;
        p[v] += dv;
        p
    };
    let opaque = |p: [i32; 3]| registry.hides_neighbor(world.block(p[0], p[1], p[2]));
    let sample = |p: [i32; 3]| {
        let (s, b) = world.light(p[0], p[1], p[2]);
        ([s as f32, b as f32], if opaque(p) { 0.2f32 } else { 1.0f32 })
    };
    let f = sample(at(0, 0));
    let b = sample(at(su, 0));
    let c = sample(at(0, sv));
    let dd = if opaque(at(su, 0)) && opaque(at(0, sv)) { b } else { sample(at(su, sv)) };
    let sky = (f.0[0] + b.0[0] + c.0[0] + dd.0[0]) / 4.0;
    let blk = (f.0[1] + b.0[1] + c.0[1] + dd.0[1]) / 4.0;
    let ao = (f.1 + b.1 + c.1 + dd.1) / 4.0;
    let _ = light;
    ([color[0] * ao, color[1] * ao, color[2] * ao], [sky, blk])
}

/// Gera a malha do chunk `(cx, cz)`. Os vizinhos precisam estar carregados.
pub fn mesh_chunk(world: &World, cx: i32, cz: i32, registry: &BlockRegistry, atlas: &Atlas, smooth: bool) -> ChunkMesh {
    let mut out = ChunkMesh::default();
    let Some(chunk) = world.chunk(cx, cz) else { return out };
    let (bx, bz) = (cx * CHUNK_W as i32, cz * CHUNK_W as i32);
    for y in 0..chunk.height {
        for z in 0..CHUNK_W {
            for x in 0..CHUNK_W {
                let id = chunk.get(x, y, z);
                if id == 0 {
                    continue;
                }
                let Some(info) = registry.get(id) else { continue };
                if info.render == Render::None {
                    continue;
                }
                let (wx, wy, wz) = (bx + x as i32, y as i32, bz + z as i32);
                if info.shape != crate::block::Shape::Cube {
                    let meta = chunk.meta[chunk.light_index(x, y, z)];
                    crate::shapes::emit(&crate::shapes::Ctx { world, registry, atlas, id, info, meta, x: wx, y: wy, z: wz }, &mut out);
                    continue;
                }
                for (fi, face) in FACES.iter().enumerate() {
                    let n = world.block(wx + face.d[0], wy + face.d[1], wz + face.d[2]);
                    let visible = match info.render {
                        Render::Translucent => n != id && !registry.hides_neighbor(n),
                        _ => !registry.hides_neighbor(n),
                    };
                    if !visible {
                        continue;
                    }
                    let tile = registry.tile(id, fi, chunk.meta[chunk.light_index(x, y, z)]) as usize;
                    let rect = atlas.uv.get(tile).copied().unwrap_or([0.0, 0.0, 1.0, 1.0]);
                    let tint = tint_color(if fi == 0 { info.tint_top } else { info.tint_side });
                    // folhas de pinheiro e de bétula têm cor fixa (`yy.c(meta)`)
                    let tint = if id == 18 { match chunk.meta[chunk.light_index(x, y, z)] & 3 { 1 => [0.38, 0.60, 0.38], 2 => [0.50, 0.65, 0.33], _ => tint } } else { tint };
                    let color = [tint[0] * face.shade, tint[1] * face.shade, tint[2] * face.shade];
                    // a luz da célula à frente da face (se o vizinho é opaco a face nem existe)
                    let (sky, blk) = world.light(wx + face.d[0], wy + face.d[1], wz + face.d[2]);
                    let light = [sky as f32, blk as f32];
                    let mesh = if info.render == Render::Translucent { &mut out.translucent } else { &mut out.opaque };
                    let base = mesh.vertices.len() as u32;
                    for (c, uv) in face.corners.iter().zip(face.uv.iter()) {
                        // a superfície da água fica um pouco abaixo do topo do bloco
                        let cy = if info.render == Render::Translucent && c[1] == 1.0 { 0.875 } else { c[1] };
                        let (vcolor, vlight) = if smooth && info.render != Render::Translucent { smooth_vertex(world, registry, [wx, wy, wz], face.d, *c, color, light) } else { (color, light) };
                        mesh.vertices.push(Vertex {
                            pos: [wx as f32 + c[0], wy as f32 + cy, wz as f32 + c[2]],
                            uv: [if uv[0] { rect[2] } else { rect[0] }, if uv[1] { rect[3] } else { rect[1] }],
                            color: vcolor,
                            light: vlight,
                        });
                    }
                    mesh.indices.extend_from_slice(&[base, base + 1, base + 2, base, base + 2, base + 3]);
                }
            }
        }
    }
    out
}
