//! O desenho dos mobs: cada parte do modelo (`acf`) é um conjunto de caixas texturizadas (`ad`/`pv`) levadas até a pose do mob.
//! A cadeia de transformações é a de `RenderLiving`: posição, giro do corpo, tombo da morte, escala (-1, -1, 1) e a descida de 24 pixels.
use glam::{Mat4, Vec3};
use mcr_core::{
    mesh::Vertex,
    version::{GameVersion, MobModel, MobView, ModelPart},
};
use mcr_render::EntityDraw;

/// Cor da lã por índice de tinta (`ahe.a`), aproximada.
const FLEECE: [[f32; 3]; 16] = [
    [1.0, 1.0, 1.0],
    [0.85, 0.5, 0.2],
    [0.7, 0.3, 0.85],
    [0.4, 0.6, 0.85],
    [0.9, 0.9, 0.2],
    [0.5, 0.8, 0.1],
    [0.95, 0.5, 0.65],
    [0.3, 0.3, 0.3],
    [0.6, 0.6, 0.6],
    [0.3, 0.5, 0.6],
    [0.7, 0.4, 0.9],
    [0.2, 0.4, 0.8],
    [0.4, 0.3, 0.2],
    [0.4, 0.5, 0.2],
    [0.6, 0.2, 0.2],
    [0.1, 0.1, 0.1],
];

/// Os oito cantos de uma caixa e as seis faces (cantos, UV como em `ad.i[0..6]`).
fn box_quads(b: [f32; 6], tex: [i32; 2], inflate: f32, mirror: bool, tex_size: [f32; 2]) -> Vec<([Vec3; 4], [[f32; 2]; 4], Vec3)> {
    let (x0, y0, z0, w, h, d) = (b[0] - inflate, b[1] - inflate, b[2] - inflate, b[3] + inflate * 2.0, b[4] + inflate * 2.0, b[5] + inflate * 2.0);
    let (mut xa, mut xb) = (x0, x0 + w);
    if mirror {
        std::mem::swap(&mut xa, &mut xb);
    }
    let (y1, z1) = (y0 + h, z0 + d);
    let c = [
        Vec3::new(xa, y0, z0),
        Vec3::new(xb, y0, z0),
        Vec3::new(xb, y1, z0),
        Vec3::new(xa, y1, z0),
        Vec3::new(xa, y0, z1),
        Vec3::new(xb, y0, z1),
        Vec3::new(xb, y1, z1),
        Vec3::new(xa, y1, z1),
    ];
    // o tamanho da caixa original, sem engordar (as UVs seguem o tamanho de verdade)
    let (iw, ih, id) = (b[3], b[4], b[5]);
    let (u, v) = (tex[0] as f32, tex[1] as f32);
    let faces: [([usize; 4], f32, f32, f32, f32); 6] = [
        ([5, 1, 2, 6], u + id + iw, v + id, u + id + iw + id, v + id + ih),
        ([0, 4, 7, 3], u, v + id, u + id, v + id + ih),
        ([5, 4, 0, 1], u + id, v, u + id + iw, v + id),
        ([2, 3, 7, 6], u + id + iw, v + id, u + id + iw + iw, v),
        ([1, 0, 3, 2], u + id, v + id, u + id + iw, v + id + ih),
        ([4, 5, 6, 7], u + id + iw + id, v + id, u + id + iw + id + iw, v + id + ih),
    ];
    faces
        .into_iter()
        .map(|(idx, u1, v1, u2, v2)| {
            let mut p = [c[idx[0]], c[idx[1]], c[idx[2]], c[idx[3]]];
            let (ua, ub) = (u1, u2);
            if mirror {
                // `pv.a()`: a espelhada inverte a ordem dos vértices (cada um leva a sua UV)
                p.reverse();
            }
            let uv = [[ub / tex_size[0], v1 / tex_size[1]], [ua / tex_size[0], v1 / tex_size[1]], [ua / tex_size[0], v2 / tex_size[1]], [ub / tex_size[0], v2 / tex_size[1]]];
            let uv = if mirror { [uv[3], uv[2], uv[1], uv[0]] } else { uv };
            let n = (p[2] - p[1]).cross(p[0] - p[1]).normalize_or_zero();
            (p, uv, n)
        })
        .collect()
}

fn part_matrix(part: &ModelPart, pose: &mcr_core::version::PartPose) -> Mat4 {
    let pv = Vec3::new(part.pivot[0] + pose.offset[0], part.pivot[1] + pose.offset[1], part.pivot[2] + pose.offset[2]) / 16.0;
    Mat4::from_translation(pv) * Mat4::from_rotation_z(pose.rot[2]) * Mat4::from_rotation_y(pose.rot[1]) * Mat4::from_rotation_x(pose.rot[0])
}

fn shade(n: Vec3) -> f32 {
    // a luz do mundo vem de cima; o modelo fica com o eixo y de cabeça para baixo, então o "cima" do desenho é -y local
    let up = -n.y;
    if up > 0.5 {
        1.0
    } else if up < -0.5 {
        0.5
    } else if n.z.abs() > 0.5 {
        0.8
    } else {
        0.6
    }
}

/// Os desenhos de todos os mobs: um `EntityDraw` por textura. `tex_index(nome)` dá o índice da textura na interface.
pub fn build(views: &[MobView], models: &[MobModel], version: &dyn GameVersion, partial: f32, tex_index: &dyn Fn(&str) -> Option<usize>, registry: &mcr_core::block::BlockRegistry, atlas: &mcr_core::assets::Atlas) -> Vec<EntityDraw> {
    let mut cubes: Vec<Vertex> = Vec::new();
    let mut groups: Vec<(usize, Vec<Vertex>)> = Vec::new();
    let mut push = |tex: usize, quads: Vec<Vertex>| {
        if let Some(g) = groups.iter_mut().find(|g| g.0 == tex) {
            g.1.extend(quads);
        } else {
            groups.push((tex, quads));
        }
    };
    for v in views {
        if v.kind == 9 {
            // dinamite acesa: um cubo do bloco que pisca em branco a cada 5 tiques (`pq`)
            let at = |a: f64, b: f64| (a + (b - a) * partial as f64) as f32;
            let c = Vec3::new(at(v.prev[0], v.pos[0]) - 0.5, at(v.prev[1], v.pos[1]), at(v.prev[2], v.pos[2]) - 0.5);
            let flash = if (v.extra as i32 / 5) % 2 == 0 { 2.2 } else { 1.0 };
            let faces: [([f32; 3], [[f32; 3]; 4], usize); 6] = [
                ([0., 1., 0.], [[0., 1., 0.], [1., 1., 0.], [1., 1., 1.], [0., 1., 1.]], 0),
                ([0., 0., 1.], [[0., 1., 1.], [1., 1., 1.], [1., 0., 1.], [0., 0., 1.]], 3),
                ([0., 0., -1.], [[1., 1., 0.], [0., 1., 0.], [0., 0., 0.], [1., 0., 0.]], 2),
                ([1., 0., 0.], [[1., 1., 1.], [1., 1., 0.], [1., 0., 0.], [1., 0., 1.]], 5),
                ([-1., 0., 0.], [[0., 1., 0.], [0., 1., 1.], [0., 0., 1.], [0., 0., 0.]], 4),
                ([0., -1., 0.], [[0., 0., 1.], [1., 0., 1.], [1., 0., 0.], [0., 0., 0.]], 1),
            ];
            for (n, corners, slot) in faces {
                let shade = if n[1] > 0.5 { 1.0 } else if n[1] < -0.5 { 0.5 } else if n[2].abs() > 0.5 { 0.8 } else { 0.6 };
                let uv = atlas.uv.get(registry.tile(46, slot, 0) as usize).copied().unwrap_or([0.0; 4]);
                let uvs = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]];
                for k in 0..4 {
                    cubes.push(Vertex { pos: (c + Vec3::from(corners[k])).to_array(), uv: uvs[k], color: [shade * flash; 3], light: v.light });
                }
            }
            continue;
        }
        let Some(model) = models.get(v.kind as usize) else { continue };
        let Some(mut tex) = tex_index(model.texture) else { continue };
        if v.kind == 15 {
            // o lobo domado e o zangado têm textura própria (`aik.I()`)
            let bits = v.extra as i32;
            let name = if bits & 4 != 0 { Some("mob/wolf_tame.png") } else if bits & 2 != 0 { Some("mob/wolf_angry.png") } else { None };
            if let Some(t) = name.and_then(tex_index) {
                tex = t;
            }
        }
        let lerp = |a: f64, b: f64| (a + (b - a) * partial as f64) as f32;
        let pos = Vec3::new(lerp(v.prev[0], v.pos[0]), lerp(v.prev[1], v.pos[1]), lerp(v.prev[2], v.pos[2]));
        let poses = version.mob_pose(v, partial);
        let mut yaw = v.prev_body_yaw;
        let mut d = v.body_yaw - yaw;
        while d < -180.0 {
            d += 360.0;
        }
        while d >= 180.0 {
            d -= 360.0;
        }
        yaw += d * partial;
        let mut root;
        if v.kind == 8 {
            // a flecha: o eixo do modelo (x) segue a direção do voo
            let theta = (-yaw.to_radians().cos()).atan2(yaw.to_radians().sin());
            root = Mat4::from_translation(pos) * Mat4::from_rotation_y(theta) * Mat4::from_rotation_z(v.head_pitch.to_radians());
        } else if v.kind == 17 {
            // o carrinho (`pg`): inclina na subida (`head_pitch` leva o ângulo) e sacode ao levar golpe
            root = Mat4::from_translation(pos) * Mat4::from_rotation_y((180.0 - yaw).to_radians()) * Mat4::from_rotation_z((-v.head_pitch).to_radians()) * Mat4::from_scale(Vec3::new(-1.0, -1.0, 1.0));
            if v.hurt > 0 {
                root *= Mat4::from_rotation_x(((v.hurt as f32 * 0.9).sin() * v.hurt as f32 * 0.3).to_radians());
            }
        } else if v.kind == 16 {
            // o barco (`ru`): sem a descida de 1,5 dos seres vivos
            root = Mat4::from_translation(pos) * Mat4::from_rotation_y((180.0 - yaw).to_radians()) * Mat4::from_scale(Vec3::new(-1.0, -1.0, 1.0));
            if v.hurt > 0 {
                root *= Mat4::from_rotation_x(((v.hurt as f32 * 0.9).sin() * v.hurt as f32 * 0.3).to_radians());
            }
        } else {
            root = Mat4::from_translation(pos) * Mat4::from_rotation_y((180.0 - yaw).to_radians());
            if v.death > 0 {
                // `RenderLiving.a`: tomba de lado em 20 tiques
                let t = ((v.death as f32 + partial - 1.0) / 20.0 * 1.6).max(0.0).sqrt().min(1.0);
                root *= Mat4::from_rotation_z(t * 90f32.to_radians());
            }
            let mut scale = Vec3::new(-1.0, -1.0, 1.0);
            if v.kind == 6 && v.extra > 0.0 {
                // `ahh`/`pu`: o creeper incha e treme ao acender o pavio
                let s = v.extra.clamp(0.0, 1.0);
                let wobble = 1.0 + (s * 100.0).sin() * s * 0.01;
                let s2 = (s * s) * (s * s);
                scale = Vec3::new(-(1.0 + s2 * 0.4) * wobble, -(1.0 + s2 * 0.1) / wobble, (1.0 + s2 * 0.4) * wobble);
            }
            root *= Mat4::from_scale(scale) * Mat4::from_translation(Vec3::new(0.0, -1.5078125, 0.0));
        }
        let hurt = (v.hurt > 0 && v.kind < 16) || v.death > 0;
        let tint = if hurt { [1.0, 0.45, 0.45] } else { [1.0, 1.0, 1.0] };
        // o creeper pisca em branco enquanto o pavio queima
        let flash = if v.kind == 6 && v.extra > 0.0 && ((v.extra * 10.0) as i32) % 2 == 0 { 2.5 } else { 1.0 };
        let mut verts = Vec::new();
        for (i, part) in model.parts.iter().enumerate() {
            let pose = poses.get(i).copied().unwrap_or_default();
            if pose.hidden {
                continue;
            }
            let m = root * part_matrix(part, &pose);
            for (b, t, inflate, mirror) in &part.boxes {
                for (p, uv, n) in box_quads(*b, *t, *inflate, *mirror, model.tex_size) {
                    let s = shade(n);
                    let color = [tint[0] * s * flash, tint[1] * s * flash, tint[2] * s * flash];
                    for k in 0..4 {
                        verts.push(Vertex { pos: m.transform_point3(p[k] / 16.0).to_array(), uv: uv[k], color, light: v.light });
                    }
                }
            }
        }
        push(tex, verts);
        // `aae.a(aii, float)`: o bloco que o enderman carrega, à frente do corpo, girado 20° e 45° e em meio tamanho
        if v.kind == 10 && (v.extra as i32 & 0xFFFF) >= 16 {
            let bits = v.extra as i32 & 0xFFFF;
            let (id, meta) = ((bits / 16) as u16, (bits % 16) as u8);
            let m = root * Mat4::from_translation(Vec3::new(0.0, 0.6875, -0.75)) * Mat4::from_rotation_x(20f32.to_radians()) * Mat4::from_rotation_y(45f32.to_radians()) * Mat4::from_scale(Vec3::new(0.5, -0.5, 0.5));
            let tile_uv = |slot: usize| {
                let uv = atlas.uv.get(registry.tile(id, slot, meta) as usize).copied().unwrap_or([0.0; 4]);
                [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]]
            };
            if matches!(id, 37..=40) {
                // flores e cogumelos: dois planos cruzados
                let uvs = tile_uv(2);
                for (a, b) in [([-0.5f32, -0.5], [0.5f32, 0.5]), ([-0.5, 0.5], [0.5, -0.5])] {
                    let quad = [[a[0], 0.5, a[1]], [b[0], 0.5, b[1]], [b[0], -0.5, b[1]], [a[0], -0.5, a[1]]];
                    for order in [[0usize, 1, 2, 3], [1, 0, 3, 2]] {
                        for k in order {
                            cubes.push(Vertex { pos: m.transform_point3(Vec3::from(quad[k])).to_array(), uv: uvs[k], color: [1.0; 3], light: v.light });
                        }
                    }
                }
            } else {
                let faces: [([f32; 3], [[f32; 3]; 4], usize); 6] = [
                    ([0., 1., 0.], [[0., 1., 0.], [1., 1., 0.], [1., 1., 1.], [0., 1., 1.]], 0),
                    ([0., 0., 1.], [[0., 1., 1.], [1., 1., 1.], [1., 0., 1.], [0., 0., 1.]], 3),
                    ([0., 0., -1.], [[1., 1., 0.], [0., 1., 0.], [0., 0., 0.], [1., 0., 0.]], 2),
                    ([1., 0., 0.], [[1., 1., 1.], [1., 1., 0.], [1., 0., 0.], [1., 0., 1.]], 5),
                    ([-1., 0., 0.], [[0., 1., 0.], [0., 1., 1.], [0., 0., 1.], [0., 0., 0.]], 4),
                    ([0., -1., 0.], [[0., 0., 1.], [1., 0., 1.], [1., 0., 0.], [0., 0., 0.]], 1),
                ];
                for (n, corners, slot) in faces {
                    let shade = if n[1] > 0.5 { 1.0 } else if n[1] < -0.5 { 0.5 } else if n[2].abs() > 0.5 { 0.8 } else { 0.6 };
                    let uvs = tile_uv(slot);
                    // a escala com y negativo inverte a ordem dos cantos: desenha nos dois sentidos
                    for order in [[0usize, 1, 2, 3], [3, 2, 1, 0]] {
                        for k in order {
                            let p = Vec3::from(corners[k]) - Vec3::splat(0.5);
                            cubes.push(Vertex { pos: m.transform_point3(p).to_array(), uv: uvs[k], color: [shade * tint[0], shade * tint[1], shade * tint[2]], light: v.light });
                        }
                    }
                }
            }
        }
        // a lã da ovelha
        if let Some((name, parts)) = model.overlay.as_ref().filter(|_| !(v.kind == 2 && v.extra >= 16.0)) {
            if let Some(otex) = tex_index(name) {
                let fleece = FLEECE[(v.extra as usize % 16).min(15)];
                let mut verts = Vec::new();
                for (i, part) in parts.iter().enumerate() {
                    let pose = poses.get(i).copied().unwrap_or_default();
                    let m = root * part_matrix(part, &pose);
                    for (b, t, inflate, mirror) in &part.boxes {
                        for (p, uv, n) in box_quads(*b, *t, *inflate, *mirror, model.tex_size) {
                            let s = shade(n);
                            let color = [fleece[0] * tint[0] * s, fleece[1] * tint[1] * s, fleece[2] * tint[2] * s];
                            for k in 0..4 {
                                verts.push(Vertex { pos: m.transform_point3(p[k] / 16.0).to_array(), uv: uv[k], color, light: v.light });
                            }
                        }
                    }
                }
                push(otex, verts);
            }
        }
    }
    let mut out: Vec<EntityDraw> = groups.into_iter().map(|(tex, vertices)| EntityDraw { tex, vertices }).collect();
    if !cubes.is_empty() {
        out.push(EntityDraw { tex: 0, vertices: cubes });
    }
    out
}
