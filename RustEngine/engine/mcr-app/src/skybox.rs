//! Desenho do céu: o domo, o brilho do nascer/pôr do sol, o sol, a lua com fases e as estrelas. Porte de `ahd` (RenderGlobal.renderSky)
//! do 1.0, alimentado pelo [`SkyState`] da versão. Tudo é posto em volta da câmera (o céu não tem paralaxe).
use glam::{Mat3, Vec3};
use mcr_core::{jrandom::JavaRandom, version::SkyState};
use mcr_render::{SkyDraw, SkyVertex, UI_SOLID};

/// Índices de textura (ver `ui::UiAssets::textures`).
pub const SUN: usize = 7;
pub const MOON: usize = 8;

/// As direções e tamanhos das 1.500 estrelas (`ahd`: `Random(10842)`), calculadas uma vez.
pub struct Stars {
    quads: Vec<[Vec3; 4]>,
}

impl Stars {
    pub fn new() -> Self {
        let mut r = JavaRandom::new(10842);
        let mut quads = Vec::new();
        for _ in 0..1500 {
            let mut v = Vec3::new(r.next_float() * 2.0 - 1.0, r.next_float() * 2.0 - 1.0, r.next_float() * 2.0 - 1.0);
            let size = 0.25 + r.next_float() * 0.25;
            let len2 = v.length_squared();
            let roll = r.next_double() as f32 * std::f32::consts::PI * 2.0;
            if len2 < 1.0 && len2 > 0.01 {
                v = v.normalize() * 100.0;
                // base do quadrado perpendicular à direção, girada por `roll`
                let n = v.normalize();
                let helper = if n.y.abs() > 0.9 { Vec3::X } else { Vec3::Y };
                let a = n.cross(helper).normalize();
                let b = n.cross(a);
                let (s, c) = roll.sin_cos();
                let (u, w) = (a * c + b * s, b * c - a * s);
                quads.push([v + (-u - w) * size, v + (u - w) * size, v + (u + w) * size, v + (-u + w) * size]);
            }
        }
        Self { quads }
    }
}

fn quad(out: &mut Vec<SkyVertex>, p: [Vec3; 4], uv: [[f32; 2]; 4], color: [f32; 4], origin: Vec3) {
    let v = |i: usize| SkyVertex { pos: (origin + p[i]).to_array(), uv: uv[i], color };
    out.extend([v(0), v(1), v(2), v(0), v(2), v(3)]);
}

/// Monta o céu em volta de `camera`. `rain` ainda é 0.
pub fn build(state: &SkyState, camera: Vec3, stars: &Stars, have_textures: bool) -> Vec<SkyDraw> {
    let mut draws = Vec::new();

    // domo: o plano do céu a +16, de -384 a 384, na cor do céu
    let mut dome = Vec::new();
    let sc = [state.sky_color[0], state.sky_color[1], state.sky_color[2], 1.0];
    let mut x = -384.0f32;
    while x <= 384.0 {
        let mut z = -384.0f32;
        while z <= 384.0 {
            quad(&mut dome, [Vec3::new(x, 16.0, z), Vec3::new(x + 64.0, 16.0, z), Vec3::new(x + 64.0, 16.0, z + 64.0), Vec3::new(x, 16.0, z + 64.0)], [[0.0; 2]; 4], sc, camera);
            z += 64.0;
        }
        x += 64.0;
    }
    draws.push(SkyDraw { tex: UI_SOLID, additive: false, vertices: dome });

    // o sol e a lua giram em volta do eixo leste-oeste: Ry(-90°) · Rx(ângulo × 360°)
    let turn = Mat3::from_rotation_y(-std::f32::consts::FRAC_PI_2) * Mat3::from_rotation_x(state.celestial_angle * std::f32::consts::TAU);

    // brilho do horizonte ao nascer e pôr do sol: leque de 16 triângulos
    if let Some(c) = state.sunrise {
        let flip = if (state.celestial_angle * std::f32::consts::TAU).sin() < 0.0 { std::f32::consts::PI } else { 0.0 };
        let m = Mat3::from_rotation_x(std::f32::consts::FRAC_PI_2) * Mat3::from_rotation_z(flip) * Mat3::from_rotation_z(std::f32::consts::FRAC_PI_2);
        let mut fan = Vec::new();
        let center = SkyVertex { pos: (camera + m * Vec3::new(0.0, 100.0, 0.0)).to_array(), uv: [0.0; 2], color: c };
        let ring = |i: i32| {
            let a = i as f32 * std::f32::consts::TAU / 16.0;
            let (s, co) = a.sin_cos();
            SkyVertex { pos: (camera + m * Vec3::new(s * 120.0, co * 120.0, -co * 40.0 * c[3])).to_array(), uv: [0.0; 2], color: [c[0], c[1], c[2], 0.0] }
        };
        for i in 0..16 {
            fan.extend([center, ring(i), ring(i + 1)]);
        }
        draws.push(SkyDraw { tex: UI_SOLID, additive: false, vertices: fan });
    }

    // estrelas (só à noite)
    if state.star_brightness > 0.0 {
        let b = state.star_brightness;
        let mut v = Vec::new();
        for q in &stars.quads {
            quad(&mut v, [turn * q[0], turn * q[1], turn * q[2], turn * q[3]], [[0.0; 2]; 4], [b, b, b, b], camera);
        }
        draws.push(SkyDraw { tex: UI_SOLID, additive: true, vertices: v });
    }

    if have_textures {
        // sol: 60×60 a 100 de distância
        let s = 30.0;
        let sun = [Vec3::new(-s, 100.0, -s), Vec3::new(s, 100.0, -s), Vec3::new(s, 100.0, s), Vec3::new(-s, 100.0, s)];
        let mut v = Vec::new();
        quad(&mut v, sun.map(|p| turn * p), [[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]], [1.0; 4], camera);
        draws.push(SkyDraw { tex: SUN, additive: true, vertices: v });
        // lua: 40×40 do lado oposto, com a fase na grade 4×2 da textura
        let m = 20.0;
        let (col, row) = (state.moon_phase % 4, state.moon_phase / 4 % 2);
        let (u0, v0, u1, v1) = (col as f32 / 4.0, row as f32 / 2.0, (col + 1) as f32 / 4.0, (row + 1) as f32 / 2.0);
        let moon = [Vec3::new(-m, -100.0, m), Vec3::new(m, -100.0, m), Vec3::new(m, -100.0, -m), Vec3::new(-m, -100.0, -m)];
        let mut v = Vec::new();
        quad(&mut v, moon.map(|p| turn * p), [[u1, v1], [u0, v1], [u0, v0], [u1, v0]], [1.0; 4], camera);
        draws.push(SkyDraw { tex: MOON, additive: true, vertices: v });
    }
    draws
}

/// Índice de textura das nuvens (ver `ui::UiAssets::textures`).
pub const CLOUDS: usize = 9;

fn tri_quad(out: &mut Vec<SkyVertex>, p: [Vec3; 4], uv: [[f32; 2]; 4], color: [f32; 4]) {
    let v = |i: usize| SkyVertex { pos: p[i].to_array(), uv: uv[i], color };
    out.extend([v(0), v(1), v(2), v(0), v(2), v(3)]);
}

/// As nuvens (`afv.b` rápidas, `afv.c` detalhadas): `ticks` é o relógio das nuvens (tiques + parcial), que as faz andar a 0,03 bloco por
/// tique. As detalhadas são uma grade de 8×8 células de 96 blocos com a espessura de 4 e as laterais em tiras de um texel: o formato
/// vem da transparência da própria textura.
pub fn clouds(state: &SkyState, camera: Vec3, ticks: f32, fancy: bool) -> SkyDraw {
    let mut v: Vec<SkyVertex> = Vec::new();
    let [r, g, b] = state.cloud_color;
    let rel_y = state.cloud_height - camera.y + 0.33;
    if !fancy {
        // nuvens rápidas: um plano só, células de 32, textura a 1/2048 por bloco
        let k = 4.8828125e-4f32;
        let mut cx = camera.x as f64 + ticks as f64 * 0.03;
        let mut cz = camera.z as f64;
        cx -= (cx / 2048.0).floor() * 2048.0;
        cz -= (cz / 2048.0).floor() * 2048.0;
        let (u, w) = (cx as f32 * k, cz as f32 * k);
        let step = 32;
        let mut x = -step * 8;
        while x < step * 8 {
            let mut z = -step * 8;
            while z < step * 8 {
                let (x0, x1, z0, z1) = (x as f32, (x + step) as f32, z as f32, (z + step) as f32);
                let o = camera;
                tri_quad(
                    &mut v,
                    [Vec3::new(o.x + x0, o.y + rel_y, o.z + z1), Vec3::new(o.x + x1, o.y + rel_y, o.z + z1), Vec3::new(o.x + x1, o.y + rel_y, o.z + z0), Vec3::new(o.x + x0, o.y + rel_y, o.z + z0)],
                    [[x0 * k + u, z1 * k + w], [x1 * k + u, z1 * k + w], [x1 * k + u, z0 * k + w], [x0 * k + u, z0 * k + w]],
                    [r, g, b, 0.8],
                );
                z += step;
            }
            x += step;
        }
        return SkyDraw { tex: CLOUDS, additive: false, vertices: v };
    }
    // nuvens detalhadas
    let k = 0.00390625f32;
    let mut sx = (camera.x as f64 + ticks as f64 * 0.03) / 12.0;
    let mut sz = camera.z as f64 / 12.0 + 0.33;
    sx -= (sx / 2048.0).floor() * 2048.0;
    sz -= (sz / 2048.0).floor() * 2048.0;
    let (u_off, v_off) = (sx.floor() as f32 * k, sz.floor() as f32 * k);
    let (fx, fz) = ((sx - sx.floor()) as f32, (sz - sz.floor()) as f32);
    let (cell, thick, eps) = (8.0f32, 4.0f32, 9.765625e-4f32);
    let o = camera;
    // posição no mundo a partir das coordenadas da grade (x e z escalados por 12, y não)
    let w = |gx: f32, y: f32, gz: f32| Vec3::new(o.x + gx * 12.0, o.y + y, o.z + gz * 12.0);
    for ix in -3..=4i32 {
        for iz in -3..=4i32 {
            let (cx, cz) = (ix as f32 * cell, iz as f32 * cell);
            let (px, pz) = (cx - fx, cz - fz);
            let uv = |a: f32, b2: f32| [a * k + u_off, b2 * k + v_off];
            if rel_y > -thick - 1.0 {
                tri_quad(&mut v, [w(px, rel_y, pz + cell), w(px + cell, rel_y, pz + cell), w(px + cell, rel_y, pz), w(px, rel_y, pz)], [uv(cx, cz + cell), uv(cx + cell, cz + cell), uv(cx + cell, cz), uv(cx, cz)], [r * 0.7, g * 0.7, b * 0.7, 0.8]);
            }
            if rel_y <= thick + 1.0 {
                let y = rel_y + thick - eps;
                tri_quad(&mut v, [w(px, y, pz + cell), w(px + cell, y, pz + cell), w(px + cell, y, pz), w(px, y, pz)], [uv(cx, cz + cell), uv(cx + cell, cz + cell), uv(cx + cell, cz), uv(cx, cz)], [r, g, b, 0.8]);
            }
            let side = [r * 0.9, g * 0.9, b * 0.9, 0.8];
            for i in 0..8 {
                let t = i as f32;
                if ix > -1 {
                    let x = px + t;
                    tri_quad(&mut v, [w(x, rel_y, pz + cell), w(x, rel_y + thick, pz + cell), w(x, rel_y + thick, pz), w(x, rel_y, pz)], [uv(cx + t + 0.5, cz + cell), uv(cx + t + 0.5, cz + cell), uv(cx + t + 0.5, cz), uv(cx + t + 0.5, cz)], side);
                }
                if ix <= 1 {
                    let x = px + t + 1.0 - eps;
                    tri_quad(&mut v, [w(x, rel_y, pz + cell), w(x, rel_y + thick, pz + cell), w(x, rel_y + thick, pz), w(x, rel_y, pz)], [uv(cx + t + 0.5, cz + cell), uv(cx + t + 0.5, cz + cell), uv(cx + t + 0.5, cz), uv(cx + t + 0.5, cz)], side);
                }
            }
            let side_z = [r * 0.8, g * 0.8, b * 0.8, 0.8];
            for i in 0..8 {
                let t = i as f32;
                if iz > -1 {
                    let z = pz + t;
                    tri_quad(&mut v, [w(px, rel_y + thick, z), w(px + cell, rel_y + thick, z), w(px + cell, rel_y, z), w(px, rel_y, z)], [uv(cx, cz + t + 0.5), uv(cx + cell, cz + t + 0.5), uv(cx + cell, cz + t + 0.5), uv(cx, cz + t + 0.5)], side_z);
                }
                if iz <= 1 {
                    let z = pz + t + 1.0 - eps;
                    tri_quad(&mut v, [w(px, rel_y + thick, z), w(px + cell, rel_y + thick, z), w(px + cell, rel_y, z), w(px, rel_y, z)], [uv(cx, cz + t + 0.5), uv(cx + cell, cz + t + 0.5), uv(cx + cell, cz + t + 0.5), uv(cx, cz + t + 0.5)], side_z);
                }
            }
        }
    }
    SkyDraw { tex: CLOUDS, additive: false, vertices: v }
}
