//! Texturas animadas do 1.0. O fogo (`aep`, TextureFlamesFX) não está no `terrain.png`: o jogo o calcula a cada tique numa grade de
//! 16×20 e escreve o resultado nos tiles 31 e 47.
use mcr_core::jrandom::JavaRandom;

/// Uma chama: as duas grades de 16×20 (`a` atual, `b` de trabalho).
#[derive(Clone)]
struct Flame {
    a: Vec<f32>,
    b: Vec<f32>,
}

impl Default for Flame {
    fn default() -> Self {
        Self { a: vec![0.0; 320], b: vec![0.0; 320] }
    }
}

impl Flame {
    /// `aep.a()`: cada célula vira a média das vizinhas de baixo (o calor sobe e esfria); a última linha é sorteada.
    fn tick(&mut self, rng: &mut JavaRandom) {
        for x in 0..16i32 {
            for y in 0..20i32 {
                let mut n = 18;
                let mut f = self.a[(x + ((y + 1) % 20) * 16) as usize] * n as f32;
                for i in x - 1..=x + 1 {
                    for j in y..=y + 1 {
                        if i >= 0 && j >= 0 && i < 16 && j < 20 {
                            f += self.a[(i + j * 16) as usize];
                        }
                        n += 1;
                    }
                }
                self.b[(x + y * 16) as usize] = f / (n as f32 * 1.06f32);
                if y >= 19 {
                    self.b[(x + y * 16) as usize] = (rng.next_double() * rng.next_double() * rng.next_double() * 4.0 + rng.next_double() * 0.1f32 as f64 + 0.2f32 as f64) as f32;
                }
            }
        }
        std::mem::swap(&mut self.a, &mut self.b);
    }

    /// As 16 primeiras linhas como RGBA, ampliadas para `px`×`px`.
    fn pixels(&self, px: u32) -> Vec<u8> {
        let mut out = vec![0u8; (px * px * 4) as usize];
        for y in 0..px {
            for x in 0..px {
                let f = (self.a[((x * 16 / px) + (y * 16 / px) * 16) as usize] * 1.8f32).clamp(0.0, 1.0);
                let i = ((y * px + x) * 4) as usize;
                out[i] = (f * 155.0 + 100.0) as u8;
                out[i + 1] = (f * f * 255.0) as u8;
                out[i + 2] = (f.powi(10) * 255.0) as u8;
                out[i + 3] = if f < 0.5 { 0 } else { 255 };
            }
        }
        out
    }
}

/// As duas texturas de fogo do jogo (tiles 31 e 47), cada uma com a sua chama.
#[derive(Clone, Default)]
pub struct Flames {
    flames: [Flame; 2],
}

impl Flames {
    pub fn tick(&mut self, rng: &mut JavaRandom) {
        for f in &mut self.flames {
            f.tick(rng);
        }
    }

    pub fn pixels(&self, which: usize, px: u32) -> Vec<u8> {
        self.flames[which % 2].pixels(px.max(1))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_flame_is_hot_below_and_fades_upward() {
        let mut rng = JavaRandom::new(1);
        let mut f = Flames::default();
        for _ in 0..100 {
            f.tick(&mut rng);
        }
        let p = f.pixels(0, 16);
        let alpha = |row: usize| (0..16).filter(|x| p[(row * 16 + x) * 4 + 3] > 0).count();
        assert!(alpha(15) > 8, "a base devia estar acesa: {}", alpha(15));
        assert!(alpha(0) < alpha(15), "o topo devia ser mais ralo");
    }
}

/// As quatro texturas de líquido calculadas pelo jogo: água parada `gk` (tile 205), água correndo `va` (206, 2×2 tiles), lava parada `yu`
/// (237) e lava correndo `ss` (238, 2×2 tiles).
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum LiquidKind {
    WaterStill,
    WaterFlow,
    LavaStill,
    LavaFlow,
}

#[derive(Clone)]
pub struct LiquidFx {
    pub kind: LiquidKind,
    g: Vec<f32>,
    h: Vec<f32>,
    i: Vec<f32>,
    j: Vec<f32>,
    k: i32,
    rgba: Vec<u8>,
}

impl LiquidFx {
    pub fn new(kind: LiquidKind) -> Self {
        Self { kind, g: vec![0.0; 256], h: vec![0.0; 256], i: vec![0.0; 256], j: vec![0.0; 256], k: 0, rgba: vec![0; 1024] }
    }

    /// O tile do canto e quantos tiles de lado a imagem cobre (`dt.d`, `dt.e`).
    pub fn tile(&self) -> (u32, u32) {
        match self.kind {
            LiquidKind::WaterStill => (205, 1),
            LiquidKind::WaterFlow => (206, 2),
            LiquidKind::LavaStill => (237, 1),
            LiquidKind::LavaFlow => (238, 2),
        }
    }

    pub fn rgba(&self) -> &[u8] {
        &self.rgba
    }

    fn rnd(rng: &mut JavaRandom) -> f64 {
        rng.next_double()
    }

    /// `gk.a()` / `va.a()` / `yu.a()` / `ss.a()`.
    pub fn tick(&mut self, rng: &mut JavaRandom) {
        self.k += 1;
        let water = matches!(self.kind, LiquidKind::WaterStill | LiquidKind::WaterFlow);
        for x in 0..16usize {
            for y in 0..16usize {
                let mut sum = 0.0f32;
                match self.kind {
                    LiquidKind::WaterStill => {
                        for xx in x as i32 - 1..=x as i32 + 1 {
                            sum += self.g[(xx & 15) as usize + y * 16];
                        }
                        self.h[x + y * 16] = sum / 3.3f32 + self.i[x + y * 16] * 0.8f32;
                    }
                    LiquidKind::WaterFlow => {
                        for yy in y as i32 - 2..=y as i32 {
                            sum += self.g[x + (yy & 15) as usize * 16];
                        }
                        self.h[x + y * 16] = sum / 3.2f32 + self.i[x + y * 16] * 0.8f32;
                    }
                    LiquidKind::LavaStill | LiquidKind::LavaFlow => {
                        let dx = ((y as f32 * std::f32::consts::PI * 2.0 / 16.0).sin() * 1.2f32) as i32;
                        let dy = ((x as f32 * std::f32::consts::PI * 2.0 / 16.0).sin() * 1.2f32) as i32;
                        for xx in x as i32 - 1..=x as i32 + 1 {
                            for yy in y as i32 - 1..=y as i32 + 1 {
                                sum += self.g[((xx + dx) & 15) as usize + ((yy + dy) & 15) as usize * 16];
                            }
                        }
                        let at = |a: usize, b: usize| self.i[(a & 15) + (b & 15) * 16];
                        self.h[x + y * 16] = sum / 10.0f32 + (at(x, y) + at(x + 1, y) + at(x + 1, y + 1) + at(x, y + 1)) / 4.0f32 * 0.8f32;
                        let idx = x + y * 16;
                        self.i[idx] += self.j[idx] * 0.01f32;
                        if self.i[idx] < 0.0 {
                            self.i[idx] = 0.0;
                        }
                        self.j[idx] -= 0.06f32;
                        if Self::rnd(rng) < 0.005 {
                            self.j[idx] = 1.5;
                        }
                    }
                }
            }
        }
        if water {
            let (step, decay, chance, spark) = if self.kind == LiquidKind::WaterStill { (0.05f32, 0.1f32, 0.05, 0.5f32) } else { (0.05f32, 0.3f32, 0.2, 0.5f32) };
            for idx in 0..256 {
                self.i[idx] += self.j[idx] * step;
                if self.i[idx] < 0.0 {
                    self.i[idx] = 0.0;
                }
                self.j[idx] -= decay;
                if Self::rnd(rng) < chance {
                    self.j[idx] = spark;
                }
            }
        }
        std::mem::swap(&mut self.h, &mut self.g);
        for p in 0..256usize {
            let src = match self.kind {
                LiquidKind::WaterFlow => self.g[(p as i32 - self.k * 16) as usize & 0xFF],
                LiquidKind::LavaFlow => self.g[(p as i32 - (self.k / 3) * 16) as usize & 0xFF] * 2.0,
                LiquidKind::LavaStill => self.g[p] * 2.0,
                LiquidKind::WaterStill => self.g[p],
            };
            let f = src.clamp(0.0, 1.0);
            let (r, g, b, a) = if water {
                let f2 = f * f;
                ((32.0f32 + f2 * 32.0) as u8, (50.0f32 + f2 * 64.0) as u8, 255u8, (146.0f32 + f2 * 50.0) as u8)
            } else {
                ((f * 100.0f32 + 155.0) as u8, (f * f * 255.0) as u8, (f * f * f * f * 128.0) as u8, 255u8)
            };
            self.rgba[p * 4..p * 4 + 4].copy_from_slice(&[r, g, b, a]);
        }
    }
}

#[cfg(test)]
mod liquid_tests {
    use super::*;

    #[test]
    fn lava_glows_and_water_stays_blue() {
        let mut rng = JavaRandom::new(3);
        let mut lava = LiquidFx::new(LiquidKind::LavaStill);
        let mut water = LiquidFx::new(LiquidKind::WaterStill);
        for _ in 0..600 {
            lava.tick(&mut rng);
            water.tick(&mut rng);
        }
        assert!(lava.rgba().chunks(4).any(|p| p[0] > 200), "a lava devia ter pontos claros");
        assert!(water.rgba().chunks(4).all(|p| p[2] == 255 && p[3] >= 146));
    }
}
