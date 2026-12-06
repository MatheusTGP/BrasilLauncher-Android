//! A mão e o item que o jogador segura na primeira pessoa. Porte de `n` (ItemRenderer), com o braço de `fa`/`acf`/`ad`/`pv`
//! (ModelBiped, ModelRenderer, ModelBox e TexturedQuad) e a iluminação de `rt.b()`. As transformações seguem a ordem do OpenGL
//! do original: cada `translate/rotate/scale` multiplica pela direita.
use glam::{Mat3, Mat4, Vec3};
use mcr_core::{
    assets::Atlas,
    block::{BlockRegistry, Tint},
    inventory::ItemStack,
    mesh::Vertex,
    version::{GameVersion, ItemIcon, Sheet},
};
use mcr_render::EntityDraw;

use crate::ui::{FACES, ITEMS_TEX, SKIN_TEX};

const PI: f32 = std::f32::consts::PI;

#[derive(Default)]
pub struct Hand {
    /// Tiques puxando o arco (0 = não está puxando).
    pub bow_pull: i32,
    /// O anzol está na água: a vara aparece curvada (`vi.a(dk, int)`: desenho + 16).
    pub rod_cast: bool,
    /// `n.b`: o item que a mão mostra agora (muda quando a mão termina de descer).
    shown: Option<ItemStack>,
    /// `n.g`: o espaço da barra que a mão mostra.
    shown_slot: usize,
    /// `n.c` / `n.d`: o quanto a mão está erguida (0 a 1) e o valor do tique anterior.
    equip: f32,
    prev_equip: f32,
    /// `vi.bH`, `vi.bI`, `nq.aL`, `nq.aK`: o balanço do braço (6 tiques).
    swinging: bool,
    swing_tick: i32,
    swing: f32,
    prev_swing: f32,
    /// `di.f/g` e `di.h/i`: o braço acompanha a câmera com atraso (graus do original).
    arm_yaw: f32,
    arm_pitch: f32,
    prev_arm_yaw: f32,
    prev_arm_pitch: f32,
}

fn same_item(a: Option<ItemStack>, b: Option<ItemStack>) -> bool {
    match (a, b) {
        (None, None) => true,
        (Some(a), Some(b)) => a.id == b.id && a.damage == b.damage,
        _ => false,
    }
}

impl Hand {
    /// `n.a()` + `nq.n()` + `di.e()`: um tique de jogo. `yaw`/`pitch` na convenção do original, em graus.
    pub fn tick(&mut self, held: Option<ItemStack>, slot: usize, yaw: f32, pitch: f32) {
        self.prev_equip = self.equip;
        let same = slot == self.shown_slot && same_item(held, self.shown);
        if same && held.is_some() {
            self.shown = held; // a mesma pilha com outra contagem
        }
        let target = if same { 1.0 } else { 0.0 };
        self.equip += (target - self.equip).clamp(-0.4, 0.4);
        if self.equip < 0.1 {
            self.shown = held;
            self.shown_slot = slot;
        }
        self.prev_swing = self.swing;
        if self.swinging {
            self.swing_tick += 1;
            if self.swing_tick >= 6 {
                self.swing_tick = 0;
                self.swinging = false;
            }
        } else {
            self.swing_tick = 0;
        }
        self.swing = self.swing_tick as f32 / 6.0;
        self.prev_arm_yaw = self.arm_yaw;
        self.prev_arm_pitch = self.arm_pitch;
        self.arm_pitch += (pitch - self.arm_pitch) * 0.5;
        self.arm_yaw += (yaw - self.arm_yaw) * 0.5;
    }

    /// `vi.ag()`: começa o balanço do braço (ao bater, quebrar ou colocar).
    pub fn swing(&mut self) {
        if !self.swinging || self.swing_tick >= 3 || self.swing_tick < 0 {
            self.swing_tick = -1;
            self.swinging = true;
        }
    }

    /// `n.c()`/`n.b()`: a mão desce de novo (ao reaparecer).
    pub fn reset(&mut self) {
        self.equip = 0.0;
    }

    /// `nq.d(partial)`.
    fn swing_at(&self, partial: f32) -> f32 {
        let mut d = self.swing - self.prev_swing;
        if d < 0.0 {
            d += 1.0;
        }
        self.prev_swing + d * partial
    }

    /// `n.a(float)`: tudo que a mão desenha, em coordenadas da câmera. `yaw`/`pitch` do original (graus) para a iluminação e o balanço.
    #[allow(clippy::too_many_arguments)]
    pub fn draw(&self, partial: f32, yaw: f32, pitch: f32, light: [f32; 2], version: &dyn GameVersion, atlas: &Atlas, registry: &BlockRegistry) -> Vec<EntityDraw> {
        let equip = self.prev_equip + (self.equip - self.prev_equip) * partial;
        let arm_pitch = self.prev_arm_pitch + (self.arm_pitch - self.prev_arm_pitch) * partial;
        let arm_yaw = self.prev_arm_yaw + (self.arm_yaw - self.prev_arm_yaw) * partial;
        let mut m = Mat4::IDENTITY;
        rot(&mut m, (pitch - arm_pitch) * 0.1, Vec3::X);
        rot(&mut m, (yaw - arm_yaw) * 0.1, Vec3::Y);
        let swing = self.swing_at(partial);
        let lights = Lights::new(yaw, pitch);
        let mut sheet = Sheets::default();
        match self.shown {
            Some(item) => {
                let sq = swing.sqrt();
                let a = (swing * PI).sin();
                let b = (sq * PI).sin();
                let s = 0.8;
                tr(&mut m, Vec3::new(-b * 0.4, (sq * PI * 2.0).sin() * 0.2, -a * 0.2));
                tr(&mut m, Vec3::new(0.7 * s, -0.65 * s - (1.0 - equip) * 0.6, -0.9 * s));
                rot(&mut m, 45.0, Vec3::Y);
                let c = (swing * swing * PI).sin();
                rot(&mut m, -c * 20.0, Vec3::Y);
                rot(&mut m, -b * 20.0, Vec3::Z);
                rot(&mut m, -b * 80.0, Vec3::X);
                sc(&mut m, 0.4);
                if version.hand_flip(item.id) {
                    rot(&mut m, 180.0, Vec3::Y);
                }
                let mut icon = None;
                if item.id == 261 && self.bow_pull > 0 {
                    // `n.a(float)`: puxando o arco, ele vem para o meio e estica com a força
                    rot(&mut m, -18.0, Vec3::Z);
                    rot(&mut m, -12.0, Vec3::Y);
                    rot(&mut m, -8.0, Vec3::X);
                    tr(&mut m, Vec3::new(-0.9, 0.2, 0.0));
                    let f = self.bow_pull as f32 - 1.0 + partial;
                    let f2 = ((f / 20.0) * (f / 20.0) + f / 20.0 * 2.0) / 3.0;
                    let f2 = f2.min(1.0);
                    if f2 > 0.1 {
                        tr(&mut m, Vec3::new(0.0, ((f - 0.1) * 1.3).sin() * 0.01 * (f2 - 0.1), 0.0));
                    }
                    tr(&mut m, Vec3::new(0.0, 0.0, f2 * 0.1));
                    rot(&mut m, -335.0, Vec3::Z);
                    rot(&mut m, -50.0, Vec3::Y);
                    tr(&mut m, Vec3::new(0.0, 0.5, 0.0));
                    m *= Mat4::from_scale(Vec3::new(1.0, 1.0, 1.0 + f2 * 0.2));
                    tr(&mut m, Vec3::new(0.0, -0.5, 0.0));
                    rot(&mut m, 50.0, Vec3::Y);
                    rot(&mut m, 335.0, Vec3::Z);
                    // `ahb.a(...)`: o desenho do arco muda com o tempo puxando
                    icon = Some(if self.bow_pull >= 18 { 133 } else if self.bow_pull > 13 { 117 } else { 101 });
                }
                if item.id == crate::fishing::ROD && self.rod_cast {
                    if let mcr_core::version::ItemIcon::Flat { index, .. } = version.item_icon(item.id, item.damage) {
                        icon = Some(index + 16);
                    }
                }
                item_model(&mut sheet, &m, item, light, &lights, version, atlas, registry, icon);
            }
            None => {
                let sq = swing.sqrt();
                let a = (swing * PI).sin();
                let b = (sq * PI).sin();
                let s = 0.8;
                tr(&mut m, Vec3::new(-b * 0.3, (sq * PI * 2.0).sin() * 0.4, -a * 0.4));
                tr(&mut m, Vec3::new(0.8 * s, -0.75 * s - (1.0 - equip) * 0.6, -0.9 * s));
                rot(&mut m, 45.0, Vec3::Y);
                let c = (swing * swing * PI).sin();
                rot(&mut m, b * 70.0, Vec3::Y);
                rot(&mut m, -c * 20.0, Vec3::Z);
                tr(&mut m, Vec3::new(-1.0, 3.6, 3.5));
                rot(&mut m, 120.0, Vec3::Z);
                rot(&mut m, 200.0, Vec3::X);
                rot(&mut m, -135.0, Vec3::Y);
                tr(&mut m, Vec3::new(5.6, 0.0, 0.0));
                arm(&mut sheet.skin, &m, light, &lights);
            }
        }
        sheet.finish()
    }
}

// ---- a pilha de matrizes do GL

fn tr(m: &mut Mat4, v: Vec3) {
    *m *= Mat4::from_translation(v);
}

fn rot(m: &mut Mat4, degrees: f32, axis: Vec3) {
    *m *= Mat4::from_axis_angle(axis, degrees.to_radians());
}

fn sc(m: &mut Mat4, s: f32) {
    *m *= Mat4::from_scale(Vec3::splat(s));
}

// ---- iluminação padrão dos itens (`rt.b()`)

struct Lights {
    /// `V⁻¹`: leva uma normal do espaço da câmera para o mundo das luzes (`glRotatef(pitch, X)`, `glRotatef(yaw, Y)`).
    to_world: Mat3,
    dirs: [Vec3; 2],
}

impl Lights {
    fn new(yaw: f32, pitch: f32) -> Self {
        let v = Mat3::from_rotation_x(pitch.to_radians()) * Mat3::from_rotation_y(yaw.to_radians());
        Self { to_world: v.transpose(), dirs: [Vec3::new(0.2, 1.0, -0.7).normalize(), Vec3::new(-0.2, 1.0, 0.7).normalize()] }
    }

    /// Brilho de uma face com a normal (já no espaço da câmera): ambiente 0,4 + duas luzes difusas de 0,6.
    fn shade(&self, normal_cam: Vec3) -> f32 {
        let n = (self.to_world * normal_cam).normalize_or_zero();
        (0.4 + self.dirs.iter().map(|d| n.dot(*d).max(0.0) * 0.6).sum::<f32>()).min(1.0)
    }
}

// ---- vértices por folha de textura

#[derive(Default)]
struct Sheets {
    terrain: Vec<Vertex>,
    items: Vec<Vertex>,
    skin: Vec<Vertex>,
}

impl Sheets {
    fn finish(self) -> Vec<EntityDraw> {
        vec![
            EntityDraw { tex: 0, vertices: self.terrain },
            EntityDraw { tex: ITEMS_TEX, vertices: self.items },
            EntityDraw { tex: SKIN_TEX, vertices: self.skin },
        ]
    }
}

/// Um quadrilátero: cantos no espaço do modelo, `uv` por canto, normal do modelo.
fn quad(out: &mut Vec<Vertex>, m: &Mat4, corners: [Vec3; 4], uv: [[f32; 2]; 4], normal: Vec3, tint: [f32; 3], light: [f32; 2], lights: &Lights) {
    let n = Mat3::from_mat4(*m) * normal;
    let shade = lights.shade(n);
    for k in 0..4 {
        let p = m.transform_point3(corners[k]);
        out.push(Vertex { pos: p.to_array(), uv: uv[k], color: [tint[0] * shade, tint[1] * shade, tint[2] * shade], light });
    }
}

/// `fa.j.a(0.0625)` do braço direito (`ModelBiped`): caixa de 4×12×4 em (-3, -2, -2), textura em (40, 16) de 64×32, girada 0,1 rad em Z
/// em torno de (-5, 2, 0), com escala 1/16.
fn arm(out: &mut Vec<Vertex>, m: &Mat4, light: [f32; 2], lights: &Lights) {
    let mut m = *m;
    tr(&mut m, Vec3::new(-5.0 * 0.0625, 2.0 * 0.0625, 0.0));
    rot(&mut m, 0.1 * (180.0 / PI), Vec3::Z);
    let (x0, y0, z0, w, h, d) = (-3.0f32, -2.0f32, -2.0f32, 4.0f32, 12.0f32, 4.0f32);
    let (x1, y1, z1) = (x0 + w, y0 + h, z0 + d);
    // `ad`: oito cantos; `fs(x, y, z)`
    let c = [
        Vec3::new(x0, y0, z0),
        Vec3::new(x1, y0, z0),
        Vec3::new(x1, y1, z0),
        Vec3::new(x0, y1, z0),
        Vec3::new(x0, y0, z1),
        Vec3::new(x1, y0, z1),
        Vec3::new(x1, y1, z1),
        Vec3::new(x0, y1, z1),
    ];
    let (u, v) = (40.0f32, 16.0f32);
    // (cantos, u1, v1, u2, v2) como em `ad.i[0..6]`
    let faces: [([usize; 4], f32, f32, f32, f32); 6] = [
        ([5, 1, 2, 6], u + d + w, v + d, u + d + w + d, v + d + h),
        ([0, 4, 7, 3], u, v + d, u + d, v + d + h),
        ([5, 4, 0, 1], u + d, v, u + d + w, v + d),
        ([2, 3, 7, 6], u + d + w, v + d, u + d + w + w, v),
        ([1, 0, 3, 2], u + d, v + d, u + d + w, v + d + h),
        ([4, 5, 6, 7], u + d + w + d, v + d, u + d + w + d + w, v + d + h),
    ];
    for (idx, u1, v1, u2, v2) in faces {
        let p: [Vec3; 4] = [c[idx[0]] * 0.0625, c[idx[1]] * 0.0625, c[idx[2]] * 0.0625, c[idx[3]] * 0.0625];
        // `pv(...)`: vértice 0 = (u2, v1), 1 = (u1, v1), 2 = (u1, v2), 3 = (u2, v2), em fração de 64×32
        let uv = [[u2 / 64.0, v1 / 32.0], [u1 / 64.0, v1 / 32.0], [u1 / 64.0, v2 / 32.0], [u2 / 64.0, v2 / 32.0]];
        // normal de `pv.a(cv, escala)`: (v2 - v1) × (v0 - v1)
        let normal = (p[2] - p[1]).cross(p[0] - p[1]).normalize_or_zero();
        quad(out, &m, p, uv, normal, [1.0; 3], light, lights);
    }
}

/// `n.a(nq, dk, int)`: o item na mão. Blocos cúbicos viram um cubo; o resto, uma folha com espessura.
#[allow(clippy::too_many_arguments)]
fn item_model(sheet: &mut Sheets, m: &Mat4, item: ItemStack, light: [f32; 2], lights: &Lights, version: &dyn GameVersion, atlas: &Atlas, registry: &BlockRegistry, icon: Option<u16>) {
    let shown = match icon {
        Some(index) => ItemIcon::Flat { sheet: Sheet::Items, index },
        None => version.item_icon(item.id, item.damage),
    };
    match shown {
        ItemIcon::None => {}
        ItemIcon::Cube { block, meta } => {
            let Some(info) = registry.get(block) else { return };
            for (n, corners, slot) in FACES.iter() {
                let tint = match (n[1] > 0.5, info.tint_top, info.tint_side) {
                    (true, Tint::Grass, _) => [0.57, 0.74, 0.35],
                    (true, Tint::Foliage, _) | (false, _, Tint::Foliage) => [0.28, 0.71, 0.09],
                    _ => [1.0; 3],
                };
                let uv = atlas.uv.get(registry.tile(block, *slot, meta) as usize).copied().unwrap_or([0.0; 4]);
                let uvs = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]];
                let pts = [0, 1, 2, 3].map(|k| Vec3::from(corners[k]) - Vec3::splat(0.5));
                quad(&mut sheet.terrain, m, pts, uvs, Vec3::from(*n), tint, light, lights);
            }
        }
        ItemIcon::Flat { sheet: which, index } => {
            let (target, rect) = match which {
                Sheet::Terrain => (&mut sheet.terrain, atlas.uv.get(index as usize).copied().unwrap_or([0.0; 4])),
                Sheet::Items => {
                    let (u, v) = ((index % 16) as f32 * 16.0, (index / 16) as f32 * 16.0);
                    (&mut sheet.items, [u / 256.0, v / 256.0, (u + 16.0) / 256.0, (v + 16.0) / 256.0])
                }
            };
            // `n.a(...)`: do ponto (0, -0,3, 0), 1,5× e girada (50° em Y, 335° em Z)
            let mut m = *m;
            tr(&mut m, Vec3::new(0.0, -0.3, 0.0));
            sc(&mut m, 1.5);
            rot(&mut m, 50.0, Vec3::Y);
            rot(&mut m, 335.0, Vec3::Z);
            tr(&mut m, Vec3::new(-0.9375, -0.0625, 0.0));
            // limites como no original: de 0 a 15,99 pixels de 16
            let (u_min, v_min) = (rect[0], rect[1]);
            let (u_max, v_max) = (rect[0] + (rect[2] - rect[0]) * 15.99 / 16.0, rect[1] + (rect[3] - rect[1]) * 15.99 / 16.0);
            extruded(target, &m, u_max, v_min, u_min, v_max, light, lights);
        }
    }
}

/// `n.a(cv, u2, v3, u4, v5)`: a folha de 1×1 com espessura 1/16 (a face da frente, a de trás e 16 fatias em cada lado).
#[allow(clippy::too_many_arguments)]
fn extruded(out: &mut Vec<Vertex>, m: &Mat4, u2: f32, v3: f32, u4: f32, v5: f32, light: [f32; 2], lights: &Lights) {
    let t = 0.0625f32;
    let w = [1.0f32; 3];
    let v = |x: f32, y: f32, z: f32| Vec3::new(x, y, z);
    quad(out, m, [v(0., 0., 0.), v(1., 0., 0.), v(1., 1., 0.), v(0., 1., 0.)], [[u2, v5], [u4, v5], [u4, v3], [u2, v3]], Vec3::Z, w, light, lights);
    quad(out, m, [v(0., 1., -t), v(1., 1., -t), v(1., 0., -t), v(0., 0., -t)], [[u2, v3], [u4, v3], [u4, v5], [u2, v5]], -Vec3::Z, w, light, lights);
    for i in 0..16 {
        let f = i as f32 / 16.0;
        let uu = u2 + (u4 - u2) * f - 0.001953125;
        let x = f;
        quad(out, m, [v(x, 0., -t), v(x, 0., 0.), v(x, 1., 0.), v(x, 1., -t)], [[uu, v5], [uu, v5], [uu, v3], [uu, v3]], -Vec3::X, w, light, lights);
    }
    for i in 0..16 {
        let f = i as f32 / 16.0;
        let uu = u2 + (u4 - u2) * f - 0.001953125;
        let x = f + 0.0625;
        quad(out, m, [v(x, 1., -t), v(x, 1., 0.), v(x, 0., 0.), v(x, 0., -t)], [[uu, v3], [uu, v3], [uu, v5], [uu, v5]], Vec3::X, w, light, lights);
    }
    for i in 0..16 {
        let f = i as f32 / 16.0;
        let vv = v5 + (v3 - v5) * f - 0.001953125;
        let y = f + 0.0625;
        quad(out, m, [v(0., y, 0.), v(1., y, 0.), v(1., y, -t), v(0., y, -t)], [[u2, vv], [u4, vv], [u4, vv], [u2, vv]], Vec3::Y, w, light, lights);
    }
    for i in 0..16 {
        let f = i as f32 / 16.0;
        let vv = v5 + (v3 - v5) * f - 0.001953125;
        let y = f;
        quad(out, m, [v(1., y, 0.), v(0., y, 0.), v(0., y, -t), v(1., y, -t)], [[u4, vv], [u2, vv], [u2, vv], [u4, vv]], -Vec3::Y, w, light, lights);
    }
}
