//! Cavernas e ravinas do 1.0: porte fiel de `bz` (MapGenBase), `ln` (cavernas) e `rf` (ravinas) do jar original.
//! `bz.a` percorre os 17×17 chunks ao redor; cada um semeia o seu `Random` e pode iniciar "minhocas" que escavam o chunk alvo.
use mcr_core::jrandom::JavaRandom;

use crate::terrain::{cos, sin, Terrain, BEDROCK, HEIGHT};

const PI: f32 = std::f32::consts::PI;
const GRASS: u8 = 2;
const DIRT: u8 = 3;
const STONE: u8 = 1;
const WATER_FLOWING: u8 = 8;
const WATER: u8 = 9;
const LAVA_FLOWING: u8 = 10;
const RADIUS: i32 = 8;

#[inline]
fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

/// `bz.a(ej, ry, int, int, byte[])`: o laço comum; `each` é o `a(ry, int, int, int, int, byte[])` de cada subclasse.
fn map_gen(t: &mut Terrain, world_seed: i64, cx: i32, cz: i32, blocks: &mut [u8], ravine: bool) {
    let mut b = JavaRandom::new(0);
    b.set_seed(world_seed);
    let v7 = b.next_long();
    let v9 = b.next_long();
    for sx in (cx - RADIUS)..=(cx + RADIUS) {
        for sz in (cz - RADIUS)..=(cz + RADIUS) {
            let v13 = (sx as i64).wrapping_mul(v7);
            let v15 = (sz as i64).wrapping_mul(v9);
            b.set_seed(v13 ^ v15 ^ world_seed);
            if ravine {
                ravine_source(t, &mut b, sx, sz, cx, cz, blocks);
            } else {
                cave_source(t, &mut b, sx, sz, cx, cz, blocks);
            }
        }
    }
}

impl Terrain {
    /// `xj.w.a(...)`: cavernas.
    pub fn caves(&mut self, world_seed: i64, cx: i32, cz: i32, blocks: &mut [u8]) {
        map_gen(self, world_seed, cx, cz, blocks, false);
    }

    /// `xj.x.a(...)`: ravinas.
    pub fn ravines(&mut self, world_seed: i64, cx: i32, cz: i32, blocks: &mut [u8]) {
        map_gen(self, world_seed, cx, cz, blocks, true);
    }
}

// ---------------------------------------------------------------- cavernas (ln)

fn cave_source(t: &mut Terrain, b: &mut JavaRandom, sx: i32, sz: i32, cx: i32, cz: i32, blocks: &mut [u8]) {
    let mut count = {
        let a = b.next_int_bound(40) + 1;
        let a = b.next_int_bound(a) + 1;
        b.next_int_bound(a)
    };
    if b.next_int_bound(15) != 0 {
        count = 0;
    }
    for _ in 0..count {
        let x = (sx * 16 + b.next_int_bound(16)) as f64;
        let y = {
            let inner = b.next_int_bound(HEIGHT as i32 - 8) + 8;
            b.next_int_bound(inner) as f64
        };
        let z = (sz * 16 + b.next_int_bound(16)) as f64;
        let mut tunnels = 1;
        if b.next_int_bound(4) == 0 {
            let seed = b.next_long();
            let radius = 1.0f32 + b.next_float() * 6.0f32;
            cave_worm(t, seed, cx, cz, blocks, x, y, z, radius, 0.0, 0.0, -1, -1, 0.5);
            tunnels += b.next_int_bound(4);
        }
        for _ in 0..tunnels {
            let yaw = b.next_float() * PI * 2.0f32;
            let pitch = (b.next_float() - 0.5f32) * 2.0f32 / 8.0f32;
            let mut radius = b.next_float() * 2.0f32 + b.next_float();
            if b.next_int_bound(10) == 0 {
                radius *= b.next_float() * b.next_float() * 3.0f32 + 1.0f32;
            }
            let seed = b.next_long();
            cave_worm(t, seed, cx, cz, blocks, x, y, z, radius, yaw, pitch, 0, 0, 1.0);
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn cave_worm(
    t: &mut Terrain,
    seed: i64,
    tcx: i32,
    tcz: i32,
    blocks: &mut [u8],
    mut x: f64,
    mut y: f64,
    mut z: f64,
    radius: f32,
    mut yaw: f32,
    mut pitch: f32,
    mut step: i32,
    mut length: i32,
    vertical: f64,
) {
    let (center_x, center_z) = ((tcx * 16 + 8) as f64, (tcz * 16 + 8) as f64);
    let (mut v23, mut v24) = (0.0f32, 0.0f32);
    let mut r = JavaRandom::new(seed);
    if length <= 0 {
        let v26 = RADIUS * 16 - 16;
        length = v26 - r.next_int_bound(v26 / 4);
    }
    let mut whole = false;
    if step == -1 {
        step = length / 2;
        whole = true;
    }
    let v27 = r.next_int_bound(length / 2) + length / 4;
    let steep = r.next_int_bound(6) == 0;

    while step < length {
        let v29 = 1.5f64 + (sin(step as f32 * PI / length as f32) * radius * 1.0f32) as f64;
        let v31 = v29 * vertical;
        let cp = cos(pitch);
        let sp = sin(pitch);
        x += (cos(yaw) * cp) as f64;
        y += sp as f64;
        z += (sin(yaw) * cp) as f64;
        pitch *= if steep { 0.92f32 } else { 0.7f32 };
        pitch += v24 * 0.1f32;
        yaw += v23 * 0.1f32;
        v24 *= 0.9f32;
        v23 *= 0.75f32;
        v24 += (r.next_float() - r.next_float()) * r.next_float() * 2.0f32;
        v23 += (r.next_float() - r.next_float()) * r.next_float() * 4.0f32;
        if !whole && step == v27 && radius > 1.0f32 && length > 0 {
            let s1 = r.next_long();
            let r1 = r.next_float() * 0.5f32 + 0.5f32;
            cave_worm(t, s1, tcx, tcz, blocks, x, y, z, r1, yaw - (std::f64::consts::PI / 2.0) as f32, pitch / 3.0f32, step, length, 1.0);
            let s2 = r.next_long();
            let r2 = r.next_float() * 0.5f32 + 0.5f32;
            cave_worm(t, s2, tcx, tcz, blocks, x, y, z, r2, yaw + (std::f64::consts::PI / 2.0) as f32, pitch / 3.0f32, step, length, 1.0);
            return;
        }
        if whole || r.next_int_bound(4) != 0 {
            let dx = x - center_x;
            let dz = z - center_z;
            let left = (length - step) as f64;
            let reach = (radius + 2.0f32 + 16.0f32) as f64;
            if dx * dx + dz * dz - left * left > reach * reach {
                return;
            }
            if !(x < center_x - 16.0 - v29 * 2.0) && !(z < center_z - 16.0 - v29 * 2.0) && !(x > center_x + 16.0 + v29 * 2.0) && !(z > center_z + 16.0 + v29 * 2.0) {
                let mut x0 = floor(x - v29) - tcx * 16 - 1;
                let mut x1 = floor(x + v29) - tcx * 16 + 1;
                let mut y0 = floor(y - v31) - 1;
                let mut y1 = floor(y + v31) + 1;
                let mut z0 = floor(z - v29) - tcz * 16 - 1;
                let mut z1 = floor(z + v29) - tcz * 16 + 1;
                x0 = x0.max(0);
                x1 = x1.min(16);
                y0 = y0.max(1);
                y1 = y1.min(HEIGHT as i32 - 8);
                z0 = z0.max(0);
                z1 = z1.min(16);

                let mut water = false;
                let mut ix = x0;
                while !water && ix < x1 {
                    let mut iz = z0;
                    while !water && iz < z1 {
                        let mut iy = y1 + 1;
                        while !water && iy >= y0 - 1 {
                            if iy >= 0 && iy < HEIGHT as i32 {
                                let at = ((ix * 16 + iz) as usize) * HEIGHT + iy as usize;
                                if blocks[at] == WATER_FLOWING || blocks[at] == WATER {
                                    water = true;
                                }
                                if iy != y0 - 1 && ix != x0 && ix != x1 - 1 && iz != z0 && iz != z1 - 1 {
                                    iy = y0;
                                }
                            }
                            iy -= 1;
                        }
                        iz += 1;
                    }
                    ix += 1;
                }

                if !water {
                    for ix in x0..x1 {
                        let v63 = ((ix + tcx * 16) as f64 + 0.5 - x) / v29;
                        for iz in z0..z1 {
                            let v46 = ((iz + tcz * 16) as f64 + 0.5 - z) / v29;
                            let mut at: isize = (ix * 16 + iz) as isize * HEIGHT as isize + y1 as isize;
                            let mut grass = false;
                            if v63 * v63 + v46 * v46 < 1.0 {
                                let mut iy = y1 - 1;
                                while iy >= y0 {
                                    let v51 = (iy as f64 + 0.5 - y) / v31;
                                    if v51 > -0.7 && v63 * v63 + v51 * v51 + v46 * v46 < 1.0 {
                                        let cur = blocks[at as usize];
                                        if cur == GRASS {
                                            grass = true;
                                        }
                                        if cur == STONE || cur == DIRT || cur == GRASS {
                                            if iy < 10 {
                                                blocks[at as usize] = LAVA_FLOWING;
                                            } else {
                                                blocks[at as usize] = 0;
                                                if grass && blocks[at as usize - 1] == DIRT {
                                                    blocks[at as usize - 1] = t.column_top(ix + tcx * 16, iz + tcz * 16);
                                                }
                                            }
                                        }
                                    }
                                    at -= 1;
                                    iy -= 1;
                                }
                            }
                        }
                    }
                    if whole {
                        break;
                    }
                }
            }
        }
        step += 1;
    }
}

// ---------------------------------------------------------------- ravinas (rf)

fn ravine_source(t: &mut Terrain, b: &mut JavaRandom, sx: i32, sz: i32, cx: i32, cz: i32, blocks: &mut [u8]) {
    if b.next_int_bound(50) == 0 {
        let x = (sx * 16 + b.next_int_bound(16)) as f64;
        let y = {
            let inner = b.next_int_bound(40) + 8;
            (b.next_int_bound(inner) + 20) as f64
        };
        let z = (sz * 16 + b.next_int_bound(16)) as f64;
        let yaw = b.next_float() * PI * 2.0f32;
        let pitch = (b.next_float() - 0.5f32) * 2.0f32 / 8.0f32;
        let radius = (b.next_float() * 2.0f32 + b.next_float()) * 2.0f32;
        let seed = b.next_long();
        ravine_worm(t, seed, cx, cz, blocks, x, y, z, radius, yaw, pitch, 0, 0, 3.0);
    }
}

#[allow(clippy::too_many_arguments)]
fn ravine_worm(
    t: &mut Terrain,
    seed: i64,
    tcx: i32,
    tcz: i32,
    blocks: &mut [u8],
    mut x: f64,
    mut y: f64,
    mut z: f64,
    radius: f32,
    mut yaw: f32,
    mut pitch: f32,
    mut step: i32,
    mut length: i32,
    vertical: f64,
) {
    let mut r = JavaRandom::new(seed);
    let (center_x, center_z) = ((tcx * 16 + 8) as f64, (tcz * 16 + 8) as f64);
    let (mut v24, mut v25) = (0.0f32, 0.0f32);
    if length <= 0 {
        let v26 = RADIUS * 16 - 16;
        length = v26 - r.next_int_bound(v26 / 4);
    }
    let mut whole = false;
    if step == -1 {
        step = length / 2;
        whole = true;
    }
    let mut widths = [0f32; 1024];
    let mut v27 = 1.0f32;
    // laço original: o primeiro elemento sempre sorteia a largura; os outros só quando nextInt(3) == 0
    for (i, w) in widths.iter_mut().enumerate().take(HEIGHT) {
        if i == 0 || r.next_int_bound(3) == 0 {
            v27 = 1.0f32 + r.next_float() * r.next_float() * 1.0f32;
        }
        *w = v27 * v27;
    }

    while step < length {
        let mut v57 = 1.5f64 + (sin(step as f32 * PI / length as f32) * radius * 1.0f32) as f64;
        let mut v30 = v57 * vertical;
        v57 *= r.next_float() as f64 * 0.25 + 0.75;
        v30 *= r.next_float() as f64 * 0.25 + 0.75;
        let cp = cos(pitch);
        let sp = sin(pitch);
        x += (cos(yaw) * cp) as f64;
        y += sp as f64;
        z += (sin(yaw) * cp) as f64;
        pitch *= 0.7f32;
        pitch += v25 * 0.05f32;
        yaw += v24 * 0.05f32;
        v25 *= 0.8f32;
        v24 *= 0.5f32;
        v25 += (r.next_float() - r.next_float()) * r.next_float() * 2.0f32;
        v24 += (r.next_float() - r.next_float()) * r.next_float() * 4.0f32;
        if whole || r.next_int_bound(4) != 0 {
            let dx = x - center_x;
            let dz = z - center_z;
            let left = (length - step) as f64;
            let reach = (radius + 2.0f32 + 16.0f32) as f64;
            if dx * dx + dz * dz - left * left > reach * reach {
                return;
            }
            if !(x < center_x - 16.0 - v57 * 2.0) && !(z < center_z - 16.0 - v57 * 2.0) && !(x > center_x + 16.0 + v57 * 2.0) && !(z > center_z + 16.0 + v57 * 2.0) {
                let mut x0 = floor(x - v57) - tcx * 16 - 1;
                let mut x1 = floor(x + v57) - tcx * 16 + 1;
                let mut y0 = floor(y - v30) - 1;
                let mut y1 = floor(y + v30) + 1;
                let mut z0 = floor(z - v57) - tcz * 16 - 1;
                let mut z1 = floor(z + v57) - tcz * 16 + 1;
                x0 = x0.max(0);
                x1 = x1.min(16);
                y0 = y0.max(1);
                y1 = y1.min(HEIGHT as i32 - 8);
                z0 = z0.max(0);
                z1 = z1.min(16);

                let mut water = false;
                let mut ix = x0;
                while !water && ix < x1 {
                    let mut iz = z0;
                    while !water && iz < z1 {
                        let mut iy = y1 + 1;
                        while !water && iy >= y0 - 1 {
                            if iy >= 0 && iy < HEIGHT as i32 {
                                let at = ((ix * 16 + iz) as usize) * HEIGHT + iy as usize;
                                if blocks[at] == WATER_FLOWING || blocks[at] == WATER {
                                    water = true;
                                }
                                if iy != y0 - 1 && ix != x0 && ix != x1 - 1 && iz != z0 && iz != z1 - 1 {
                                    iy = y0;
                                }
                            }
                            iy -= 1;
                        }
                        iz += 1;
                    }
                    ix += 1;
                }

                if !water {
                    for ix in x0..x1 {
                        let v65 = ((ix + tcx * 16) as f64 + 0.5 - x) / v57;
                        for iz in z0..z1 {
                            let v45 = ((iz + tcz * 16) as f64 + 0.5 - z) / v57;
                            let mut at: isize = (ix * 16 + iz) as isize * HEIGHT as isize + y1 as isize;
                            let mut grass = false;
                            if v65 * v65 + v45 * v45 < 1.0 {
                                let mut iy = y1 - 1;
                                while iy >= y0 {
                                    let v50 = (iy as f64 + 0.5 - y) / v30;
                                    if (v65 * v65 + v45 * v45) * widths[iy as usize] as f64 + v50 * v50 / 6.0 < 1.0 {
                                        let cur = blocks[at as usize];
                                        if cur == GRASS {
                                            grass = true;
                                        }
                                        if cur == STONE || cur == DIRT || cur == GRASS {
                                            if iy < 10 {
                                                blocks[at as usize] = LAVA_FLOWING;
                                            } else {
                                                blocks[at as usize] = 0;
                                                if grass && blocks[at as usize - 1] == DIRT {
                                                    blocks[at as usize - 1] = t.column_top(ix + tcx * 16, iz + tcz * 16);
                                                }
                                            }
                                        }
                                    }
                                    at -= 1;
                                    iy -= 1;
                                }
                            }
                        }
                    }
                    if whole {
                        break;
                    }
                }
            }
        }
        step += 1;
    }
    let _ = BEDROCK;
}
