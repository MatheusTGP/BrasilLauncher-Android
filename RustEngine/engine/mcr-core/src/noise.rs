//! Ruído do Minecraft 1.0, porte fiel das classes originais `agk` (NoiseGeneratorPerlin) e `eb` (NoiseGeneratorOctaves) do
//! jar 1.0. Os nomes dos campos seguem o original; a ordem das chamadas a [`JavaRandom`] e a ordem de preenchimento do vetor
//! de saída (x externo, depois z, depois y) precisam ficar iguais, senão o mundo gerado muda.
use crate::jrandom::JavaRandom;

/// `agk`: um gerador de Perlin com tabela de permutação própria e deslocamento aleatório.
pub struct PerlinNoise {
    d: [i32; 512],
    a: f64,
    b: f64,
    c: f64,
}

#[inline]
fn lerp(t: f64, a: f64, b: f64) -> f64 {
    a + t * (b - a)
}

/// Gradiente 2D do original (`a(int, double, double)`): usado quando a altura do bloco amostrado é 1.
#[inline]
fn grad2(hash: i32, x: f64, z: f64) -> f64 {
    let h = hash & 15;
    let v7 = (1 - ((h & 8) >> 3)) as f64 * x;
    let v9 = if h < 4 { 0.0 } else if h != 12 && h != 14 { z } else { x };
    (if h & 1 == 0 { v7 } else { -v7 }) + (if h & 2 == 0 { v9 } else { -v9 })
}

#[inline]
fn grad3(hash: i32, x: f64, y: f64, z: f64) -> f64 {
    let h = hash & 15;
    let u = if h < 8 { x } else { y };
    let v = if h < 4 { y } else if h != 12 && h != 14 { z } else { x };
    (if h & 1 == 0 { u } else { -u }) + (if h & 2 == 0 { v } else { -v })
}

#[inline]
fn fade(t: f64) -> f64 {
    t * t * t * (t * (t * 6.0 - 15.0) + 10.0)
}

/// `(int)v` do Java seguido do ajuste para piso, como o original faz.
#[inline]
fn floor_i(v: f64) -> i32 {
    let i = v as i32; // `as` trunca em direção a zero, como o cast do Java (e satura, que não ocorre aqui)
    if v < i as f64 { i - 1 } else { i }
}

impl PerlinNoise {
    pub fn new(rand: &mut JavaRandom) -> Self {
        let a = rand.next_double() * 256.0;
        let b = rand.next_double() * 256.0;
        let c = rand.next_double() * 256.0;
        let mut d = [0i32; 512];
        for (i, v) in d.iter_mut().enumerate().take(256) {
            *v = i as i32;
        }
        for i in 0..256usize {
            let j = rand.next_int_bound(256 - i as i32) as usize + i;
            d.swap(i, j);
            d[i + 256] = d[i];
        }
        Self { d, a, b, c }
    }

    /// Soma no vetor `out` o ruído de uma caixa `sx × sy × sz` (original: `agk.a(double[], ...)`).
    /// `ox, oy, oz` é o canto, `xs, ys, zs` a escala de cada eixo e `amp` o divisor de amplitude (a frequência da oitava).
    #[allow(clippy::too_many_arguments)]
    pub fn fill(&self, out: &mut [f64], ox: f64, oy: f64, oz: f64, sx: usize, sy: usize, sz: usize, xs: f64, ys: f64, zs: f64, amp: f64) {
        let d = &self.d;
        if sy == 1 {
            let inv = 1.0 / amp;
            let mut n = 0;
            for ix in 0..sx {
                let mut x = ox + ix as f64 * xs + self.a;
                let xi = floor_i(x);
                let x0 = (xi & 0xFF) as usize;
                x -= xi as f64;
                let u = fade(x);
                for iz in 0..sz {
                    let mut z = oz + iz as f64 * zs + self.c;
                    let zi = floor_i(z);
                    let z0 = (zi & 0xFF) as usize;
                    z -= zi as f64;
                    let w = fade(z);
                    let a = d[x0] as usize;
                    let aa = d[a] as usize + z0;
                    let b = d[x0 + 1] as usize;
                    let ba = d[b] as usize + z0;
                    let r72 = lerp(u, grad2(d[aa], x, z), grad3(d[ba], x - 1.0, 0.0, z));
                    let r76 = lerp(u, grad3(d[aa + 1], x, 0.0, z - 1.0), grad3(d[ba + 1], x - 1.0, 0.0, z - 1.0));
                    out[n] += lerp(w, r72, r76) * inv;
                    n += 1;
                }
            }
        } else {
            let inv = 1.0 / amp;
            let mut n = 0;
            let mut last_y: i32 = -1;
            let (mut g1, mut g2, mut g3, mut g4) = (0.0, 0.0, 0.0, 0.0);
            for ix in 0..sx {
                let mut x = ox + ix as f64 * xs + self.a;
                let xi = floor_i(x);
                let x0 = (xi & 0xFF) as usize;
                x -= xi as f64;
                let u = fade(x);
                for iz in 0..sz {
                    let mut z = oz + iz as f64 * zs + self.c;
                    let zi = floor_i(z);
                    let z0 = (zi & 0xFF) as usize;
                    z -= zi as f64;
                    let w = fade(z);
                    for iy in 0..sy {
                        let mut y = oy + iy as f64 * ys + self.b;
                        let yi = floor_i(y);
                        let y0 = (yi & 0xFF) as i32;
                        y -= yi as f64;
                        let v = fade(y);
                        if iy == 0 || y0 != last_y {
                            last_y = y0;
                            let a = d[x0] as usize + y0 as usize;
                            let aa = d[a] as usize + z0;
                            let ab = d[a + 1] as usize + z0;
                            let b = d[x0 + 1] as usize + y0 as usize;
                            let ba = d[b] as usize + z0;
                            let bb = d[b + 1] as usize + z0;
                            g1 = lerp(u, grad3(d[aa], x, y, z), grad3(d[ba], x - 1.0, y, z));
                            g2 = lerp(u, grad3(d[ab], x, y - 1.0, z), grad3(d[bb], x - 1.0, y - 1.0, z));
                            g3 = lerp(u, grad3(d[aa + 1], x, y, z - 1.0), grad3(d[ba + 1], x - 1.0, y, z - 1.0));
                            g4 = lerp(u, grad3(d[ab + 1], x, y - 1.0, z - 1.0), grad3(d[bb + 1], x - 1.0, y - 1.0, z - 1.0));
                        }
                        let l1 = lerp(v, g1, g2);
                        let l2 = lerp(v, g3, g4);
                        out[n] += lerp(w, l1, l2) * inv;
                        n += 1;
                    }
                }
            }
        }
    }
}

/// `eb`: várias oitavas de [`PerlinNoise`], criadas em sequência com o mesmo `Random`.
pub struct OctaveNoise {
    octaves: Vec<PerlinNoise>,
}

impl OctaveNoise {
    pub fn new(rand: &mut JavaRandom, count: usize) -> Self {
        Self { octaves: (0..count).map(|_| PerlinNoise::new(rand)).collect() }
    }

    /// Caixa 3D (original: `eb.a(double[], int, int, int, int, int, int, double, double, double)`).
    /// O vetor de saída tem `sx*sy*sz` valores, com y variando mais rápido, depois z, depois x.
    #[allow(clippy::too_many_arguments)]
    pub fn fill3(&self, x: i32, y: i32, z: i32, sx: usize, sy: usize, sz: usize, xs: f64, ys: f64, zs: f64) -> Vec<f64> {
        let mut out = vec![0.0; sx * sy * sz];
        let mut freq = 1.0f64;
        for o in &self.octaves {
            let mut fx = x as f64 * freq * xs;
            let fy = y as f64 * freq * ys;
            let mut fz = z as f64 * freq * zs;
            // o original reduz x e z mod 2^24 para manter a precisão em coordenadas grandes
            let lx = fx.floor() as i64;
            let lz = fz.floor() as i64;
            fx -= lx as f64;
            fz -= lz as f64;
            fx += (lx % 16_777_216) as f64;
            fz += (lz % 16_777_216) as f64;
            o.fill(&mut out, fx, fy, fz, sx, sy, sz, xs * freq, ys * freq, zs * freq, freq);
            freq /= 2.0;
        }
        out
    }

    /// Caixa 2D (original: `eb.a(double[], int, int, int, int, double, double, double)`): altura 1, y fixo em 10.
    #[allow(clippy::too_many_arguments)]
    pub fn fill2(&self, x: i32, z: i32, sx: usize, sz: usize, xs: f64, zs: f64) -> Vec<f64> {
        self.fill3(x, 10, z, sx, 1, sz, xs, 1.0, zs)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deterministic() {
        let a = OctaveNoise::new(&mut JavaRandom::new(9), 4).fill3(3, 0, -5, 5, 17, 5, 684.412, 684.412, 684.412);
        let b = OctaveNoise::new(&mut JavaRandom::new(9), 4).fill3(3, 0, -5, 5, 17, 5, 684.412, 684.412, 684.412);
        assert_eq!(a, b);
        assert!(a.iter().any(|v| *v != 0.0));
    }
}
