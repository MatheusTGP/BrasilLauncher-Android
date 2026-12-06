//! Salvar e carregar chunks do mundo do 1.0. O terreno é determinístico pela semente, mas o que o jogador muda (e a população, que cai
//! entre chunks vizinhos) precisa ir para o disco: salvamos todo chunk que mudou desde que foi carregado, por inteiro (blocos,
//! metadados, luz do céu, luz de bloco, mapa de alturas) em `c.<x>.<z>.bin`, comprimido. Um chunk salvo volta como estava, já populado.
use std::{
    fs,
    io::{Read, Write},
    path::PathBuf,
};

use flate2::{read::ZlibDecoder, write::ZlibEncoder, Compression};

use crate::{
    light::Nibbles,
    world::{WChunk, World},
};

const MAGIC: &[u8; 4] = b"MCRC";
const VERSION: u8 = 1;

fn encode(c: &WChunk) -> Vec<u8> {
    let mut raw = Vec::with_capacity(c.blocks.len() + c.meta.0.len() * 3 + 256);
    raw.extend_from_slice(&c.blocks);
    raw.extend_from_slice(&c.meta.0);
    raw.extend_from_slice(&c.sky.0);
    raw.extend_from_slice(&c.block_light.0);
    raw.extend_from_slice(&c.height_map);
    raw.extend_from_slice(&c.min_height.to_le_bytes());
    let mut enc = ZlibEncoder::new(Vec::new(), Compression::fast());
    let _ = enc.write_all(&raw);
    let body = enc.finish().unwrap_or_default();
    let mut out = Vec::with_capacity(body.len() + 8);
    out.extend_from_slice(MAGIC);
    out.push(VERSION);
    out.push(c.populated as u8);
    out.extend_from_slice(&body);
    out
}

fn decode(cx: i32, cz: i32, bytes: &[u8]) -> Option<WChunk> {
    if bytes.len() < 6 || &bytes[..4] != MAGIC || bytes[4] != VERSION {
        return None;
    }
    let populated = bytes[5] != 0;
    let mut raw = Vec::new();
    ZlibDecoder::new(&bytes[6..]).read_to_end(&mut raw).ok()?;
    let blocks_len = 16 * 16 * 128;
    let half = blocks_len / 2;
    if raw.len() != blocks_len + half * 3 + 256 + 4 {
        return None;
    }
    let mut at = 0;
    let mut take = |n: usize| {
        let s = &raw[at..at + n];
        at += n;
        s.to_vec()
    };
    let blocks = take(blocks_len);
    let meta = Nibbles(take(half));
    let sky = Nibbles(take(half));
    let block_light = Nibbles(take(half));
    let hm = take(256);
    let mut height_map = [0u8; 256];
    height_map.copy_from_slice(&hm);
    let mh = take(4);
    let min_height = i32::from_le_bytes([mh[0], mh[1], mh[2], mh[3]]);
    Some(WChunk::from_saved(cx, cz, blocks, meta, sky, block_light, height_map, min_height, populated))
}

impl World {
    fn chunk_file(&self, cx: i32, cz: i32) -> Option<PathBuf> {
        self.save_dir.as_ref().map(|d| d.join(format!("c.{cx}.{cz}.bin")))
    }

    /// Carrega o chunk do disco se ele foi salvo. Devolve se carregou.
    pub(crate) fn try_load_saved(&mut self, cx: i32, cz: i32) -> bool {
        let Some(path) = self.chunk_file(cx, cz) else { return false };
        let Ok(bytes) = fs::read(&path) else { return false };
        match decode(cx, cz, &bytes) {
            Some(chunk) => {
                self.chunks.insert((cx, cz), chunk);
                true
            }
            None => {
                log::warn!("chunk salvo inválido ({}): será gerado de novo", path.display());
                false
            }
        }
    }

    /// Define a pasta onde os chunks são salvos e lidos (criada se não existe).
    pub fn set_save_dir(&mut self, dir: Option<PathBuf>) {
        if let Some(d) = &dir {
            let _ = fs::create_dir_all(d);
        }
        self.save_dir = dir;
        self.load_tiles();
        self.load_signs();
    }

    /// Grava todos os chunks que mudaram desde a última vez. Devolve quantos.
    pub fn save_dirty(&mut self) -> usize {
        let Some(dir) = self.save_dir.clone() else { return 0 };
        let _ = fs::create_dir_all(&dir);
        self.save_tiles();
        self.save_signs();
        let mut saved = 0;
        let keys: Vec<(i32, i32)> = self.chunks.iter().filter(|(_, c)| c.dirty).map(|(k, _)| *k).collect();
        for (cx, cz) in keys {
            let bytes = encode(&self.chunks[&(cx, cz)]);
            let path = dir.join(format!("c.{cx}.{cz}.bin"));
            let tmp = dir.join(format!("c.{cx}.{cz}.tmp"));
            // grava num arquivo temporário e troca, para uma queda no meio não estragar o chunk antigo
            if fs::write(&tmp, &bytes).is_ok() && fs::rename(&tmp, &path).is_ok() {
                self.chunks.get_mut(&(cx, cz)).unwrap().dirty = false;
                saved += 1;
            }
        }
        saved
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_saved_chunk_comes_back_identical_and_populated() {
        let dir = std::env::temp_dir().join(format!("mcr-save-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let mut w = World::new(777);
        w.set_save_dir(Some(dir.clone()));
        for x in 0..=2 {
            for z in 0..=2 {
                w.load(x, z);
            }
        }
        // uma edição no chunk 1,1 e uma construção bem visível
        w.set_block_meta_notify(20, 90, 20, 35, 11);
        let before: Vec<u8> = (0..128).map(|y| w.block(20, y, 20)).collect();
        let saved = w.save_dirty();
        assert!(saved >= 9, "salvou {saved}");

        let mut w2 = World::new(777);
        w2.set_save_dir(Some(dir.clone()));
        w2.load(1, 1);
        let after: Vec<u8> = (0..128).map(|y| w2.block(20, y, 20)).collect();
        assert_eq!(before, after);
        assert_eq!(w2.block(20, 90, 20), 35);
        assert_eq!(w2.meta(20, 90, 20), 11);
        assert!(w2.chunk(1, 1).unwrap().populated);
        assert_eq!(w2.stored_light(0, 20, 120, 20), w.stored_light(0, 20, 120, 20));
        let _ = fs::remove_dir_all(&dir);
    }
}
