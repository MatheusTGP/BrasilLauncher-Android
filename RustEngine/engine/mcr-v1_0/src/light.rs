//! Luz e mapa de alturas de um chunk recém-gerado: porte fiel de `zx.c()` do jar original (a parte vertical da luz do céu).
//! A propagação horizontal (`ry.c(bn, x, y, z)`) vem depois, junto com o mundo e a população.
use crate::block_data::LIGHT_OPACITY;
use crate::terrain::HEIGHT;

/// Vetor de nibbles de 4 bits (`up` no original), índice `(x << 11) | (z << 7) | y`.
#[derive(Clone)]
pub struct Nibbles(pub Vec<u8>);

impl Nibbles {
    pub fn new(len_blocks: usize) -> Self {
        Self(vec![0; len_blocks >> 1])
    }

    pub fn get(&self, x: usize, y: usize, z: usize) -> u8 {
        let i = (x << 11) | (z << 7) | y;
        let v = self.0[i >> 1];
        if i & 1 == 0 { v & 15 } else { (v >> 4) & 15 }
    }

    pub fn set(&mut self, x: usize, y: usize, z: usize, value: u8) {
        let i = (x << 11) | (z << 7) | y;
        let b = &mut self.0[i >> 1];
        *b = if i & 1 == 0 { (*b & 0xF0) | (value & 15) } else { (*b & 0x0F) | ((value & 15) << 4) };
    }
}

/// Resultado de `zx.c()`: mapa de alturas (índice `(z << 4) | x`) e luz do céu.
pub struct InitialLight {
    pub height_map: [u8; 256],
    pub sky: Nibbles,
    /// `zx.k`: a menor altura do mapa.
    pub min_height: i32,
}

pub fn initial_light(blocks: &[u8]) -> InitialLight {
    let mut height_map = [0u8; 256];
    let mut sky = Nibbles::new(blocks.len());
    let mut lowest = HEIGHT as i32 - 1;
    for x in 0..16usize {
        for z in 0..16usize {
            let base = (x << 11) | (z << 7);
            let mut h = HEIGHT - 1;
            while h > 0 && LIGHT_OPACITY[blocks[base + h - 1] as usize] == 0 {
                h -= 1;
            }
            height_map[(z << 4) | x] = h as u8;
            lowest = lowest.min(h as i32);

            let mut light = 15i32;
            let mut y = HEIGHT - 1;
            loop {
                light -= LIGHT_OPACITY[blocks[base + y] as usize] as i32;
                if light > 0 {
                    sky.set(x, y, z, light as u8);
                }
                y = y.wrapping_sub(1);
                if y == 0 || y > HEIGHT || light <= 0 {
                    break;
                }
            }
        }
    }
    InitialLight { height_map, sky, min_height: lowest }
}
