//! Camadas de biomas do 1.0: porte fiel de `jx` (GenLayer) e das suas 17 subclasses do jar original.
//! Nomes originais entre parênteses. O estado de semente (`b`, `c`, `d` no original) e a ordem das chamadas a `next_int` precisam ficar
//! idênticos, senão os biomas mudam. Um detalhe do original reproduzido de propósito: `rk` e `mh` só propagam a semente do mundo
//! para a camada de biomas (`a`), nunca para a de temperatura/umidade (`b`); essas ficam com semente de mundo 0.
use std::sync::{Arc, Mutex};

use crate::biome::{self, *};

const MUL: i64 = 6364136223846793005;
const ADD: i64 = 1442695040888963407;

#[inline]
fn step(v: i64) -> i64 {
    v.wrapping_mul(v.wrapping_mul(MUL).wrapping_add(ADD))
}

/// Estado de semente comum (`jx.b`, `jx.c`, `jx.d`).
struct Base {
    world: i64,
    chunk: i64,
    base: i64,
}

impl Base {
    fn new(seed: i64) -> Self {
        let mut d = seed;
        for _ in 0..3 {
            d = step(d).wrapping_add(seed);
        }
        Self { world: 0, chunk: 0, base: d }
    }

    /// `jx.b(long)` sem a parte da camada pai.
    fn init_world(&mut self, seed: i64) {
        self.world = seed;
        for _ in 0..3 {
            self.world = step(self.world).wrapping_add(self.base);
        }
    }

    /// `jx.a(long, long)`
    fn init_chunk(&mut self, x: i64, z: i64) {
        self.chunk = self.world;
        for v in [x, z, x, z] {
            self.chunk = step(self.chunk).wrapping_add(v);
        }
    }

    /// `jx.a(int)`
    fn next(&mut self, bound: i32) -> i32 {
        let mut r = ((self.chunk >> 24) % bound as i64) as i32;
        if r < 0 {
            r += bound;
        }
        self.chunk = step(self.chunk).wrapping_add(self.world);
        r
    }
}

pub type Node = Arc<Mutex<dyn Layer + Send>>;

pub trait Layer {
    /// `jx.a(int, int, int, int)`: região `w × h` com o canto em `(x, z)`.
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32>;
    /// `jx.b(long)`
    fn seed_world(&mut self, seed: i64);
}

fn node<L: Layer + Send + 'static>(l: L) -> Node {
    Arc::new(Mutex::new(l))
}

/// Implementação comum de `seed_world`: semeia o pai e depois mistura a própria semente.
macro_rules! seeded {
    () => {
        fn seed_world(&mut self, seed: i64) {
            self.base.world = seed;
            if let Some(p) = &self.parent {
                p.lock().unwrap().seed_world(seed);
            }
            self.base.init_world(seed);
        }
    };
}

fn idx(x: i32, z: i32, stride: i32) -> usize {
    (x + z * stride) as usize
}

// ---- aib: ilhas iniciais ----
struct Island {
    base: Base,
}
impl Layer for Island {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                self.base.init_chunk((x + xx) as i64, (z + zz) as i64);
                out[idx(xx, zz, w)] = if self.base.next(10) == 0 { 1 } else { 0 };
            }
        }
        if x > -w && x <= 0 && z > -h && z <= 0 {
            out[(-x + -z * w) as usize] = 1;
        }
        out
    }
    fn seed_world(&mut self, seed: i64) {
        self.base.init_world(seed);
    }
}

// ---- gn (fuzzy) e act (smart): ampliação 2x ----
struct Zoom {
    base: Base,
    parent: Option<Node>,
    fuzzy: bool,
}

impl Zoom {
    fn pick2(&mut self, a: i32, b: i32) -> i32 {
        if self.base.next(2) == 0 { a } else { b }
    }

    fn pick4(&mut self, a: i32, b: i32, c: i32, d: i32) -> i32 {
        if self.fuzzy {
            return match self.base.next(4) {
                0 => a,
                1 => b,
                2 => c,
                _ => d,
            };
        }
        if b == c && c == d {
            b
        } else if a == b && a == c {
            a
        } else if a == b && a == d {
            a
        } else if a == c && a == d {
            a
        } else if a == b && c != d {
            a
        } else if a == c && b != d {
            a
        } else if a == d && b != c {
            a
        } else if b == a && c != d {
            b
        } else if b == c && a != d {
            b
        } else if b == d && a != c {
            b
        } else if c == a && b != d {
            c
        } else if c == b && a != d {
            c
        } else if c == d && a != b {
            c
        } else if d == a && b != c {
            c // sic: o original devolve `c` aqui
        } else if d == b && a != c {
            c // sic
        } else if d == c && a != b {
            c // sic
        } else {
            match self.base.next(4) {
                0 => a,
                1 => b,
                2 => c,
                _ => d,
            }
        }
    }
}

impl Layer for Zoom {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (px, pz) = (x >> 1, z >> 1);
        let (pw, ph) = ((w >> 1) + 3, (h >> 1) + 3);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(px, pz, pw, ph);
        let stride = pw << 1;
        let mut out = vec![0; (pw * 2 * ph * 2) as usize];
        for zz in 0..ph - 1 {
            let mut i = ((zz << 1) * stride) as usize;
            let mut a = p[idx(0, zz, pw)];
            let mut c = p[idx(0, zz + 1, pw)];
            for xx in 0..pw - 1 {
                self.base.init_chunk(((xx + px) << 1) as i64, ((zz + pz) << 1) as i64);
                let b = p[idx(xx + 1, zz, pw)];
                let d = p[idx(xx + 1, zz + 1, pw)];
                out[i] = a;
                let v = self.pick2(a, c);
                out[i + stride as usize] = v;
                i += 1;
                out[i] = self.pick2(a, b);
                let v = self.pick4(a, b, c, d);
                out[i + stride as usize] = v;
                i += 1;
                a = b;
                c = d;
            }
        }
        crop_zoom(&out, stride, w, h, x, z)
    }
    seeded!();
}

/// Recorte final das ampliações: `arraycopy` a partir de `(z & 1, x & 1)`.
fn crop_zoom(src: &[i32], stride: i32, w: i32, h: i32, x: i32, z: i32) -> Vec<i32> {
    let mut out = vec![0; (w * h) as usize];
    for r in 0..h {
        let from = ((r + (z & 1)) * stride + (x & 1)) as usize;
        out[(r * w) as usize..((r + 1) * w) as usize].copy_from_slice(&src[from..from + w as usize]);
    }
    out
}

// ---- jw: ampliação suave (interpolação) ----
struct ZoomSmooth {
    base: Base,
    parent: Option<Node>,
}
impl Layer for ZoomSmooth {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (px, pz) = (x >> 1, z >> 1);
        let (pw, ph) = ((w >> 1) + 3, (h >> 1) + 3);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(px, pz, pw, ph);
        let stride = pw << 1;
        let mut out = vec![0; (pw * 2 * ph * 2) as usize];
        for zz in 0..ph - 1 {
            let mut i = ((zz << 1) * stride) as usize;
            let mut a = p[idx(0, zz, pw)];
            let mut c = p[idx(0, zz + 1, pw)];
            for xx in 0..pw - 1 {
                self.base.init_chunk(((xx + px) << 1) as i64, ((zz + pz) << 1) as i64);
                let b = p[idx(xx + 1, zz, pw)];
                let d = p[idx(xx + 1, zz + 1, pw)];
                out[i] = a;
                let r = self.base.next(256);
                out[i + stride as usize] = a + (c - a) * r / 256;
                i += 1;
                let r = self.base.next(256);
                out[i] = a + (b - a) * r / 256;
                let r1 = self.base.next(256);
                let v20 = a + (b - a) * r1 / 256;
                let r2 = self.base.next(256);
                let v21 = c + (d - c) * r2 / 256;
                let r3 = self.base.next(256);
                out[i + stride as usize] = v20 + (v21 - v20) * r3 / 256;
                i += 1;
                a = b;
                c = d;
            }
        }
        crop_zoom(&out, stride, w, h, x, z)
    }
    seeded!();
}

// ---- tv: acrescenta ilhas e erode ----
struct AddIsland {
    base: Base,
    parent: Option<Node>,
}
impl Layer for AddIsland {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (pw, ph) = (w + 2, h + 2);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, pw, ph);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                let v13 = p[idx(xx, zz, pw)];
                let v14 = p[idx(xx + 2, zz, pw)];
                let v15 = p[idx(xx, zz + 2, pw)];
                let v16 = p[idx(xx + 2, zz + 2, pw)];
                let v17 = p[idx(xx + 1, zz + 1, pw)];
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                let o = idx(xx, zz, w);
                if v17 != 0 || (v13 == 0 && v14 == 0 && v15 == 0 && v16 == 0) {
                    if v17 > 0 && (v13 == 0 || v14 == 0 || v15 == 0 || v16 == 0) {
                        if self.base.next(5) == 0 {
                            out[o] = if v17 == ICE_PLAINS { FROZEN_OCEAN } else { 0 };
                        } else {
                            out[o] = v17;
                        }
                    } else {
                        out[o] = v17;
                    }
                } else {
                    let mut n = 1;
                    let mut pick = 1;
                    if v13 != 0 {
                        let r = self.base.next(n);
                        n += 1;
                        if r == 0 {
                            pick = v13;
                        }
                    }
                    if v14 != 0 {
                        let r = self.base.next(n);
                        n += 1;
                        if r == 0 {
                            pick = v14;
                        }
                    }
                    if v15 != 0 {
                        let r = self.base.next(n);
                        n += 1;
                        if r == 0 {
                            pick = v15;
                        }
                    }
                    if v16 != 0 {
                        let r = self.base.next(n);
                        n += 1;
                        if r == 0 {
                            pick = v16;
                        }
                    }
                    let _ = n;
                    if self.base.next(3) == 0 {
                        out[o] = pick;
                    } else if pick == ICE_PLAINS {
                        out[o] = FROZEN_OCEAN;
                    } else {
                        out[o] = 0;
                    }
                }
            }
        }
        out
    }
    seeded!();
}

// ---- hv: neve ----
struct AddSnow {
    base: Base,
    parent: Option<Node>,
}
impl Layer for AddSnow {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (pw, ph) = (w + 2, h + 2);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, pw, ph);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                let v = p[idx(xx + 1, zz + 1, pw)];
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                out[idx(xx, zz, w)] = if v == 0 {
                    0
                } else if self.base.next(5) == 0 {
                    ICE_PLAINS
                } else {
                    1
                };
            }
        }
        out
    }
    seeded!();
}

// ---- aas: ilhas de cogumelo ----
struct Mushroom {
    base: Base,
    parent: Option<Node>,
}
impl Layer for Mushroom {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (pw, ph) = (w + 2, h + 2);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, pw, ph);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                let v13 = p[idx(xx, zz, pw)];
                let v14 = p[idx(xx + 2, zz, pw)];
                let v15 = p[idx(xx, zz + 2, pw)];
                let v16 = p[idx(xx + 2, zz + 2, pw)];
                let v17 = p[idx(xx + 1, zz + 1, pw)];
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                out[idx(xx, zz, w)] =
                    if v17 == 0 && v13 == 0 && v14 == 0 && v15 == 0 && v16 == 0 && self.base.next(100) == 0 { MUSHROOM_ISLAND } else { v17 };
            }
        }
        out
    }
    seeded!();
}

// ---- sp: valores aleatórios para os rios ----
struct RiverInit {
    base: Base,
    parent: Option<Node>,
}
impl Layer for RiverInit {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x, z, w, h);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                out[idx(xx, zz, w)] = if p[idx(xx, zz, w)] > 0 { self.base.next(2) + 2 } else { 0 };
            }
        }
        out
    }
    seeded!();
}

// ---- xu: contorno dos rios ----
struct River {
    base: Base,
    parent: Option<Node>,
}
impl Layer for River {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (pw, ph) = (w + 2, h + 2);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, pw, ph);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                let v13 = p[idx(xx, zz + 1, pw)];
                let v14 = p[idx(xx + 2, zz + 1, pw)];
                let v15 = p[idx(xx + 1, zz, pw)];
                let v16 = p[idx(xx + 1, zz + 2, pw)];
                let v17 = p[idx(xx + 1, zz + 1, pw)];
                out[idx(xx, zz, w)] = if v17 == 0 || v13 == 0 || v14 == 0 || v15 == 0 || v16 == 0 {
                    RIVER
                } else if v17 == v13 && v17 == v15 && v17 == v14 && v17 == v16 {
                    -1
                } else {
                    RIVER
                };
            }
        }
        out
    }
    seeded!();
}

// ---- acn: suavização ----
struct Smooth {
    base: Base,
    parent: Option<Node>,
}
impl Layer for Smooth {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (pw, ph) = (w + 2, h + 2);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, pw, ph);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                let v13 = p[idx(xx, zz + 1, pw)];
                let v14 = p[idx(xx + 2, zz + 1, pw)];
                let v15 = p[idx(xx + 1, zz, pw)];
                let v16 = p[idx(xx + 1, zz + 2, pw)];
                let mut v17 = p[idx(xx + 1, zz + 1, pw)];
                if v13 == v14 && v15 == v16 {
                    self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                    v17 = if self.base.next(2) == 0 { v13 } else { v15 };
                } else {
                    if v13 == v14 {
                        v17 = v13;
                    }
                    if v15 == v16 {
                        v17 = v15;
                    }
                }
                out[idx(xx, zz, w)] = v17;
            }
        }
        out
    }
    seeded!();
}

// ---- afa: escolhe o bioma de cada célula de terra ----
struct BiomePick {
    base: Base,
    parent: Option<Node>,
}
const PICKABLE: [i32; 6] = [DESERT, FOREST, EXTREME_HILLS, SWAMPLAND, PLAINS, TAIGA];
impl Layer for BiomePick {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x, z, w, h);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                let v = p[idx(xx, zz, w)];
                out[idx(xx, zz, w)] = if v == 0 {
                    0
                } else if v == MUSHROOM_ISLAND {
                    v
                } else if v == 1 {
                    PICKABLE[self.base.next(PICKABLE.len() as i32) as usize]
                } else {
                    ICE_PLAINS
                };
            }
        }
        out
    }
    seeded!();
}

// ---- afc / afd: temperatura e umidade de cada bioma ----
struct ClimateMap {
    base: Base,
    parent: Option<Node>,
    rainfall: bool,
}
impl Layer for ClimateMap {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x, z, w, h);
        p.iter()
            .take((w * h) as usize)
            .map(|&b| if self.rainfall { biome::rainfall_fixed(b) } else { biome::temperature_fixed(b) })
            .collect()
    }
    seeded!();
}

// ---- zy: margem das ilhas de cogumelo ----
struct MushroomShore {
    base: Base,
    parent: Option<Node>,
}
impl Layer for MushroomShore {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let pw = w + 2;
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(x - 1, z - 1, w + 2, h + 2);
        let mut out = vec![0; (w * h) as usize];
        for zz in 0..h {
            for xx in 0..w {
                self.base.init_chunk((xx + x) as i64, (zz + z) as i64);
                let v = p[idx(xx + 1, zz + 1, pw)];
                out[idx(xx, zz, w)] = if v == MUSHROOM_ISLAND {
                    let n = p[idx(xx + 1, zz, pw)];
                    let e = p[idx(xx + 2, zz + 1, pw)];
                    let wst = p[idx(xx, zz + 1, pw)];
                    let s = p[idx(xx + 1, zz + 2, pw)];
                    if n != OCEAN && e != OCEAN && wst != OCEAN && s != OCEAN { v } else { MUSHROOM_SHORE }
                } else {
                    v
                };
            }
        }
        out
    }
    seeded!();
}

// ---- rk / mh: mistura a camada de clima suavizada com o clima do bioma ----
struct ClimateMix {
    base: Base,
    /// `a`: camada de biomas.
    parent: Option<Node>,
    /// `b`: camada de clima que vem sendo suavizada.
    climate: Node,
    n: i32,
    rainfall: bool,
}
impl Layer for ClimateMix {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let biomes = self.parent.as_ref().unwrap().lock().unwrap().get(x, z, w, h);
        let climate = self.climate.lock().unwrap().get(x, z, w, h);
        (0..(w * h) as usize)
            .map(|i| {
                let target = if self.rainfall { biome::rainfall_fixed(biomes[i]) } else { biome::temperature_fixed(biomes[i]) };
                let div = if self.rainfall { self.n + 1 } else { self.n * 2 + 1 };
                climate[i] + (target - climate[i]) / div
            })
            .collect()
    }
    // Sem override no original: `b` (a camada de clima) NÃO recebe a semente do mundo.
    seeded!();
}

// ---- na: junta rios e biomas ----
struct RiverMix {
    base: Base,
    biomes: Node,
    rivers: Node,
}
impl Layer for RiverMix {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let b = self.biomes.lock().unwrap().get(x, z, w, h);
        let r = self.rivers.lock().unwrap().get(x, z, w, h);
        (0..(w * h) as usize)
            .map(|i| {
                if b[i] == OCEAN {
                    b[i]
                } else if r[i] >= 0 {
                    if b[i] == ICE_PLAINS {
                        FROZEN_RIVER
                    } else if b[i] != MUSHROOM_ISLAND && b[i] != MUSHROOM_SHORE {
                        r[i]
                    } else {
                        MUSHROOM_SHORE
                    }
                } else {
                    b[i]
                }
            })
            .collect()
    }
    fn seed_world(&mut self, seed: i64) {
        self.biomes.lock().unwrap().seed_world(seed);
        self.rivers.lock().unwrap().seed_world(seed);
        self.base.init_world(seed);
    }
}

// ---- df: ampliação 4x com células de Voronoi ----
struct Voronoi {
    base: Base,
    parent: Option<Node>,
}
impl Layer for Voronoi {
    fn get(&mut self, x: i32, z: i32, w: i32, h: i32) -> Vec<i32> {
        let (x, z) = (x - 2, z - 2);
        let shift = 2;
        let size = 1i32 << shift;
        let (px, pz) = (x >> shift, z >> shift);
        let (pw, ph) = ((w >> shift) + 3, (h >> shift) + 3);
        let p = self.parent.as_ref().unwrap().lock().unwrap().get(px, pz, pw, ph);
        let (ow, oh) = (pw << shift, ph << shift);
        let mut out = vec![0; (ow * oh) as usize];
        let jitter = |base: &mut Base| (base.next(1024) as f64 / 1024.0 - 0.5) * (size as f64 * 0.9);
        for zz in 0..ph - 1 {
            let mut v16 = p[idx(0, zz, pw)];
            let mut v17 = p[idx(0, zz + 1, pw)];
            for xx in 0..pw - 1 {
                self.base.init_chunk(((xx + px) << shift) as i64, ((zz + pz) << shift) as i64);
                let d21 = jitter(&mut self.base);
                let d23 = jitter(&mut self.base);
                self.base.init_chunk(((xx + px + 1) << shift) as i64, ((zz + pz) << shift) as i64);
                let d25 = jitter(&mut self.base) + size as f64;
                let d27 = jitter(&mut self.base);
                self.base.init_chunk(((xx + px) << shift) as i64, ((zz + pz + 1) << shift) as i64);
                let d29 = jitter(&mut self.base);
                let d31 = jitter(&mut self.base) + size as f64;
                self.base.init_chunk(((xx + px + 1) << shift) as i64, ((zz + pz + 1) << shift) as i64);
                let d33 = jitter(&mut self.base) + size as f64;
                let d35 = jitter(&mut self.base) + size as f64;
                let v37 = p[idx(xx + 1, zz, pw)];
                let v38 = p[idx(xx + 1, zz + 1, pw)];
                for a in 0..size {
                    let mut o = (((zz << shift) + a) * ow + (xx << shift)) as usize;
                    for b in 0..size {
                        let (fa, fb) = (a as f64, b as f64);
                        let d42 = (fa - d23) * (fa - d23) + (fb - d21) * (fb - d21);
                        let d44 = (fa - d27) * (fa - d27) + (fb - d25) * (fb - d25);
                        let d46 = (fa - d31) * (fa - d31) + (fb - d29) * (fb - d29);
                        let d48 = (fa - d35) * (fa - d35) + (fb - d33) * (fb - d33);
                        out[o] = if d42 < d44 && d42 < d46 && d42 < d48 {
                            v16
                        } else if d44 < d42 && d44 < d46 && d44 < d48 {
                            v37
                        } else if d46 < d42 && d46 < d44 && d46 < d48 {
                            v17
                        } else {
                            v38
                        };
                        o += 1;
                    }
                }
                v16 = v37;
                v17 = v38;
            }
        }
        let mut res = vec![0; (w * h) as usize];
        for r in 0..h {
            let from = ((r + (z & (size - 1))) * (pw << shift) + (x & (size - 1))) as usize;
            res[(r * w) as usize..((r + 1) * w) as usize].copy_from_slice(&out[from..from + w as usize]);
        }
        res
    }
    seeded!();
}

fn zoom_n(seed: i64, mut parent: Node, count: i32) -> Node {
    for i in 0..count {
        parent = node(Zoom { base: Base::new(seed + i as i64), parent: Some(parent), fuzzy: false });
    }
    parent
}

fn smooth_zoom_n(seed: i64, mut parent: Node, count: i32) -> Node {
    for i in 0..count {
        parent = node(ZoomSmooth { base: Base::new(seed + i as i64), parent: Some(parent) });
    }
    parent
}

/// As quatro camadas públicas de `jx.a(long)`.
pub struct Layers {
    /// Biomas para a geração do terreno (`na`).
    pub generation: Node,
    /// Biomas por bloco (`df`).
    pub block: Node,
    /// Temperatura em 16.16.
    pub temperature: Node,
    /// Umidade em 16.16.
    pub rainfall: Node,
}

/// `jx.a(long)`: monta a pilha de camadas, na mesma ordem do original.
pub fn build(seed: i64) -> Layers {
    let island = node(Island { base: Base::new(1) });
    let v10 = node(Zoom { base: Base::new(2000), parent: Some(island), fuzzy: true });
    let v11 = node(AddIsland { base: Base::new(1), parent: Some(v10) });
    let v12 = node(Zoom { base: Base::new(2001), parent: Some(v11), fuzzy: false });
    let v13 = node(AddIsland { base: Base::new(2), parent: Some(v12) });
    let v14 = node(AddSnow { base: Base::new(2), parent: Some(v13) });
    let v15 = node(Zoom { base: Base::new(2002), parent: Some(v14), fuzzy: false });
    let v16 = node(AddIsland { base: Base::new(3), parent: Some(v15) });
    let v17 = node(Zoom { base: Base::new(2003), parent: Some(v16), fuzzy: false });
    let v18 = node(AddIsland { base: Base::new(4), parent: Some(v17) });
    let v19 = node(Mushroom { base: Base::new(5), parent: Some(v18) });
    let rings = 4;

    // cadeia dos rios
    let mut rv = zoom_n(1000, v19.clone(), 0);
    rv = node(RiverInit { base: Base::new(100), parent: Some(rv) });
    rv = zoom_n(1000, rv, rings + 2);
    rv = node(River { base: Base::new(1), parent: Some(rv) });
    rv = node(Smooth { base: Base::new(1000), parent: Some(rv) });

    // cadeia dos biomas
    let mut bio = zoom_n(1000, v19, 0);
    bio = node(BiomePick { base: Base::new(200), parent: Some(bio) });
    bio = zoom_n(1000, bio, 2);
    let mut temp: Node = node(ClimateMap { base: Base::new(0), parent: Some(bio.clone()), rainfall: false });
    let mut rain: Node = node(ClimateMap { base: Base::new(0), parent: Some(bio.clone()), rainfall: true });
    for i in 0..rings {
        bio = node(Zoom { base: Base::new(1000 + i as i64), parent: Some(bio), fuzzy: false });
        if i == 0 {
            bio = node(AddIsland { base: Base::new(3), parent: Some(bio) });
        }
        if i == 0 {
            bio = node(MushroomShore { base: Base::new(1000), parent: Some(bio) });
        }
        temp = node(ZoomSmooth { base: Base::new(1000 + i as i64), parent: Some(temp) });
        temp = node(ClimateMix { base: Base::new(0), parent: Some(bio.clone()), climate: temp, n: i, rainfall: false });
        rain = node(ZoomSmooth { base: Base::new(1000 + i as i64), parent: Some(rain) });
        rain = node(ClimateMix { base: Base::new(0), parent: Some(bio.clone()), climate: rain, n: i, rainfall: true });
    }
    bio = node(Smooth { base: Base::new(1000), parent: Some(bio) });
    let generation = node(RiverMix { base: Base::new(100), biomes: bio, rivers: rv });
    temp = smooth_zoom_n(1000, temp, 2);
    rain = smooth_zoom_n(1000, rain, 2);
    let block = node(Voronoi { base: Base::new(10), parent: Some(generation.clone()) });

    generation.lock().unwrap().seed_world(seed);
    temp.lock().unwrap().seed_world(seed);
    rain.lock().unwrap().seed_world(seed);
    block.lock().unwrap().seed_world(seed);
    Layers { generation, block, temperature: temp, rainfall: rain }
}
