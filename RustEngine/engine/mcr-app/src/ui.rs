//! Interface do jogo (HUD) do 1.0: barra de itens, mira, corações, fome e contagens, desenhada do jeito do original.
//! Portado de `qd` (GuiIngame), `ef` (ScaledResolution), `iw` (RenderItem) e `abe` (FontRenderer). As texturas vêm do jar do jogador.
use glam::{Mat4, Vec3};
use mcr_core::{
    assets::{Atlas, Image, Jar},
    block::{BlockRegistry, Tint},
    inventory::Inventory,
    version::{GameVersion, ItemIcon, Sheet},
};
use mcr_render::UiQuad;

/// Índices de textura de [`mcr_render::Renderer::set_ui_textures`] (0 é o atlas de blocos).
const GUI: usize = 1;
const ICONS: usize = 2;
const FONT: usize = 3;
const ITEMS: usize = 4;
const INVENTORY: usize = 5;
const CRAFTING: usize = 6;
const CONTAINER: usize = 10;
const FURNACE: usize = 11;
pub const ITEMS_TEX: usize = ITEMS;
/// A skin do jogador (`mob/char.png`, 64×32): o braço da primeira pessoa.
pub const SKIN_TEX: usize = 12;
/// `title/mclogo.png` e as seis faces (já desfocadas) do panorama do menu principal.
const LOGO: usize = 13;
/// `gui/background.png`: o ladrilho de terra dos menus sem mundo atrás.
const BACKGROUND: usize = 20;
pub const PANORAMA_TEX: usize = 14;

pub struct UiAssets {
    gui: Image,
    icons: Image,
    font: Image,
    items: Image,
    inventory: Image,
    crafting: Image,
    sun: Image,
    moon: Image,
    clouds: Image,
    container: Image,
    furnace: Image,
    skin: Image,
    logo: Image,
    background: Image,
    panorama: Vec<Image>,
    /// `title/splashes.txt`.
    pub splashes: Vec<String>,
    /// As texturas dos mobs lidas do jar (nome no jar, imagem), a partir do índice 21.
    mob_images: Vec<(String, Image)>,
    /// `abe.d`: largura de cada caractere (em pixels da interface).
    glyph_width: [u8; 256],
}

impl UiAssets {
    /// Lê as quatro folhas do jar; `None` se faltar alguma (então não há HUD, só a mira de linhas).
    pub fn load(jar: &mut Jar, mob_textures: &[&str]) -> Option<Self> {
        let gui = jar.read_png("gui/gui.png")?;
        let icons = jar.read_png("gui/icons.png")?;
        let font = jar.read_png("font/default.png")?;
        let items = jar.read_png("gui/items.png")?;
        let inventory = jar.read_png("gui/inventory.png")?;
        let crafting = jar.read_png("gui/crafting.png")?;
        let sun = jar.read_png("terrain/sun.png")?;
        let moon = jar.read_png("terrain/moon_phases.png")?;
        let clouds = jar.read_png("environment/clouds.png")?;
        let container = jar.read_png("gui/container.png")?;
        let furnace = jar.read_png("gui/furnace.png")?;
        let skin = jar.read_png("mob/char.png")?;
        let logo = jar.read_png("title/mclogo.png")?;
        let background = jar.read_png("gui/background.png")?;
        let mut panorama = Vec::new();
        for i in 0..6 {
            let mut face = jar.read_png(&format!("title/bg/panorama{i}.png"))?;
            crate::title::blur(&mut face);
            panorama.push(face);
        }
        let mob_images: Vec<(String, Image)> = mob_textures.iter().filter_map(|n| jar.read_png(n).map(|i| (n.to_string(), i))).collect();
        let splashes = jar.read("title/splashes.txt").map(|b| crate::title::parse_splashes(&b)).unwrap_or_default();
        let glyph_width = glyph_widths(&font);
        Some(Self { gui, icons, font, items, inventory, crafting, sun, moon, clouds, container, furnace, skin, logo, background, panorama, splashes, mob_images, glyph_width })
    }

    /// Na ordem dos índices `GUI`, `ICONS`, `FONT`, `ITEMS`.
    pub fn textures(&self) -> Vec<&Image> {
        let mut v = vec![&self.gui, &self.icons, &self.font, &self.items, &self.inventory, &self.crafting, &self.sun, &self.moon, &self.clouds, &self.container, &self.furnace, &self.skin, &self.logo];
        v.extend(self.panorama.iter());
        v.push(&self.background);
        v.extend(self.mob_images.iter().map(|(_, i)| i));
        v
    }

    /// `abe.a(String)`: largura do texto.
    fn text_width(&self, text: &str) -> i32 {
        text.bytes().filter(|b| (32..127).contains(b)).map(|b| self.glyph_width[b as usize] as i32).sum()
    }
}

/// `abe.<init>`: a largura de cada caractere é a última coluna com pixel (na folha 128×128, células de 8×8) mais 2; o espaço vale 4.
fn glyph_widths(font: &Image) -> [u8; 256] {
    let mut widths = [0u8; 256];
    let cell = (font.width / 16).max(1) as usize; // 8 na folha original; maior com pacote de texturas HD
    for code in 0..256usize {
        let (col, row) = (code % 16, code / 16);
        let mut last: i32 = 7;
        'columns: while last >= 0 {
            // coluna `last` na escala original: confere todas as linhas dos pixels correspondentes
            for py in 0..8usize {
                for sx in 0..cell / 8 {
                    for sy in 0..cell / 8 {
                        let x = col * cell + last as usize * (cell / 8) + sx;
                        let y = row * cell + py * (cell / 8) + sy;
                        if font.rgba[(y * font.width as usize + x) * 4 + 2] > 0 {
                            break 'columns; // `abe` olha o canal azul
                        }
                    }
                }
            }
            last -= 1;
        }
        if code == 32 {
            last = 2;
        }
        widths[code] = (last + 2) as u8;
    }
    widths
}

/// `ef`: o maior fator inteiro de escala tal que a tela escalada ainda tenha pelo menos 320×240 (opção "automático").
/// A opção "GUI Scale" (`ki.O`): 0 automático, 1 pequeno, 2 normal, 3 grande.
static GUI_SCALE_OPTION: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0);

pub fn set_gui_scale_option(option: i32) {
    GUI_SCALE_OPTION.store(option.clamp(0, 3) as u32, std::sync::atomic::Ordering::Relaxed);
}

pub fn gui_scale(width: u32, height: u32) -> u32 {
    let option = GUI_SCALE_OPTION.load(std::sync::atomic::Ordering::Relaxed);
    let cap = if option == 0 { 1000 } else { option };
    let mut c = 1u32;
    while c < cap && width / (c + 1) >= 320 && height / (c + 1) >= 240 {
        c += 1;
    }
    c
}

struct Painter<'a> {
    assets: &'a UiAssets,
    scale: f32,
    out: &'a mut Vec<UiQuad>,
}

impl Painter<'_> {
    /// `ht.b(x, y, u, v, w, h)`: um pedaço de uma folha de 256×256, em coordenadas da interface.
    fn blit(&mut self, tex: usize, x: i32, y: i32, u: i32, v: i32, w: i32, h: i32) {
        let s = self.scale;
        let uv = [u as f32 / 256.0, v as f32 / 256.0, (u + w) as f32 / 256.0, (v + h) as f32 / 256.0];
        self.out.push(UiQuad::rect(x as f32 * s, y as f32 * s, (x + w) as f32 * s, (y + h) as f32 * s, uv, [1.0; 4], tex));
    }

    /// `abe.a(String, x, y, color, shadow)`: texto de uma linha; `shadow` o desenha escuro e deslocado de 1.
    fn text(&mut self, text: &str, x: i32, y: i32, color: u32) {
        self.text_pass(text, x + 1, y + 1, (color & 0xFCFCFC) >> 2);
        self.text_pass(text, x, y, color);
    }

    fn text_pass(&mut self, text: &str, x: i32, y: i32, rgb: u32) {
        let c = [(rgb >> 16 & 0xFF) as f32 / 255.0, (rgb >> 8 & 0xFF) as f32 / 255.0, (rgb & 0xFF) as f32 / 255.0, 1.0];
        let s = self.scale;
        let mut pen = x;
        for b in text.bytes().filter(|b| (32..127).contains(b)) {
            let (u, v) = ((b as usize % 16 * 8) as f32, (b as usize / 16 * 8) as f32);
            // o original usa 7,99 para não vazar para o glifo vizinho
            let uv = [u / 128.0, v / 128.0, (u + 7.99) / 128.0, (v + 7.99) / 128.0];
            self.out.push(UiQuad::rect(pen as f32 * s, y as f32 * s, (pen as f32 + 7.99) * s, (y as f32 + 7.99) * s, uv, c, FONT));
            pen += self.assets.glyph_width[b as usize] as i32;
        }
    }
}

/// O que o HUD mostra do jogador. Vida, fome e ar ainda não têm sistema próprio: aparecem cheios.
pub struct HudState<'a> {
    /// No criativo (`c.a()` falso) o jogo não desenha vida, fome, armadura, bolhas nem experiência.
    pub creative: bool,
    /// Nível e fração da barra de experiência.
    pub xp: (i32, f32),
    /// Pontos de armadura (0 a 20): a fileira de peitorais acima da vida.
    pub armor: i32,
    pub inventory: &'a Inventory,
    pub health: i32,
    pub food: i32,
    /// ar restante (300 = cheio) e se a cabeça está na água (mostra as bolhas)
    pub air: i32,
    pub underwater: bool,
    /// `vi.aL()`: tiques deitado (0 a 100) e, depois de acordar, 100 a 110 enquanto a tela clareia.
    pub sleep: i32,
}

/// `qd.a(...)`: monta todos os quadriláteros da interface para uma janela de `width`×`height` pixels.
pub fn build(assets: &UiAssets, width: u32, height: u32, state: &HudState, version: &dyn GameVersion, atlas: &Atlas, registry: &BlockRegistry, out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height);
    let (w, h) = ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32);
    let mut p = Painter { assets, scale: c as f32, out };

    // barra e quadro de seleção
    p.blit(GUI, w / 2 - 91, h - 22, 0, 0, 182, 22);
    p.blit(GUI, w / 2 - 91 - 1 + state.inventory.selected as i32 * 20, h - 22 - 1, 0, 22, 24, 22);

    // mira: mistura de inversão
    let before = p.out.len();
    p.blit(ICONS, w / 2 - 7, h / 2 - 7, 0, 0, 16, 16);
    for q in &mut p.out[before..] {
        q.invert = true;
    }

    // barra de experiência (`qd`): sobre a barra de itens, com o nível em verde
    {
        let (level, frac) = state.xp;
        if !state.creative && (level > 0 || frac > 0.0) {
            p.blit(ICONS, w / 2 - 91, h - 29, 0, 64, 182, 5);
            let full = (frac * 183.0) as i32;
            if full > 0 {
                p.blit(ICONS, w / 2 - 91, h - 29, 0, 69, full.min(182), 5);
            }
            if level > 0 {
                let text = level.to_string();
                let tw = p.assets.text_width(&text);
                let x = w / 2 - tw / 2;
                let y = h - 35;
                for (dx, dy) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
                    p.text_pass(&text, x + dx, y + dy, 0);
                }
                p.text_pass(&text, x, y, 0x80FF20);
            }
        }
    }
    // vida (esquerda) e fome (direita), cheias: ainda não há dano nem fome
    let (left, right) = (w / 2 - 91, w / 2 + 91);
    let row = h - 39;
    if state.armor > 0 && !state.creative {
        for i in 0..10 {
            let x = left + i * 8;
            let u = if i * 2 + 1 < state.armor { 34 } else if i * 2 + 1 == state.armor { 25 } else { 16 };
            p.blit(ICONS, x, row - 10, u, 9, 9, 9);
        }
    }
    for i in 0..if state.creative { 0 } else { 10 } {
        let x = left + i * 8;
        p.blit(ICONS, x, row, 16, 0, 9, 9); // fundo
        if i * 2 + 1 < state.health {
            p.blit(ICONS, x, row, 52, 0, 9, 9);
        } else if i * 2 + 1 == state.health {
            p.blit(ICONS, x, row, 61, 0, 9, 9);
        }
        let fx = right - i * 8 - 9;
        p.blit(ICONS, fx, row, 16, 27, 9, 9);
        if i * 2 + 1 < state.food {
            p.blit(ICONS, fx, row, 52, 27, 9, 9);
        } else if i * 2 + 1 == state.food {
            p.blit(ICONS, fx, row, 61, 27, 9, 9);
        }
    }

    // bolhas de ar (`qd`: só com a cabeça na água): cheias e estouradas, da direita para a esquerda, acima da fome
    if state.underwater && !state.creative {
        let full = (((state.air - 2) as f64) * 10.0 / 300.0).ceil() as i32;
        let popped = ((state.air as f64) * 10.0 / 300.0).ceil() as i32 - full;
        for i in 0..(full + popped).max(0) {
            let (u, _) = if i < full { (16, 0) } else { (25, 0) };
            p.blit(ICONS, right - i * 8 - 9, row - 10, u, 18, 9, 9);
        }
    }

    // itens da barra: ícone e, depois, a contagem por cima de todos
    let mut counts: Vec<(String, i32, i32)> = Vec::new();
    for i in 0..9 {
        let Some(stack) = state.inventory.slots[i] else { continue };
        let (x, y) = (w / 2 - 90 + i as i32 * 20 + 2, h - 16 - 3);
        draw_icon(&mut p, version.item_icon(stack.id, stack.damage), x, y, atlas, registry);
        if stack.count > 1 {
            counts.push((stack.count.to_string(), x, y));
        }
    }
    for (text, x, y) in counts {
        let width = p.assets.text_width(&text);
        p.text(&text, x + 19 - 2 - width, y + 6 + 3, 0xFFFFFF);
    }
    // `qd.a(...)`: dormindo, a tela escurece até 220/255 em 100 tiques e clareia em 10 ao acordar (cor 0x101020)
    if state.sleep > 0 {
        let mut f = state.sleep as f32 / 100.0;
        if f > 1.0 {
            f = 1.0 - (state.sleep - 100) as f32 / 10.0;
        }
        let a = (220.0 * f) as i32 as f32 / 255.0;
        let k = 0x10 as f32 / 255.0;
        p.out.push(UiQuad::rect(0.0, 0.0, width as f32, height as f32, [0.0; 4], [k, k, 0x20 as f32 / 255.0, a], mcr_render::UI_SOLID));
    }
}

/// Faces do cubo unitário: normal, 4 vértices (u0v0, u1v0, u1v1, u0v1) e o tile (índice em `BlockInfo::tiles`: topo, base, norte, sul, oeste, leste).
pub(crate) const FACES: [([f32; 3], [[f32; 3]; 4], usize); 6] = [
    ([0.0, 1.0, 0.0], [[0., 1., 0.], [1., 1., 0.], [1., 1., 1.], [0., 1., 1.]], 0),
    ([0.0, 0.0, 1.0], [[0., 1., 1.], [1., 1., 1.], [1., 0., 1.], [0., 0., 1.]], 3),
    ([0.0, 0.0, -1.0], [[1., 1., 0.], [0., 1., 0.], [0., 0., 0.], [1., 0., 0.]], 2),
    ([1.0, 0.0, 0.0], [[1., 1., 1.], [1., 1., 0.], [1., 0., 0.], [1., 0., 1.]], 5),
    ([-1.0, 0.0, 0.0], [[0., 1., 0.], [0., 1., 1.], [0., 0., 1.], [0., 0., 0.]], 4),
    ([0.0, -1.0, 0.0], [[0., 0., 1.], [1., 0., 1.], [1., 0., 0.], [0., 0., 0.]], 1),
];

/// `iw.a(...)`: o ícone de um item na posição (x, y) (canto do quadrado de 16×16).
fn draw_icon(p: &mut Painter, icon: ItemIcon, x: i32, y: i32, atlas: &Atlas, registry: &BlockRegistry) {
    let s = p.scale;
    match icon {
        ItemIcon::None => {}
        ItemIcon::Flat { sheet, index } => {
            let (tex, uv) = match sheet {
                Sheet::Terrain => (0, atlas.uv.get(index as usize).copied().unwrap_or([0.0; 4])),
                Sheet::Items => {
                    let (u, v) = ((index % 16) as f32 * 16.0, (index / 16) as f32 * 16.0);
                    (ITEMS, [u / 256.0, v / 256.0, (u + 16.0) / 256.0, (v + 16.0) / 256.0])
                }
            };
            p.out.push(UiQuad::rect(x as f32 * s, y as f32 * s, (x + 16) as f32 * s, (y + 16) as f32 * s, uv, [1.0; 4], tex));
        }
        ItemIcon::Cube { block, meta } => {
            let Some(info) = registry.get(block) else { return };
            // a cadeia de transformações de `iw.a`: GL multiplica da esquerda para a direita, o vértice entra pela direita
            let m = Mat4::from_translation(Vec3::new((x - 2) as f32, (y + 3) as f32, -3.0))
                * Mat4::from_scale(Vec3::splat(10.0))
                * Mat4::from_translation(Vec3::new(1.0, 0.5, 1.0))
                * Mat4::from_scale(Vec3::new(1.0, 1.0, -1.0))
                * Mat4::from_rotation_x(210f32.to_radians())
                * Mat4::from_rotation_y(45f32.to_radians())
                * Mat4::from_rotation_y(-90f32.to_radians())
                * Mat4::from_translation(Vec3::splat(-0.5));
            let normal_matrix = glam::Mat3::from_mat4(m);
            let mut visible: Vec<(f32, usize)> = Vec::new();
            for (i, (n, _, _)) in FACES.iter().enumerate().take(5) {
                let t = normal_matrix * Vec3::from(*n);
                if t.z > 0.0 {
                    visible.push((t.x, i));
                }
            }
            // a de cima é a mais clara; das laterais, a da esquerda é mais clara que a da direita
            visible.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
            let leftmost_side = visible.iter().find(|(_, i)| *i != 0).map(|(_, i)| *i);
            for &(_, i) in &visible {
                let (_, corners, tile_slot) = FACES[i];
                let shade = if i == 0 { 1.0 } else if Some(i) == leftmost_side { 0.8 } else { 0.6 };
                let tint = match (i == 0, info.tint_top, info.tint_side) {
                    (true, Tint::Grass, _) => [0.57, 0.74, 0.35],
                    (true, Tint::Foliage, _) | (false, _, Tint::Foliage) => [0.28, 0.71, 0.09],
                    _ => [1.0; 3],
                };
                let uv = atlas.uv.get(registry.tile(block, tile_slot, meta) as usize).copied().unwrap_or([0.0; 4]);
                let uvs = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]];
                let mut pts = [[0.0f32; 2]; 4];
                for (k, c) in corners.iter().enumerate() {
                    let q = m.transform_point3(Vec3::from(*c));
                    pts[k] = [q.x * s, q.y * s];
                }
                p.out.push(UiQuad { p: pts, uv: uvs, color: [tint[0] * shade, tint[1] * shade, tint[2] * shade, 1.0], tex: 0, invert: false });
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scale_matches_the_original_rule() {
        assert_eq!(gui_scale(854, 480), 2); // 854/2 >= 320 e 480/2 >= 240; com 3 já não cabe
        assert_eq!(gui_scale(1920, 1080), 4);
        assert_eq!(gui_scale(320, 240), 1);
        assert_eq!(gui_scale(100, 100), 1);
    }
}

/// `iw.a(ih, ...)`: os itens soltos no mundo. Blocos viram cubinhos de 0,25 girando; o resto é um quadrado de 0,5 virado para a câmera.
/// Os dois balançam (`sin((idade + parcial) / 10 + giro) * 0,1 + 0,1`).
pub fn dropped_draws(views: &[mcr_core::version::DroppedView], partial: f32, cam_right: Vec3, version: &dyn GameVersion, atlas: &Atlas, registry: &BlockRegistry) -> Vec<mcr_render::EntityDraw> {
    use mcr_core::mesh::Vertex;
    let mut terrain: Vec<Vertex> = Vec::new();
    let mut items: Vec<Vertex> = Vec::new();
    let right = Vec3::new(cam_right.x, 0.0, cam_right.z).normalize_or_zero();
    for v in views {
        let p = |i: usize| (v.prev[i] + (v.pos[i] - v.prev[i]) * partial as f64) as f32;
        let age = v.age as f32 + partial;
        let bob = ((age / 10.0 + v.spin).sin()) * 0.1 + 0.1;
        let center = Vec3::new(p(0), p(1) + bob, p(2));
        match version.item_icon(v.stack.id, v.stack.damage) {
            ItemIcon::None => {}
            ItemIcon::Cube { block, meta } => {
                let Some(info) = registry.get(block) else { continue };
                let turn = glam::Quat::from_rotation_y((age / 20.0 + v.spin) * -1.0);
                for (n, corners, slot) in FACES.iter() {
                    let shade = match n {
                        [_, y, _] if *y > 0.5 => 1.0,
                        [_, y, _] if *y < -0.5 => 0.5,
                        [_, _, z] if z.abs() > 0.5 => 0.8,
                        _ => 0.6,
                    };
                    let tint = match (n[1] > 0.5, info.tint_top, info.tint_side) {
                        (true, Tint::Grass, _) => [0.57, 0.74, 0.35],
                        (true, Tint::Foliage, _) | (false, _, Tint::Foliage) => [0.28, 0.71, 0.09],
                        _ => [1.0; 3],
                    };
                    let uv = atlas.uv.get(registry.tile(block, *slot, meta) as usize).copied().unwrap_or([0.0; 4]);
                    let uvs = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]];
                    for (k, c) in corners.iter().enumerate() {
                        let local = (Vec3::from(*c) - Vec3::splat(0.5)) * 0.25;
                        let w = center + turn * local;
                        terrain.push(Vertex { pos: w.to_array(), uv: uvs[k], color: [tint[0] * shade, tint[1] * shade, tint[2] * shade], light: [15.0, 0.0] });
                    }
                }
            }
            ItemIcon::Flat { sheet, index } => {
                let (target, uv) = match sheet {
                    Sheet::Terrain => (&mut terrain, atlas.uv.get(index as usize).copied().unwrap_or([0.0; 4])),
                    Sheet::Items => {
                        let (u, w) = ((index % 16) as f32 * 16.0, (index / 16) as f32 * 16.0);
                        (&mut items, [u / 256.0, w / 256.0, (u + 16.0) / 256.0, (w + 16.0) / 256.0])
                    }
                };
                // quadrado de 0,5: de -0,25 a 0,25 na horizontal e de -0,125 a 0,375 na vertical
                let corner = |sx: f32, y: f32| (center + right * sx + Vec3::Y * y).to_array();
                let quad = [(-0.25, 0.375, [uv[0], uv[1]]), (0.25, 0.375, [uv[2], uv[1]]), (0.25, -0.125, [uv[2], uv[3]]), (-0.25, -0.125, [uv[0], uv[3]])];
                for (sx, y, tuv) in quad {
                    target.push(Vertex { pos: corner(sx, y), uv: tuv, color: [1.0; 3], light: [15.0, 0.0] });
                }
            }
        }
    }
    vec![mcr_render::EntityDraw { tex: 0, vertices: terrain }, mcr_render::EntityDraw { tex: ITEMS, vertices: items }]
}

/// Altura da tela do contêiner: 166, ou `114 + 18 × linhas` no baú.
fn screen_height(container: &dyn mcr_core::version::Container) -> i32 {
    if let Some(h) = container.height() {
        return h;
    }
    match container.chest_rows() {
        0 => 166,
        rows => 114 + rows * 18,
    }
}

/// Posição e tamanho (em pixels da janela) da tela de inventário de 176×166, centrada, e o fator de escala.
fn screen_rect(width: u32, height: u32, tall: i32) -> (i32, i32, u32) {
    let c = gui_scale(width, height);
    let (w, h) = ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32);
    ((w - 176) / 2, (h - tall) / 2, c)
}

/// `mg.a(slot, x, y)`: o espaço sob o cursor (em pixels da janela): o índice, `-999` se está fora da tela, `-1` se está na tela mas
/// fora de qualquer espaço.
pub fn slot_at(width: u32, height: u32, container: &dyn mcr_core::version::Container, inventory: &mcr_core::inventory::Inventory, cursor: (f32, f32)) -> i32 {
    let tall = screen_height(container);
    let (left, top, c) = screen_rect(width, height, tall);
    let (mx, my) = ((cursor.0 / c as f32) as i32 - left, (cursor.1 / c as f32) as i32 - top);
    if mx < 0 || my < 0 || mx >= 176 || my >= tall {
        return -999;
    }
    for (i, s) in container.slots(inventory).iter().enumerate() {
        if mx >= s.x - 1 && mx < s.x + 17 && my >= s.y - 1 && my < s.y + 17 {
            return i as i32;
        }
    }
    -1
}

/// `mg.a(...)`: a tela de inventário por cima do jogo: escurece o fundo, desenha a textura, os itens, o destaque do espaço sob o
/// cursor e o item que está na mão.
pub fn build_screen(assets: &UiAssets, width: u32, height: u32, container: &dyn mcr_core::version::Container, inventory: &mcr_core::inventory::Inventory, cursor: (f32, f32), version: &dyn GameVersion, atlas: &Atlas, registry: &BlockRegistry, out: &mut Vec<UiQuad>) {
    let tall = screen_height(container);
    let (left, top, c) = screen_rect(width, height, tall);
    let s = c as f32;
    out.push(UiQuad::rect(0.0, 0.0, width as f32, height as f32, [0.0; 4], [0.063, 0.063, 0.063, 0.78], mcr_render::UI_SOLID));
    let mut p = Painter { assets, scale: s, out };
    let bg = container.background();
    let tex = if bg.contains("allitems") { assets.mob_tex(bg).unwrap_or(INVENTORY) } else if bg.contains("crafting") { CRAFTING } else if bg.contains("furnace") { FURNACE } else if bg.contains("container") { CONTAINER } else { INVENTORY };
    let rows = container.chest_rows();
    if let Some(h) = container.height() {
        p.blit(tex, left, top, 0, 0, 176, h);
    } else if rows > 0 {
        // `ia`: a parte de cima (linhas do baú) e a de baixo (inventário do jogador) vêm de pontos diferentes da textura
        p.blit(tex, left, top, 0, 0, 176, rows * 18 + 17);
        p.blit(tex, left, top + rows * 18 + 17, 0, 126, 176, 96);
    } else {
        p.blit(tex, left, top, 0, 0, 176, 166);
    }
    for [dx, dy, u, v, w, h] in container.decorations() {
        p.blit(tex, left + dx, top + dy, u, v, w, h);
    }
    for (text, x, y) in container.labels() {
        p.text_pass(text, left + x, top + y, 0x404040);
    }
    let hover = slot_at(width, height, container, inventory, cursor);
    let slots = container.slots(inventory);
    let mut counts: Vec<(String, i32, i32)> = Vec::new();
    for (i, slot) in slots.iter().enumerate() {
        let (x, y) = (left + slot.x, top + slot.y);
        if let Some(stack) = slot.stack {
            draw_icon(&mut p, version.item_icon(stack.id, stack.damage), x, y, atlas, registry);
            if stack.count > 1 {
                counts.push((stack.count.to_string(), x, y));
            }
        }
        if i as i32 == hover {
            p.out.push(UiQuad::rect(x as f32 * s, y as f32 * s, (x + 16) as f32 * s, (y + 16) as f32 * s, [0.0; 4], [1.0, 1.0, 1.0, 0.5], mcr_render::UI_SOLID));
        }
    }
    if let Some(stack) = container.cursor() {
        let (x, y) = ((cursor.0 / s) as i32 - 8, (cursor.1 / s) as i32 - 8);
        draw_icon(&mut p, version.item_icon(stack.id, stack.damage), x, y, atlas, registry);
        if stack.count > 1 {
            counts.push((stack.count.to_string(), x, y));
        }
    }
    for (text, x, y) in counts {
        let w = p.assets.text_width(&text);
        p.text(&text, x + 19 - 2 - w, y + 6 + 3, 0xFFFFFF);
    }
}

/// O botão "Respawn" da tela de fim de jogo (`aoc`/`GuiGameOver`): 200×20 em `(w/2 - 100, h/4 + 72)` (coordenadas da interface).
fn respawn_button(width: u32, height: u32) -> (i32, i32, u32) {
    let c = gui_scale(width, height);
    let (w, h) = ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32);
    (w / 2 - 100, h / 4 + 72, c)
}

/// O cursor (em pixels) está sobre o botão "Respawn".
pub fn respawn_button_hit(width: u32, height: u32, cursor: (f32, f32)) -> bool {
    let (x, y, c) = respawn_button(width, height);
    let (mx, my) = ((cursor.0 / c as f32) as i32, (cursor.1 / c as f32) as i32);
    mx >= x && mx < x + 200 && my >= y && my < y + 20
}

/// Tela de fim de jogo: véu vermelho, "Game over!" em tamanho dobrado, pontuação e o botão "Respawn".
pub fn build_death(assets: &UiAssets, width: u32, height: u32, cursor: (f32, f32), hardcore: bool, score: i32, out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height);
    let (w, h) = ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32);
    out.push(UiQuad::rect(0.0, 0.0, width as f32, height as f32, [0.0; 4], [0.31, 0.0, 0.0, 0.55], mcr_render::UI_SOLID));
    // "Game over!" com `glScalef(2, 2, 2)`: o painter com o dobro da escala e as coordenadas pela metade
    let title = "Game over!";
    {
        let mut big = Painter { assets, scale: c as f32 * 2.0, out };
        let tw = big.assets.text_width(title);
        big.text(title, w / 2 / 2 - tw / 2, 30, 0xFFFFFF);
    }
    let mut p = Painter { assets, scale: c as f32, out };
    let score_text = format!("Score: {score}");
    let sw = p.assets.text_width(&score_text);
    p.text(&score_text, w / 2 - sw / 2, 100, 0xFFFFFF);
    let (bx, by, _) = respawn_button(width, height);
    let hover = respawn_button_hit(width, height, cursor);
    p.blit(GUI, bx, by, 0, if hover { 86 } else { 66 }, 200, 20);
    let label = if hardcore { "Delete world" } else { "Respawn" };
    let lw = p.assets.text_width(label);
    p.text(label, bx + 100 - lw / 2, by + 6, if hover { 0xFFFFA0 } else { 0xE0E0E0 });
}

/// O botão do 1.0 (`ct`): duas metades da folha `gui.png` na linha do estado (0 desligado, 1 normal, 2 com o mouse em cima).
fn draw_button(p: &mut Painter, x: i32, y: i32, w: i32, h: i32, state: i32) {
    let v = 46 + state * 20;
    p.blit(GUI, x, y, 0, v, w / 2, h);
    p.blit(GUI, x + w / 2, y, 200 - w / 2, v, w / 2, h);
}

/// Os menus de pausa, opções, vídeo e controles por cima do jogo (`xe.j()` escurece o fundo).
#[allow(clippy::too_many_arguments)]
pub fn build_menu(assets: &UiAssets, width: u32, height: u32, title: &str, widgets: &[crate::menu::Widget], controls_labels: bool, cursor: (f32, f32), dim: bool, out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height);
    let s = c as f32;
    let w = (width as f64 / c as f64).ceil() as i32;
    if dim {
        out.push(UiQuad::rect(0.0, 0.0, width as f32, height as f32, [0.0; 4], [0.063, 0.063, 0.063, 0.78], mcr_render::UI_SOLID));
    } else {
        build_dirt(width, height, out);
    }
    let mut p = Painter { assets, scale: s, out };
    let tw = p.assets.text_width(title);
    p.text(title, w / 2 - tw / 2, 20, 0xFFFFFF);
    draw_widgets(&mut p, widgets, controls_labels, cursor);
}

fn draw_widgets(p: &mut Painter, widgets: &[crate::menu::Widget], controls_labels: bool, cursor: (f32, f32)) {
    let s = p.scale;
    let (mx, my) = ((cursor.0 / s) as i32, (cursor.1 / s) as i32);
    for wd in widgets {
        match &wd.kind {
            crate::menu::Kind::Text { color, center } => {
                let tw = p.assets.text_width(&wd.label);
                p.text(&wd.label, if *center { wd.x - tw / 2 } else { wd.x }, wd.y, if *color == 0xA0A0A0 && *center { 0xFFFFFF } else { *color });
                continue;
            }
            crate::menu::Kind::Field { focused } => {
                // `dv.c()`: moldura cinza, fundo preto, texto claro e o cursor que pisca
                let sc = p.scale;
                p.out.push(UiQuad::rect((wd.x - 1) as f32 * sc, (wd.y - 1) as f32 * sc, (wd.x + wd.w + 1) as f32 * sc, (wd.y + wd.h + 1) as f32 * sc, [0.0; 4], [0.627, 0.627, 0.627, 1.0], mcr_render::UI_SOLID));
                p.out.push(UiQuad::rect(wd.x as f32 * sc, wd.y as f32 * sc, (wd.x + wd.w) as f32 * sc, (wd.y + wd.h) as f32 * sc, [0.0; 4], [0.0, 0.0, 0.0, 1.0], mcr_render::UI_SOLID));
                let blink = *focused && (std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis()) / 300) % 2 == 0;
                let shown = if blink { format!("{}_", wd.label) } else { wd.label.clone() };
                p.text(&shown, wd.x + 4, wd.y + (wd.h - 8) / 2, 0xE0E0E0);
                continue;
            }
            crate::menu::Kind::Button => {}
        }
        let hover = wd.enabled && mx >= wd.x && my >= wd.y && mx < wd.x + wd.w && my < wd.y + wd.h;
        if let Some(value) = wd.slider {
            draw_button(p, wd.x, wd.y, wd.w, wd.h, 0);
            let hx = wd.x + (value * (wd.w - 8) as f32) as i32;
            p.blit(GUI, hx, wd.y, 0, 66, 4, 20);
            p.blit(GUI, hx + 4, wd.y, 196, 66, 4, 20);
        } else {
            draw_button(p, wd.x, wd.y, wd.w, wd.h, if !wd.enabled { 0 } else if hover { 2 } else { 1 });
        }
        let color = if !wd.enabled { 0xA0A0A0 } else if hover || wd.label.starts_with("> ") { 0xFFFFA0 } else { 0xE0E0E0 };
        let lw = p.assets.text_width(&wd.label);
        p.text(&wd.label, wd.x + wd.w / 2 - lw / 2, wd.y + (wd.h - 8) / 2, color);
        if controls_labels && wd.id < 13 {
            p.text(crate::menu::control_label(wd.id as usize), wd.x + 70 + 6, wd.y + 6, 0xFFFFFF);
        }
    }
}

/// `ht.c(...)` sem mundo: o ladrilho de terra repetido, escurecido (`0x404040`), em ladrilhos de 32 unidades da interface.
fn build_dirt(width: u32, height: u32, out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height) as f32;
    let (w, h) = (width as f32 / c, height as f32 / c);
    let mut y = 0.0;
    while y < h {
        let mut x = 0.0;
        while x < w {
            out.push(UiQuad::rect(x * c, y * c, (x + 32.0) * c, (y + 32.0) * c, [0.0, 0.0, 1.0, 1.0], [0.25, 0.25, 0.25, 1.0], BACKGROUND));
            x += 32.0;
        }
        y += 32.0;
    }
}

/// `eh.a(int, int, float)`: o logotipo, a frase inclinada, os textos dos cantos e os botões, por cima do panorama.
#[allow(clippy::too_many_arguments)]
pub fn build_title(assets: &UiAssets, width: u32, height: u32, title: &crate::title::Title, millis: u32, widgets: &[crate::menu::Widget], cursor: (f32, f32), out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height);
    let s = c as f32;
    let (w, h) = ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32);
    // dois degradês sobre o panorama: branco 50% -> transparente e transparente -> preto 50% (`ht.a(0, 0, m, n, ..)`)
    let bands = 48;
    for i in 0..bands {
        let (y0, y1) = (height as f32 * i as f32 / bands as f32, height as f32 * (i + 1) as f32 / bands as f32);
        let t = (i as f32 + 0.5) / bands as f32;
        out.push(UiQuad::rect(0.0, y0, width as f32, y1, [0.0; 4], [1.0, 1.0, 1.0, 0.5 * (1.0 - t)], mcr_render::UI_SOLID));
        out.push(UiQuad::rect(0.0, y0, width as f32, y1, [0.0; 4], [0.0, 0.0, 0.0, 0.5 * t], mcr_render::UI_SOLID));
    }
    let mut p = Painter { assets, scale: s, out };
    let left = w / 2 - 274 / 2;
    if title.minceraft {
        p.blit(LOGO, left, 30, 0, 0, 99, 44);
        p.blit(LOGO, left + 99, 30, 129, 0, 27, 44);
        p.blit(LOGO, left + 99 + 26, 30, 126, 0, 3, 44);
        p.blit(LOGO, left + 99 + 26 + 3, 30, 99, 0, 26, 44);
        p.blit(LOGO, left + 155, 30, 0, 45, 155, 44);
    } else {
        p.blit(LOGO, left, 30, 0, 0, 155, 44);
        p.blit(LOGO, left + 155, 30, 0, 45, 155, 44);
    }
    // a frase: gira -20° em torno de (m/2 + 90, 70) e pulsa; a escala cabe a frase em 100 de largura
    let pulse = 1.8 - ((millis % 1000) as f32 / 1000.0 * std::f32::consts::PI * 2.0).sin().abs() * 0.1;
    let tw = p.assets.text_width(&title.splash);
    let scale = pulse * 100.0 / (tw + 32) as f32;
    let angle = (-20.0f32).to_radians();
    let (sin, cos) = angle.sin_cos();
    let origin = (w as f32 / 2.0 + 90.0, 70.0f32);
    for (shadow, color) in [(1.0f32, 0x3F3F00u32), (0.0, 0xFFFF00)] {
        let col = [(color >> 16 & 0xFF) as f32 / 255.0, (color >> 8 & 0xFF) as f32 / 255.0, (color & 0xFF) as f32 / 255.0, 1.0];
        let mut pen = -(tw as f32) / 2.0 + shadow;
        for b in title.splash.bytes().filter(|b| (32..127).contains(b)) {
            let (u, v) = ((b as usize % 16 * 8) as f32, (b as usize / 16 * 8) as f32);
            let uv = [u / 128.0, v / 128.0, (u + 7.99) / 128.0, (v + 7.99) / 128.0];
            let local = [(pen, -8.0 + shadow), (pen + 7.99, -8.0 + shadow), (pen + 7.99, -8.0 + 7.99 + shadow), (pen, -8.0 + 7.99 + shadow)];
            let pts = local.map(|(x, y)| {
                let (x, y) = (x * scale, y * scale);
                [(origin.0 + x * cos - y * sin) * s, (origin.1 + x * sin + y * cos) * s]
            });
            p.out.push(UiQuad { p: pts, uv: [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]], color: col, tex: FONT, invert: false });
            pen += p.assets.glyph_width[b as usize] as f32;
        }
    }
    p.text("Minecraft 1.0.0", 2, h - 10, 0xFFFFFF);
    let copyright = "Copyright Mojang AB. Do not distribute!";
    let cw = p.assets.text_width(copyright);
    p.text(copyright, w - cw - 2, h - 10, 0xFFFFFF);
    draw_widgets(&mut p, widgets, false, cursor);
}

/// O widget sob o cursor (em pixels da janela), nas coordenadas da interface.
pub fn widget_at(width: u32, height: u32, widgets: &[crate::menu::Widget], cursor: (f32, f32)) -> Option<usize> {
    let c = gui_scale(width, height) as f32;
    let (mx, my) = ((cursor.0 / c) as i32, (cursor.1 / c) as i32);
    widgets.iter().position(|w| w.contains(mx, my))
}

/// A posição do cursor dentro de um controle deslizante, de 0 a 1 (`zd.b`: `(x - (esquerda + 4)) / (largura - 8)`).
pub fn slider_fraction(width: u32, height: u32, wd: &crate::menu::Widget, cursor: (f32, f32)) -> f32 {
    let c = gui_scale(width, height) as f32;
    let mx = cursor.0 / c;
    ((mx - (wd.x + 4) as f32) / (wd.w - 8) as f32).clamp(0.0, 1.0)
}

/// O tamanho da interface em unidades (largura, altura), para dispor os menus.
pub fn gui_size(width: u32, height: u32) -> (i32, i32) {
    let c = gui_scale(width, height);
    ((width as f64 / c as f64).ceil() as i32, (height as f64 / c as f64).ceil() as i32)
}

/// Os botões do layout Bedrock Touch (`touch.rs`) por cima do HUD. `pressed[i]` acende o botão `i` (dedo em cima ou alternado ligado).
pub fn build_touch_layout(assets: &UiAssets, buttons: &[(usize, &crate::touch::Btn)], pressed: &[bool], dp: f32, out: &mut Vec<UiQuad>) {
    let text_scale = (dp * 0.9).max(1.0);
    let solid = |out: &mut Vec<UiQuad>, p: [[f32; 2]; 4], color: [f32; 4]| {
        out.push(UiQuad { p, uv: [[0.0; 2]; 4], color, tex: mcr_render::UI_SOLID, invert: false });
    };
    let line = |out: &mut Vec<UiQuad>, a: (f32, f32), b: (f32, f32), t: f32, color: [f32; 4]| {
        let (dx, dy) = (b.0 - a.0, b.1 - a.1);
        let len = (dx * dx + dy * dy).sqrt().max(0.001);
        let (nx, ny) = (-dy / len * t / 2.0, dx / len * t / 2.0);
        solid(out, [[a.0 + nx, a.1 + ny], [b.0 + nx, b.1 + ny], [b.0 - nx, b.1 - ny], [a.0 - nx, a.1 - ny]], color);
    };
    let tri = |out: &mut Vec<UiQuad>, a: (f32, f32), b: (f32, f32), c: (f32, f32), color: [f32; 4]| {
        solid(out, [[a.0, a.1], [b.0, b.1], [c.0, c.1], [c.0, c.1]], color);
    };
    for &(i, b) in buttons {
        let on = pressed.get(i).copied().unwrap_or(false);
        let op = b.opacity.clamp(0.0, 1.0);
        let c = (b.w.min(b.h) * 0.22).max(2.0);
        let (x0, y0, x1, y1) = (b.x, b.y, b.x + b.w, b.y + b.h);
        let fill = if on { [0.75, 0.75, 0.75, 0.55 * op.max(0.6)] } else { [0.0, 0.0, 0.0, 0.40 * op] };
        // o corpo: um octógono (cantos cortados), como os botões arredondados do launcher
        out.push(UiQuad::rect(x0, y0 + c, x1, y1 - c, [0.0; 4], fill, mcr_render::UI_SOLID));
        out.push(UiQuad::rect(x0 + c, y0, x1 - c, y0 + c, [0.0; 4], fill, mcr_render::UI_SOLID));
        out.push(UiQuad::rect(x0 + c, y1 - c, x1 - c, y1, [0.0; 4], fill, mcr_render::UI_SOLID));
        tri(out, (x0, y0 + c), (x0 + c, y0), (x0 + c, y0 + c), fill);
        tri(out, (x1, y0 + c), (x1 - c, y0), (x1 - c, y0 + c), fill);
        tri(out, (x0, y1 - c), (x0 + c, y1), (x0 + c, y1 - c), fill);
        tri(out, (x1, y1 - c), (x1 - c, y1), (x1 - c, y1 - c), fill);
        // contorno branco
        let edge = [1.0, 1.0, 1.0, 0.85 * op];
        let t = (dp * 0.8).max(1.0);
        let pts = [(x0 + c, y0), (x1 - c, y0), (x1, y0 + c), (x1, y1 - c), (x1 - c, y1), (x0 + c, y1), (x0, y1 - c), (x0, y0 + c)];
        for k in 0..8 {
            line(out, pts[k], pts[(k + 1) % 8], t, edge);
        }
        // o desenho do botão
        let (cx, cy) = ((x0 + x1) / 2.0, (y0 + y1) / 2.0);
        let r = b.w.min(b.h) * 0.22;
        let ink = [1.0, 1.0, 1.0, op];
        let arrow = |out: &mut Vec<UiQuad>, dir: u8| {
            let p: [(f32, f32); 3] = match dir {
                0 => [(cx, cy - r), (cx - r, cy + r * 0.7), (cx + r, cy + r * 0.7)],
                1 => [(cx, cy + r), (cx - r, cy - r * 0.7), (cx + r, cy - r * 0.7)],
                2 => [(cx - r, cy), (cx + r * 0.7, cy - r), (cx + r * 0.7, cy + r)],
                _ => [(cx + r, cy), (cx - r * 0.7, cy - r), (cx - r * 0.7, cy + r)],
            };
            tri(out, p[0], p[1], p[2], ink);
        };
        let corner = |out: &mut Vec<UiQuad>, sx: f32, sy: f32| {
            let r2 = r * 0.9;
            tri(out, (cx + sx * r2, cy + sy * r2), (cx - sx * r2, cy + sy * r2), (cx + sx * r2, cy - sy * r2), ink);
        };
        match b.skin.as_str() {
            "xml_up" | "xml_jump" => arrow(out, 0),
            "xml_down" | "xml_sneak" => arrow(out, 1),
            "xml_left" => arrow(out, 2),
            "xml_right" => arrow(out, 3),
            _ => match b.name.as_str() {
                "◤" => corner(out, -1.0, -1.0),
                "◥" => corner(out, 1.0, -1.0),
                "◣" => corner(out, -1.0, 1.0),
                "◢" => corner(out, 1.0, 1.0),
                _ => {
                    let label = match (b.skin.as_str(), b.name.as_str()) {
                        ("xml_attack", _) => "Hit",
                        ("xml_aim", _) => "Use",
                        ("xml_sprint", _) => ">>",
                        ("xml_gear", _) => "Menu",
                        (_, n) => n,
                    };
                    let mut p = Painter { assets, scale: text_scale, out };
                    let tw = p.assets.text_width(label) as f32;
                    p.text(label, ((cx / text_scale) - tw / 2.0) as i32, ((cy / text_scale) - 4.0) as i32, 0xFFFFFF);
                }
            },
        }
    }
}

/// A barra de itens sob o ponto `p` (em pixels da janela): o espaço 0..8 tocado.
pub fn hotbar_slot_at(width: u32, height: u32, p: (f32, f32)) -> Option<usize> {
    let c = gui_scale(width, height) as f32;
    let (w, h) = gui_size(width, height);
    let (x, y) = ((p.0 / c) as i32, (p.1 / c) as i32);
    let left = w / 2 - 90;
    if y >= h - 24 && x >= left && x < left + 180 {
        Some(((x - left) / 20) as usize)
    } else {
        None
    }
}

/// A lista de mundos de `xz` (um `GuiSlot`, `pb`): entre y = 32 e `h - 64`, linhas de 36, 220 de largura.
const WORLD_ROW: i32 = 36;

fn world_rows_visible(h: i32) -> usize {
    (((h - 64) - 32) / WORLD_ROW).max(1) as usize
}

/// Quantas linhas cabem na lista para esta janela.
pub fn world_list_capacity(width: u32, height: u32) -> usize {
    let (_, h) = gui_size(width, height);
    world_rows_visible(h)
}

/// `pb.a(...)`: a linha da lista sob o cursor (em pixels da janela).
pub fn world_row_at(width: u32, height: u32, cursor: (f32, f32), count: usize, scroll: usize) -> Option<usize> {
    let c = gui_scale(width, height) as f32;
    let (w, h) = gui_size(width, height);
    let (mx, my) = ((cursor.0 / c) as i32, (cursor.1 / c) as i32);
    if mx < w / 2 - 110 || mx >= w / 2 + 110 || my < 32 || my >= h - 64 {
        return None;
    }
    let row = scroll + ((my - 32) / WORLD_ROW) as usize;
    (row < count && ((my - 32) / WORLD_ROW) < world_rows_visible(h) as i32).then_some(row)
}

/// A lista de mundos, por cima do fundo de terra: o nome, a pasta com a data e o modo de cada um; o marcado leva moldura.
pub fn build_world_list(assets: &UiAssets, width: u32, height: u32, worlds: &[crate::worlds::WorldInfo], selected: Option<usize>, scroll: usize, out: &mut Vec<UiQuad>) {
    let c = gui_scale(width, height);
    let s = c as f32;
    let (w, h) = gui_size(width, height);
    // o miolo da lista é mais escuro que as faixas de cima e de baixo
    out.push(UiQuad::rect(0.0, 32.0 * s, width as f32, (h - 64) as f32 * s, [0.0; 4], [0.0, 0.0, 0.0, 0.5], mcr_render::UI_SOLID));
    let mut p = Painter { assets, scale: s, out };
    let left = w / 2 - 110;
    for (i, info) in worlds.iter().enumerate().skip(scroll).take(world_rows_visible(h)) {
        let y = 32 + (i - scroll) as i32 * WORLD_ROW + 2;
        if selected == Some(i) {
            let sc = p.scale;
            p.out.push(UiQuad::rect(left as f32 * sc, (y - 2) as f32 * sc, (left + 220) as f32 * sc, (y + 32 + 2) as f32 * sc, [0.0; 4], [0.5, 0.5, 0.5, 1.0], mcr_render::UI_SOLID));
            p.out.push(UiQuad::rect((left + 1) as f32 * sc, (y - 1) as f32 * sc, (left + 219) as f32 * sc, (y + 32 + 1) as f32 * sc, [0.0; 4], [0.0, 0.0, 0.0, 1.0], mcr_render::UI_SOLID));
        }
        let name = if info.name.trim().is_empty() { format!("World {}", i + 1) } else { info.name.clone() };
        p.text(&name, left + 2, y + 1, 0xFFFFFF);
        p.text(&format!("{} ({})", info.folder, crate::worlds::date_text(info.played)), left + 2, y + 12, 0x808080);
        let mode = ["Survival Mode", "Creative Mode", "Hardcore Mode!"][info.mode as usize % 3];
        p.text(mode, left + 2, y + 12 + 10, 0x808080);
    }
}

impl UiAssets {
    /// O índice (para `EntityDraw::tex`) da textura de mob com este nome no jar.
    pub fn mob_tex(&self, name: &str) -> Option<usize> {
        self.mob_images.iter().position(|(n, _)| n == name).map(|i| 21 + i)
    }
}

impl UiAssets {
    /// `ap.a(...)` (TileEntitySignRenderer): o texto das placas perto da câmera, em quatro linhas centradas na tábua, 2/3 de escala
    /// (`0,016666668 × 2/3` blocos por pixel de fonte). `signs`: posição, bloco (63 em pé, 68 na parede), meta e as linhas.
    pub fn sign_text(&self, signs: &[([i32; 3], u16, u8, [String; 4])], eye: [f32; 3], light: &dyn Fn(i32, i32, i32) -> (u8, u8)) -> Vec<mcr_render::EntityDraw> {
        use mcr_core::mesh::Vertex;
        let mut vertices = Vec::new();
        let s = 0.016666668f32 * 2.0 / 3.0;
        for (pos, block, meta, lines) in signs {
            let (x, y, z) = (pos[0] as f32, pos[1] as f32, pos[2] as f32);
            let (center, front) = if *block == 63 {
                let a = *meta as f32 * std::f32::consts::PI * 2.0 / 16.0;
                ([x + 0.5, y + 0.8333, z + 0.5], (-a.sin(), a.cos()))
            } else {
                let (front, off) = match meta {
                    2 => ((0.0, -1.0), (0.0, 0.5 - 0.0417)),
                    3 => ((0.0, 1.0), (0.0, -0.5 + 0.0417)),
                    4 => ((-1.0, 0.0), (0.5 - 0.0417, 0.0)),
                    _ => ((1.0, 0.0), (-0.5 + 0.0417, 0.0)),
                };
                ([x + 0.5 + off.0, y + 0.5, z + 0.5 + off.1], front)
            };
            let d2 = (center[0] - eye[0]).powi(2) + (center[1] - eye[1]).powi(2) + (center[2] - eye[2]).powi(2);
            if d2 > 16.0 * 16.0 || lines.iter().all(|l| l.trim().is_empty()) {
                continue;
            }
            // só o lado da frente mostra o texto (o de trás fica liso)
            let to_eye = (eye[0] - center[0]) * front.0 + (eye[2] - center[2]) * front.1;
            if to_eye <= 0.0 {
                continue;
            }
            let right = (front.1, -front.0);
            let base = (center[0] + front.0 * 0.0447, center[2] + front.1 * 0.0447);
            let (sky, blk) = light(pos[0], pos[1], pos[2]);
            let l = [sky as f32, blk as f32];
            for (i, line) in lines.iter().enumerate() {
                let width: i32 = line.bytes().filter(|b| (32..127).contains(b)).map(|b| self.glyph_width[b as usize] as i32).sum();
                let mut pen = -(width as f32) / 2.0;
                let top = center[1] - (i as f32 * 10.0 - 20.0) * s;
                for b in line.bytes().filter(|b| (32..127).contains(b)) {
                    let (u, v) = ((b as usize % 16 * 8) as f32, (b as usize / 16 * 8) as f32);
                    let uv = [u / 128.0, v / 128.0, (u + 7.99) / 128.0, (v + 7.99) / 128.0];
                    let at = |px: f32, py: f32| [base.0 + right.0 * px * s, top - py * s, base.1 + right.1 * px * s];
                    let w = self.glyph_width[b as usize] as f32;
                    let _ = w;
                    let corners = [(pen, 0.0, [uv[0], uv[1]]), (pen + 7.99, 0.0, [uv[2], uv[1]]), (pen + 7.99, 7.99, [uv[2], uv[3]]), (pen, 7.99, [uv[0], uv[3]])];
                    // ordem do desenho de partículas: canto inferior-esquerdo, superior-esquerdo, superior-direito, inferior-direito
                    for k in [3, 0, 1, 2] {
                        let (px, py, uv) = corners[k];
                        vertices.push(Vertex { pos: at(px, py), uv, color: [0.0, 0.0, 0.0], light: l });
                    }
                    pen += self.glyph_width[b as usize] as f32;
                }
            }
        }
        vec![mcr_render::EntityDraw { tex: FONT, vertices }]
    }
}
