//! A tela inicial do 1.0 (`eh`, GuiMainMenu): o panorama girando de fundo (`title/bg/panorama0..5.png`), o logotipo, a frase amarela
//! inclinada (`title/splashes.txt`) e os botões. O panorama do original sai de 64 desenhos com deslocamentos mínimos e mais 8
//! passadas de desfoque; aqui as seis faces já vêm desfocadas (ver [`blur`]) e o cubo é desenhado uma vez.
use glam::{Mat4, Vec3};
use mcr_core::{assets::Image, jrandom::JavaRandom, mesh::Vertex};
use mcr_render::EntityDraw;

use crate::ui::PANORAMA_TEX;

/// O balão amarelo ao lado do logotipo.
pub const SPLASH: &str = "Brasil Launcher";

pub struct Title {
    /// `eh.c`: a frase do dia.
    pub splash: String,
    /// `eh.e`: tiques desde que a tela abriu (20 por segundo).
    pub ticks: i32,
    /// `eh.b < 1.0E-4`: o logotipo "Minceraft" (uma chance em 10 mil).
    pub minceraft: bool,
    acc: f32,
}

impl Title {
    /// `eh.<init>`: no original a frase vem de `title/splashes.txt` (e de datas especiais); aqui ela é sempre a marca do launcher.
    pub fn new(_splashes: &[String], seed: i64, _today: (u32, u32)) -> Self {
        let mut rng = JavaRandom::new(seed);
        let minceraft = rng.next_float() < 1.0e-4;
        Self { splash: SPLASH.to_string(), ticks: 0, minceraft, acc: 0.0 }
    }

    /// Avança o relógio de 20 tiques por segundo.
    pub fn advance(&mut self, dt: f32) {
        self.acc += dt;
        while self.acc >= 0.05 {
            self.acc -= 0.05;
            self.ticks += 1;
        }
    }

    pub fn partial(&self) -> f32 {
        self.acc / 0.05
    }
}

/// `String.hashCode()` do Java.
fn java_hash(s: &str) -> i32 {
    s.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32))
}

/// As linhas de `title/splashes.txt` (sem as vazias).
pub fn parse_splashes(bytes: &[u8]) -> Vec<String> {
    String::from_utf8_lossy(bytes).lines().map(|l| l.trim().to_string()).filter(|l| !l.is_empty()).collect()
}

/// Desfoque gaussiano separável (σ ≈ 2,5 px) de uma face do panorama, com as bordas repetidas. No original o desfoque vem de somar o
/// cubo deslocado e das passadas horizontais sobre uma imagem de 256×256, que dão um borrão dessa ordem.
pub fn blur(image: &mut Image) {
    let (w, h) = (image.width as i32, image.height as i32);
    let sigma = 2.5f32 * (w as f32 / 256.0).max(1.0);
    let radius = (sigma * 3.0).ceil() as i32;
    let kernel: Vec<f32> = (-radius..=radius).map(|i| (-(i * i) as f32 / (2.0 * sigma * sigma)).exp()).collect();
    let sum: f32 = kernel.iter().sum();
    let kernel: Vec<f32> = kernel.iter().map(|k| k / sum).collect();
    let mut tmp = vec![0f32; (w * h * 4) as usize];
    for y in 0..h {
        for x in 0..w {
            for c in 0..4 {
                let mut a = 0.0;
                for (k, wgt) in kernel.iter().enumerate() {
                    let xx = (x + k as i32 - radius).clamp(0, w - 1);
                    a += image.rgba[((y * w + xx) * 4 + c) as usize] as f32 * wgt;
                }
                tmp[((y * w + x) * 4 + c) as usize] = a;
            }
        }
    }
    for y in 0..h {
        for x in 0..w {
            for c in 0..4 {
                let mut a = 0.0;
                for (k, wgt) in kernel.iter().enumerate() {
                    let yy = (y + k as i32 - radius).clamp(0, h - 1);
                    a += tmp[((yy * w + x) * 4 + c) as usize] * wgt;
                }
                image.rgba[((y * w + x) * 4 + c) as usize] = a.round().clamp(0.0, 255.0) as u8;
            }
        }
    }
}

/// `eh.b(...)` + o recorte de `eh.c(...)`: a projeção e as seis faces do cubo para o instante `ticks + partial`. `gw`/`gh` são o
/// tamanho da tela em unidades da interface.
pub fn panorama(ticks: i32, partial: f32, gw: i32, gh: i32) -> (Mat4, Vec<EntityDraw>) {
    // o original desenha um quadrado de 256 px com 120° e mostra o recorte `[0,5 ± gh·k/256] × [0,5 ± gw·k/256]`, com k = 120 / max(gw, gh)
    let k = 120.0 / gw.max(gh) as f32;
    let (frac_h, frac_v) = (gw as f32 * k / 256.0 * 2.0, gh as f32 * k / 256.0 * 2.0);
    let tan = (60.0f32).to_radians().tan();
    let (fx, fy) = (1.0 / (frac_h * tan), 1.0 / (frac_v * tan));
    let (near, far) = (0.05f32, 10.0f32);
    let proj = Mat4::from_cols(
        glam::Vec4::new(fx, 0.0, 0.0, 0.0),
        glam::Vec4::new(0.0, fy, 0.0, 0.0),
        glam::Vec4::new(0.0, 0.0, far / (near - far), -1.0),
        glam::Vec4::new(0.0, 0.0, near * far / (near - far), 0.0),
    );
    let t = ticks as f32 + partial;
    let base = Mat4::from_rotation_x(180f32.to_radians())
        * Mat4::from_rotation_x((((t / 400.0).sin()) * 25.0 + 20.0).to_radians())
        * Mat4::from_rotation_y((-t * 0.1).to_radians());
    let faces: [Mat4; 6] = [
        Mat4::IDENTITY,
        Mat4::from_rotation_y(90f32.to_radians()),
        Mat4::from_rotation_y(180f32.to_radians()),
        Mat4::from_rotation_y((-90f32).to_radians()),
        Mat4::from_rotation_x(90f32.to_radians()),
        Mat4::from_rotation_x((-90f32).to_radians()),
    ];
    let mut draws = Vec::new();
    for (i, f) in faces.iter().enumerate() {
        let m = base * *f;
        let corners = [(-1.0, -1.0, 1.0, 0.0, 0.0), (1.0, -1.0, 1.0, 1.0, 0.0), (1.0, 1.0, 1.0, 1.0, 1.0), (-1.0, 1.0, 1.0, 0.0, 1.0)];
        let vertices = corners
            .iter()
            .map(|&(x, y, z, u, v)| Vertex { pos: m.transform_point3(Vec3::new(x, y, z)).to_array(), uv: [u, v], color: [1.0; 3], light: [15.0, 15.0] })
            .collect();
        draws.push(EntityDraw { tex: PANORAMA_TEX + i, vertices });
    }
    (proj, draws)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn java_string_hash_matches_the_jvm() {
        assert_eq!(java_hash("hello"), 99162322);
        assert_eq!(java_hash(""), 0);
    }

    #[test]
    fn the_splash_is_always_the_launcher_name() {
        let list = vec!["a".to_string()];
        assert_eq!(Title::new(&list, 1, (12, 24)).splash, "Brasil Launcher");
        assert_eq!(Title::new(&list, 2, (3, 3)).splash, "Brasil Launcher");
    }

    #[test]
    fn blurring_a_flat_image_changes_nothing_and_a_dot_spreads() {
        let mut flat = Image { width: 16, height: 16, rgba: vec![100; 16 * 16 * 4] };
        blur(&mut flat);
        assert!(flat.rgba.iter().all(|&v| v == 100));
        let mut dot = Image { width: 16, height: 16, rgba: vec![0; 16 * 16 * 4] };
        dot.rgba[(8 * 16 + 8) * 4] = 255;
        blur(&mut dot);
        assert!(dot.rgba[(8 * 16 + 8) * 4] < 255 && dot.rgba[(8 * 16 + 9) * 4] > 0);
    }
}

/// (mês, dia) de hoje em UTC, para as frases de feriado.
pub fn today() -> (u32, u32) {
    let secs = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs() as i64);
    let z = secs.div_euclid(86400) + 719468;
    let era = z.div_euclid(146097);
    let doe = z.rem_euclid(146097);
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let month = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    let _ = era;
    (month, day)
}
