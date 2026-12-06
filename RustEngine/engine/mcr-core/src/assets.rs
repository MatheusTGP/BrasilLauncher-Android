//! Arquivos do jogo do próprio jogador (o .jar da versão). O motor não traz nenhum asset do Minecraft.
use std::{fs::File, io::Read, path::Path};

pub struct Jar {
    zip: zip::ZipArchive<File>,
}

impl Jar {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, String> {
        let file = File::open(path.as_ref()).map_err(|e| format!("{}: {e}", path.as_ref().display()))?;
        Ok(Self { zip: zip::ZipArchive::new(file).map_err(|e| e.to_string())? })
    }

    pub fn read(&mut self, name: &str) -> Option<Vec<u8>> {
        let mut entry = self.zip.by_name(name).ok()?;
        let mut data = Vec::with_capacity(entry.size() as usize);
        entry.read_to_end(&mut data).ok()?;
        Some(data)
    }

    pub fn read_png(&mut self, name: &str) -> Option<Image> {
        let bytes = self.read(name)?;
        let img = image::load_from_memory_with_format(&bytes, image::ImageFormat::Png).ok()?.to_rgba8();
        Some(Image { width: img.width(), height: img.height(), rgba: img.into_raw() })
    }
}

#[derive(Clone)]
pub struct Image {
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

/// Textura de blocos + onde está cada tile (`uv[tile] = [u0, v0, u1, v1]`).
#[derive(Clone)]
pub struct Atlas {
    pub image: Image,
    pub uv: Vec<[f32; 4]>,
}

impl Atlas {
    /// Atlas em grade (`terrain.png` da 1.0: 16×16 tiles).
    pub fn grid(image: Image, columns: u32, rows: u32) -> Self {
        let mut uv = Vec::with_capacity((columns * rows) as usize);
        for r in 0..rows {
            for c in 0..columns {
                uv.push([
                    c as f32 / columns as f32,
                    r as f32 / rows as f32,
                    (c + 1) as f32 / columns as f32,
                    (r + 1) as f32 / rows as f32,
                ]);
            }
        }
        Self { image, uv }
    }

    /// Sem o jar: cada tile vira uma cor derivada do índice, só para dar para ver e depurar o mundo.
    pub fn placeholder(columns: u32, rows: u32, tile_px: u32) -> Self {
        let (w, h) = (columns * tile_px, rows * tile_px);
        let mut rgba = vec![255u8; (w * h * 4) as usize];
        for ty in 0..rows {
            for tx in 0..columns {
                let id = ty * columns + tx;
                let hash = id.wrapping_mul(2654435761);
                let base = [
                    ((hash >> 8) & 0xff) as u8 / 2 + 90,
                    ((hash >> 16) & 0xff) as u8 / 2 + 90,
                    (hash >> 24) as u8 / 2 + 90,
                ];
                for y in 0..tile_px {
                    for x in 0..tile_px {
                        let edge = x == 0 || y == 0;
                        let i = (((ty * tile_px + y) * w + tx * tile_px + x) * 4) as usize;
                        let k = if edge { 0.7 } else { 1.0 };
                        rgba[i] = (base[0] as f32 * k) as u8;
                        rgba[i + 1] = (base[1] as f32 * k) as u8;
                        rgba[i + 2] = (base[2] as f32 * k) as u8;
                    }
                }
            }
        }
        Self::grid(Image { width: w, height: h, rgba }, columns, rows)
    }
}
