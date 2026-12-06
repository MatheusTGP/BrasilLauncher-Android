//! Gerador de terreno do 1.0: porte fiel de `xj` (ChunkProviderGenerate, mundo normal) do jar original.
//! Etapas, na ordem de `xj.b(cx, cz)`: terreno em blocos → superfície/bedrock → (cavernas, ravinas, estruturas: a portar).
//! O vetor de blocos tem 16×128×16 bytes, índice `(x << 11) | (z << 7) | y`, como no original.
use std::sync::OnceLock;

use mcr_core::{jrandom::JavaRandom, noise::OctaveNoise};

use crate::{
    biome::{self, Biome},
    genlayer::{self, Layers},
};

pub const HEIGHT: usize = 128;
pub const SEA_LEVEL: i32 = 63;
const COLUMN: usize = HEIGHT;

pub const STONE: u8 = 1;
pub const BEDROCK: u8 = 7;
pub const WATER: u8 = 9;
pub const SAND: u8 = 12;
pub const SANDSTONE: u8 = 24;
pub const ICE: u8 = 79;

/// `me.a(float)` / `me.b(float)`: seno e cosseno por tabela de 65536 entradas, como no original.
fn sin_table() -> &'static [f32; 65536] {
    static TABLE: OnceLock<Box<[f32; 65536]>> = OnceLock::new();
    TABLE.get_or_init(|| {
        let mut t = Box::new([0f32; 65536]);
        for (i, v) in t.iter_mut().enumerate() {
            *v = (i as f64 * std::f64::consts::PI * 2.0 / 65536.0).sin() as f32;
        }
        t
    })
}

pub fn sin(x: f32) -> f32 {
    sin_table()[((x * 10430.378f32) as i32 & 65535) as usize]
}

pub fn cos(x: f32) -> f32 {
    sin_table()[((x * 10430.378f32 + 16384.0f32) as i32 & 65535) as usize]
}

pub struct Terrain {
    /// `xj.n`: o Random do gerador (semeado a cada chunk).
    pub rng: JavaRandom,
    o: OctaveNoise,
    p: OctaveNoise,
    q: OctaveNoise,
    r: OctaveNoise,
    a: OctaveNoise,
    b: OctaveNoise,
    #[allow(dead_code)]
    c: OctaveNoise,
    /// `xj.l`: pesos de vizinhança 5×5.
    weights: [f32; 25],
    pub layers: Layers,
    /// Bloco de topo do bioma de cada coluna, por chunk (`vh.a(x, z).t`, usado pelas cavernas e ravinas).
    tops: std::collections::HashMap<(i32, i32), Vec<u8>>,
    temps: std::collections::HashMap<(i32, i32), Vec<f32>>,
}

impl Terrain {
    /// `ry.a().a(x, z).t`: o bloco de topo do bioma na coluna `(x, z)` do mundo.
    pub fn column_top(&mut self, x: i32, z: i32) -> u8 {
        let key = (x >> 4, z >> 4);
        if !self.tops.contains_key(&key) {
            let tops = self.block_biomes(key.0, key.1).iter().map(|b| b.top).collect();
            self.tops.insert(key, tops);
        }
        self.tops[&key][((x & 15) | ((z & 15) << 4)) as usize]
    }

    pub fn new(seed: i64) -> Self {
        let mut n = JavaRandom::new(seed);
        let o = OctaveNoise::new(&mut n, 16);
        let p = OctaveNoise::new(&mut n, 16);
        let q = OctaveNoise::new(&mut n, 8);
        let r = OctaveNoise::new(&mut n, 4);
        let a = OctaveNoise::new(&mut n, 10);
        let b = OctaveNoise::new(&mut n, 16);
        let c = OctaveNoise::new(&mut n, 8);
        let mut weights = [0f32; 25];
        for x in -2i32..=2 {
            for z in -2i32..=2 {
                let v = (x * x + z * z) as f32 + 0.2f32;
                weights[(x + 2 + (z + 2) * 5) as usize] = 10.0f32 / (v as f64).sqrt() as f32;
            }
        }
        Self { rng: n, o, p, q, r, a, b, c, weights, layers: genlayer::build(seed), tops: Default::default(), temps: Default::default() }
    }

    /// Biomas para a geração (`vh.b(sr[], ...)`, camada `na`).
    fn generation_biomes(&self, x: i32, z: i32, w: i32, h: i32) -> Vec<&'static Biome> {
        self.layers.generation.lock().unwrap().get(x, z, w, h).iter().take((w * h) as usize).map(|&i| biome::biome(i)).collect()
    }

    /// `vh.a(x, z, raio, List)`: toda a área (na escala 1:4 da camada `na`) é de um dos biomas.
    pub fn biomes_viable(&self, x: i32, z: i32, r: i32, ids: &[i32]) -> bool {
        let (x0, z0, x1, z1) = ((x - r) >> 2, (z - r) >> 2, (x + r) >> 2, (z + r) >> 2);
        let (w, h) = (x1 - x0 + 1, z1 - z0 + 1);
        let a = self.layers.generation.lock().unwrap().get(x0, z0, w, h);
        a.iter().take((w * h) as usize).all(|id| ids.contains(id))
    }

    /// `vh.a(x, z, raio, List, Random)`: uma posição (sorteada por reservatório) de um dos biomas na área; `None` se não há.
    pub fn find_biome(&self, x: i32, z: i32, r: i32, ids: &[i32], rng: &mut JavaRandom) -> Option<(i32, i32)> {
        let (x0, z0, x1, z1) = ((x - r) >> 2, (z - r) >> 2, (x + r) >> 2, (z + r) >> 2);
        let (w, h) = (x1 - x0 + 1, z1 - z0 + 1);
        let a = self.layers.generation.lock().unwrap().get(x0, z0, w, h);
        let mut found = None;
        let mut n = 0;
        for (i, id) in a.iter().take((w * h) as usize).enumerate() {
            let i = i as i32;
            let (px, pz) = ((x0 + i % w) << 2, (z0 + i / w) << 2);
            if ids.contains(id) && (found.is_none() || rng.next_int_bound(n + 1) == 0) {
                found = Some((px, pz));
                n += 1;
            }
        }
        found
    }

    /// Biomas por bloco de um chunk (`vh.a(sr[], x*16, z*16, 16, 16)`, camada `df`).
    pub fn block_biomes(&self, cx: i32, cz: i32) -> Vec<&'static Biome> {
        self.layers.block.lock().unwrap().get(cx * 16, cz * 16, 16, 16).iter().map(|&i| biome::biome(i)).collect()
    }

    /// `vh.a(x, y, z)`: temperatura da coluna `(x, z)` do mundo (a altura não a altera no 1.0).
    pub fn temperature_at(&mut self, x: i32, z: i32) -> f32 {
        let key = (x >> 4, z >> 4);
        if !self.temps.contains_key(&key) {
            let t = self.temperatures(key.0, key.1);
            self.temps.insert(key, t);
        }
        self.temps[&key][((x & 15) | ((z & 15) << 4)) as usize]
    }

    /// Temperaturas do chunk (`vh.b(int, int, int, int)`).
    fn temperatures(&self, cx: i32, cz: i32) -> Vec<f32> {
        self.layers
            .temperature
            .lock()
            .unwrap()
            .get(cx * 16, cz * 16, 16, 16)
            .iter()
            .map(|&v| {
                let f = v as f32 / 65536.0f32;
                if f > 1.0 { 1.0 } else { f }
            })
            .collect()
    }

    /// `xj.a(int, int, int, int, int, int, int)`: a densidade em uma grade 5×17×5 por chunk.
    #[allow(clippy::too_many_arguments)]
    fn density(&self, biomes: &[&'static Biome], x: i32, y: i32, z: i32, sx: usize, sy: usize, sz: usize) -> Vec<f64> {
        let mut out = vec![0.0f64; sx * sy * sz];
        let scale = 684.412f64;
        let j = self.a.fill2(x, z, sx, sz, 1.121, 1.121);
        let k = self.b.fill2(x, z, sx, sz, 200.0, 200.0);
        let g = self.q.fill3(x, y, z, sx, sy, sz, scale / 80.0, scale / 160.0, scale / 80.0);
        let h = self.o.fill3(x, y, z, sx, sy, sz, scale, scale, scale);
        let i = self.p.fill3(x, y, z, sx, sy, sz, scale, scale, scale);
        let _ = j;
        let mut idx3 = 0usize;
        let mut idx2 = 0usize;
        let stride = sx + 5;
        for ix in 0..sx {
            for iz in 0..sz {
                let (mut v16, mut v17, mut v18) = (0.0f32, 0.0f32, 0.0f32);
                let center = biomes[ix + 2 + (iz + 2) * stride];
                for dx in -2i32..=2 {
                    for dz in -2i32..=2 {
                        let nb = biomes[(ix as i32 + dx + 2) as usize + ((iz as i32 + dz + 2) as usize) * stride];
                        let mut v24 = self.weights[(dx + 2 + (dz + 2) * 5) as usize] / (nb.min_height + 2.0f32);
                        if nb.min_height > center.min_height {
                            v24 /= 2.0f32;
                        }
                        v16 += nb.max_height * v24;
                        v17 += nb.min_height * v24;
                        v18 += v24;
                    }
                }
                v16 /= v18;
                v17 /= v18;
                v16 = v16 * 0.9f32 + 0.1f32;
                v17 = (v17 * 4.0f32 - 1.0f32) / 8.0f32;
                let mut v50 = k[idx2] / 8000.0;
                if v50 < 0.0 {
                    v50 = -v50 * 0.3;
                }
                v50 = v50 * 3.0 - 2.0;
                if v50 < 0.0 {
                    v50 /= 2.0;
                    if v50 < -1.0 {
                        v50 = -1.0;
                    }
                    v50 /= 1.4;
                    v50 /= 2.0;
                } else {
                    if v50 > 1.0 {
                        v50 = 1.0;
                    }
                    v50 /= 8.0;
                }
                idx2 += 1;
                for iy in 0..sy {
                    let mut v56 = v17 as f64;
                    let v26 = v16 as f64;
                    v56 += v50 * 0.2;
                    v56 = v56 * sy as f64 / 16.0;
                    let v28 = sy as f64 / 2.0 + v56 * 4.0;
                    let mut v32 = (iy as f64 - v28) * 12.0 * 128.0 / HEIGHT as f64 / v26;
                    if v32 < 0.0 {
                        v32 *= 4.0;
                    }
                    let v34 = h[idx3] / 512.0;
                    let v36 = i[idx3] / 512.0;
                    let v38 = (g[idx3] / 10.0 + 1.0) / 2.0;
                    let mut v30 = if v38 < 0.0 {
                        v34
                    } else if v38 > 1.0 {
                        v36
                    } else {
                        v34 + (v36 - v34) * v38
                    };
                    v30 -= v32;
                    if iy > sy - 4 {
                        let v40 = ((iy - (sy - 4)) as f32 / 3.0f32) as f64;
                        v30 = v30 * (1.0 - v40) + -10.0 * v40;
                    }
                    out[idx3] = v30;
                    idx3 += 1;
                }
            }
        }
        out
    }

    /// `xj.a(int, int, byte[])`: forma o terreno (pedra e água) a partir da densidade.
    pub fn shape(&self, cx: i32, cz: i32) -> Vec<u8> {
        let mut blocks = vec![0u8; 16 * COLUMN * 16];
        let (sx, sy, sz) = (5usize, HEIGHT / 8 + 1, 5usize);
        let biomes = self.generation_biomes(cx * 4 - 2, cz * 4 - 2, (sx + 5) as i32, (sz + 5) as i32);
        let d = self.density(&biomes, cx * 4, 0, cz * 4, sx, sy, sz);
        let at = |x: usize, z: usize, y: usize| d[(x * sz + z) * sy + y];
        for i in 0..4usize {
            for j in 0..4usize {
                for k in 0..HEIGHT / 8 {
                    let mut v15 = at(i, j, k);
                    let mut v17 = at(i, j + 1, k);
                    let mut v19 = at(i + 1, j, k);
                    let mut v21 = at(i + 1, j + 1, k);
                    let v23 = (at(i, j, k + 1) - v15) * 0.125;
                    let v25 = (at(i, j + 1, k + 1) - v17) * 0.125;
                    let v27 = (at(i + 1, j, k + 1) - v19) * 0.125;
                    let v29 = (at(i + 1, j + 1, k + 1) - v21) * 0.125;
                    for l in 0..8usize {
                        let mut v34 = v15;
                        let mut v36 = v17;
                        let v38 = (v19 - v15) * 0.25;
                        let v40 = (v21 - v17) * 0.25;
                        for m in 0..4usize {
                            let mut pos = ((m + i * 4) << 11) | ((j * 4) << 7) | (k * 8 + l);
                            let mut v47 = v34;
                            let v49 = (v36 - v34) * 0.25;
                            v47 -= v49;
                            for _ in 0..4 {
                                v47 += v49;
                                blocks[pos] = if v47 > 0.0 {
                                    STONE
                                } else if (k * 8 + l) < SEA_LEVEL as usize {
                                    WATER
                                } else {
                                    0
                                };
                                pos += 128;
                            }
                            v34 += v38;
                            v36 += v40;
                        }
                        v15 += v23;
                        v17 += v25;
                        v19 += v27;
                        v21 += v29;
                    }
                }
            }
        }
        blocks
    }

    /// `xj.a(int, int, byte[], sr[])`: camadas de superfície (grama, terra, areia, gelo) e bedrock.
    pub fn surface(&mut self, cx: i32, cz: i32, blocks: &mut [u8], biomes: &[&'static Biome]) {
        let s = 0.03125f64;
        let noise = self.r.fill3(cx * 16, cz * 16, 0, 16, 16, 1, s * 2.0, s * 2.0, s * 2.0);
        let temps = self.temperatures(cx, cz);
        for z in 0..16usize {
            for x in 0..16usize {
                let temp = temps[x + z * 16];
                let bio = biomes[x + z * 16];
                let depth = (noise[z + x * 16] / 3.0 + 3.0 + self.rng.next_double() * 0.25) as i32;
                let mut run = -1i32;
                let mut top = bio.top;
                let mut filler = bio.filler;
                for y in (0..HEIGHT as i32).rev() {
                    let at = (x * 16 + z) * HEIGHT + y as usize;
                    if y <= self.rng.next_int_bound(5) {
                        blocks[at] = BEDROCK;
                        continue;
                    }
                    let cur = blocks[at];
                    if cur == 0 {
                        run = -1;
                    } else if cur == STONE {
                        if run == -1 {
                            if depth <= 0 {
                                top = 0;
                                filler = STONE;
                            } else if y >= SEA_LEVEL - 4 && y <= SEA_LEVEL + 1 {
                                top = bio.top;
                                filler = bio.filler;
                            }
                            if y < SEA_LEVEL && top == 0 {
                                top = if temp < 0.15f32 { ICE } else { WATER };
                            }
                            run = depth;
                            blocks[at] = if y >= SEA_LEVEL - 1 { top } else { filler };
                        } else if run > 0 {
                            run -= 1;
                            blocks[at] = filler;
                            if run == 0 && filler == SAND {
                                run = self.rng.next_int_bound(4);
                                filler = SANDSTONE;
                            }
                        }
                    }
                }
            }
        }
    }

    /// Semeia o Random do gerador para o chunk, como no começo de `xj.b`.
    pub fn seed_chunk(&mut self, cx: i32, cz: i32) {
        self.rng.set_seed((cx as i64).wrapping_mul(341873128712).wrapping_add((cz as i64).wrapping_mul(132897987541)));
    }
}

/// Todas as 65536 entradas da tabela de seno (`me.a`), para conferir contra o original.
pub fn sin_table_bits() -> impl Iterator<Item = u32> {
    sin_table().iter().map(|v| v.to_bits())
}
