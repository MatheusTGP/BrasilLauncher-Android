//! População do chunk: porte fiel de `xj.a(ej, int, int)` e dos geradores que ela chama (lagos `qv`, masmorras `acj`, veios `ky`,
//! decorador `ql`). A ordem dos sorteios do `Random` é a do original; o `Random` é o `xj.n`, compartilhado com o mundo
//! (`World::terrain.rng`) porque uma população pode carregar um chunk vizinho, que reinicia esse mesmo `Random`.
use crate::{
    block_data::{LIGHT_EMISSION, OPAQUE_CUBE},
    terrain::{cos, sin},
    world::{material, World, BLOCK, SKY},
};

const H: i32 = 128;

const STONE: u8 = 1;
const GRASS: u8 = 2;
const DIRT: u8 = 3;
const COBBLE: u8 = 4;
const WATER_FLOWING: u8 = 8;
const WATER: u8 = 9;
const LAVA: u8 = 11;
const MOSSY: u8 = 48;
const SPAWNER: u8 = 52;
const CHEST: u8 = 54;
const SNOW_LAYER: u8 = 78;
const ICE: u8 = 79;
const MYCELIUM: u8 = 110;
/// Material `p.g` (água) e `p.h` (lava) pela letra.
const MATERIAL_WATER: u8 = 6;
const MATERIAL_LAVA: u8 = 7;

fn int(w: &mut World, bound: i32) -> i32 {
    w.terrain.rng.next_int_bound(bound)
}

fn double(w: &mut World) -> f64 {
    w.terrain.rng.next_double()
}

fn float(w: &mut World) -> f32 {
    w.terrain.rng.next_float()
}

/// `xj.a(ej, cx, cz)`
pub fn populate(w: &mut World, cx: i32, cz: i32) {
    let (x0, z0) = (cx * 16, cz * 16);
    let biome_id = w.biome_at(x0 + 16, z0 + 16).id;
    let seed = w.seed;
    w.terrain.rng.set_seed(seed);
    let a = w.terrain.rng.next_long() / 2 * 2 + 1;
    let b = w.terrain.rng.next_long() / 2 * 2 + 1;
    w.terrain.rng.set_seed((cx as i64).wrapping_mul(a).wrapping_add((cz as i64).wrapping_mul(b)) ^ seed);

    let village = w.structures && w.place_structures(cx, cz);
    if !village && int(w, 4) == 0 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        lake(w, WATER, x, y, z);
    }
    if !village && int(w, 8) == 0 {
        let x = x0 + int(w, 16) + 8;
        let inner = int(w, H - 8) + 8;
        let y = int(w, inner);
        let z = z0 + int(w, 16) + 8;
        if y < 63 || int(w, 10) == 0 {
            lake(w, LAVA, x, y, z);
        }
    }
    for _ in 0..8 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        dungeon(w, x, y, z);
    }

    crate::decorator::decorate(w, biome_id, x0, z0);

    initial_animals(w, biome_id, x0 + 8, z0 + 8);
    let (x1, z1) = (x0 + 8, z0 + 8);
    for dx in 0..16 {
        for dz in 0..16 {
            let y = w.rain_height(x1 + dx, z1 + dz);
            if can_freeze(w, x1 + dx, y - 1, z1 + dz) {
                // `ry.g`: com aviso aos vizinhos (a água em volta acorda como corrente)
                w.set_block_notify(x1 + dx, y - 1, z1 + dz, ICE);
            }
            if can_snow(w, x1 + dx, y, z1 + dz) {
                w.set_block_notify(x1 + dx, y, z1 + dz, SNOW_LAYER);
            }
        }
    }
}

/// `ry.p(x, y, z)`: a água neste ponto congelaria.
fn can_freeze(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    if w.terrain.temperature_at(x, z) > 0.15f32 {
        return false;
    }
    if y >= 0 && y < H && w.stored_light(BLOCK, x, y, z) < 10 {
        let id = w.block(x, y, z);
        if (id == WATER || id == WATER_FLOWING) && w.meta(x, y, z) == 0 {
            return true; // `ry.c(x, y, z, false)`: não confere se é água cercada
        }
    }
    false
}

/// `ry.r(x, y, z)`: a neve pode cair neste ponto.
fn can_snow(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    if w.terrain.temperature_at(x, z) > 0.15f32 {
        return false;
    }
    if y >= 0 && y < H && w.stored_light(BLOCK, x, y, z) < 10 {
        let below = w.block(x, y - 1, z);
        let here = w.block(x, y, z);
        // `yy.aS.c(world, x, y, z)`: o bloco de baixo é um cubo opaco com material que bloqueia movimento
        let can_place = below != 0 && OPAQUE_CUBE[below as usize] && material(below).blocks_movement;
        if here == 0 && can_place && below != 0 && below != ICE && material(below).blocks_movement {
            return true;
        }
    }
    false
}

/// `qv.a(ry, Random, x, y, z)`: lago de água ou lava.
fn lake(w: &mut World, fluid: u8, x: i32, y: i32, z: i32) -> bool {
    let (x, z) = (x - 8, z - 8);
    let mut y = y;
    while y > 0 && w.is_air(x, y, z) {
        y -= 1;
    }
    y -= 4;
    let mut mask = [false; 2048];
    let count = int(w, 4) + 4;
    for _ in 0..count {
        let v9 = double(w) * 6.0 + 3.0;
        let v11 = double(w) * 4.0 + 2.0;
        let v13 = double(w) * 6.0 + 3.0;
        let v15 = double(w) * (16.0 - v9 - 2.0) + 1.0 + v9 / 2.0;
        let v17 = double(w) * (8.0 - v11 - 4.0) + 2.0 + v11 / 2.0;
        let v19 = double(w) * (16.0 - v13 - 2.0) + 1.0 + v13 / 2.0;
        for i in 1..15 {
            for j in 1..15 {
                for k in 1..7 {
                    let d24 = (i as f64 - v15) / (v9 / 2.0);
                    let d26 = (k as f64 - v17) / (v11 / 2.0);
                    let d28 = (j as f64 - v19) / (v13 / 2.0);
                    if d24 * d24 + d26 * d26 + d28 * d28 < 1.0 {
                        mask[(i * 16 + j) * 8 + k] = true;
                    }
                }
            }
        }
    }

    let edge = |mask: &[bool; 2048], i: usize, j: usize, k: usize| -> bool {
        !mask[(i * 16 + j) * 8 + k]
            && (i < 15 && mask[((i + 1) * 16 + j) * 8 + k]
                || i > 0 && mask[((i - 1) * 16 + j) * 8 + k]
                || j < 15 && mask[(i * 16 + j + 1) * 8 + k]
                || j > 0 && mask[(i * 16 + (j - 1)) * 8 + k]
                || k < 7 && mask[(i * 16 + j) * 8 + k + 1]
                || k > 0 && mask[(i * 16 + j) * 8 + (k - 1)])
    };

    for i in 0..16usize {
        for j in 0..16usize {
            for k in 0..8usize {
                if edge(&mask, i, j, k) {
                    let (px, py, pz) = (x + i as i32, y + k as i32, z + j as i32);
                    let m = w.material_of(px, py, pz);
                    if k >= 4 && m.liquid {
                        return false;
                    }
                    if k < 4 && !m.solid && w.block(px, py, pz) != fluid {
                        return false;
                    }
                }
            }
        }
    }

    for i in 0..16usize {
        for j in 0..16usize {
            for k in 0..8usize {
                if mask[(i * 16 + j) * 8 + k] {
                    w.set_block(x + i as i32, y + k as i32, z + j as i32, if k >= 4 { 0 } else { fluid });
                }
            }
        }
    }

    for i in 0..16usize {
        for j in 0..16usize {
            for k in 4..8usize {
                let (px, py, pz) = (x + i as i32, y + k as i32, z + j as i32);
                if mask[(i * 16 + j) * 8 + k] && w.block(px, py - 1, pz) == DIRT && w.stored_light(SKY, px, py, pz) > 0 {
                    let top = w.biome_at(px, pz).top;
                    w.set_block(px, py - 1, pz, if top == MYCELIUM { MYCELIUM } else { GRASS });
                }
            }
        }
    }

    let fluid_material = material(fluid).kind;
    if fluid_material == MATERIAL_LAVA {
        for i in 0..16usize {
            for j in 0..16usize {
                for k in 0..8usize {
                    let e = edge(&mask, i, j, k);
                    if e && (k < 4 || int(w, 2) != 0) && w.material_of(x + i as i32, y + k as i32, z + j as i32).solid {
                        w.set_block(x + i as i32, y + k as i32, z + j as i32, STONE);
                    }
                }
            }
        }
    }
    if fluid_material == MATERIAL_WATER {
        for i in 0..16i32 {
            for j in 0..16i32 {
                let py = y + 4;
                if can_freeze(w, x + i, py, z + j) {
                    w.set_block(x + i, py, z + j, ICE);
                }
            }
        }
    }
    true
}

/// `acj.a(...)`: masmorra com baú(s) e gerador de monstros.
fn dungeon(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    let height = 3;
    let rx = int(w, 2) + 2;
    let rz = int(w, 2) + 2;
    let mut openings = 0;
    for ix in (x - rx - 1)..=(x + rx + 1) {
        for iy in (y - 1)..=(y + height + 1) {
            for iz in (z - rz - 1)..=(z + rz + 1) {
                let m = w.material_of(ix, iy, iz);
                if iy == y - 1 && !m.solid {
                    return false;
                }
                if iy == y + height + 1 && !m.solid {
                    return false;
                }
                if (ix == x - rx - 1 || ix == x + rx + 1 || iz == z - rz - 1 || iz == z + rz + 1)
                    && iy == y
                    && w.is_air(ix, iy, iz)
                    && w.is_air(ix, iy + 1, iz)
                {
                    openings += 1;
                }
            }
        }
    }
    if !(1..=5).contains(&openings) {
        return false;
    }
    for ix in (x - rx - 1)..=(x + rx + 1) {
        for iy in ((y - 1)..=(y + height)).rev() {
            for iz in (z - rz - 1)..=(z + rz + 1) {
                if ix != x - rx - 1 && iy != y - 1 && iz != z - rz - 1 && ix != x + rx + 1 && iy != y + height + 1 && iz != z + rz + 1 {
                    w.set_block_notify(ix, iy, iz, 0);
                } else if iy >= 0 && !w.material_of(ix, iy - 1, iz).solid {
                    w.set_block_notify(ix, iy, iz, 0);
                } else if w.material_of(ix, iy, iz).solid {
                    if iy == y - 1 && int(w, 4) != 0 {
                        w.set_block_notify(ix, iy, iz, MOSSY);
                    } else {
                        w.set_block_notify(ix, iy, iz, COBBLE);
                    }
                }
            }
        }
    }
    for _ in 0..2 {
        for _ in 0..3 {
            let cx = x + int(w, rx * 2 + 1) - rx;
            let cy = y;
            let cz = z + int(w, rz * 2 + 1) - rz;
            if w.is_air(cx, cy, cz) {
                let mut walls = 0;
                for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                    if w.material_of(cx + dx, cy, cz + dz).solid {
                        walls += 1;
                    }
                }
                if walls == 1 {
                    w.set_block_notify(cx, cy, cz, CHEST);
                    for _ in 0..8 {
                        if let Some(stack) = loot_item(w) {
                            let slot = int(w, 27) as usize;
                            // `ahf.a(int, dk)`: o item vai para o espaço sorteado do baú
                            if let Some(tile) = w.tile(cx, cy, cz) {
                                tile.lock().unwrap().items[slot] = Some(stack);
                            }
                        }
                    }
                    break;
                }
            }
        }
    }
    w.set_block_notify(x, y, z, SPAWNER);
    let _kind = int(w, 4); // `b(Random)`: o tipo do monstro
    true
}

/// `acj.a(Random)`: sorteia um item do baú do calabouço (selas, ferro, pão, trigo, pólvora, fio, balde, maçã dourada, redstone, discos, cacau).
fn loot_item(w: &mut World) -> Option<mcr_core::inventory::ItemStack> {
    use mcr_core::inventory::ItemStack;
    let roll = int(w, 11);
    match roll {
        0 => Some(ItemStack::new(329, 1, 0)),
        1 => Some(ItemStack::new(265, int(w, 4) + 1, 0)),
        2 => Some(ItemStack::new(297, 1, 0)),
        3 => Some(ItemStack::new(296, int(w, 4) + 1, 0)),
        4 => Some(ItemStack::new(289, int(w, 4) + 1, 0)),
        5 => Some(ItemStack::new(287, int(w, 4) + 1, 0)),
        6 => Some(ItemStack::new(325, 1, 0)),
        7 => (int(w, 100) == 0).then(|| ItemStack::new(322, 1, 0)),
        8 => (int(w, 2) == 0).then(|| ItemStack::new(331, int(w, 4) + 1, 0)),
        9 => (int(w, 10) == 0).then(|| ItemStack::new(2256 + int(w, 2) as u16, 1, 0)),
        10 => Some(ItemStack::new(351, 1, 3)),
        _ => None,
    }
}

/// `ky.a(ry, Random, x, y, z)`: um veio de minério (`id`) com `size` blocos, substituindo pedra.
pub fn vein(w: &mut World, id: u8, size: i32, x: i32, y: i32, z: i32) -> bool {
    let a = float(w) * std::f32::consts::PI;
    let sz = size as f32;
    let v7 = ((x + 8) as f32 + sin(a) * sz / 8.0f32) as f64;
    let v9 = ((x + 8) as f32 - sin(a) * sz / 8.0f32) as f64;
    let v11 = ((z + 8) as f32 + cos(a) * sz / 8.0f32) as f64;
    let v13 = ((z + 8) as f32 - cos(a) * sz / 8.0f32) as f64;
    let v15 = (y + int(w, 3) - 2) as f64;
    let v17 = (y + int(w, 3) - 2) as f64;
    for i in 0..=size {
        let t = i as f64;
        let s = size as f64;
        let d20 = v7 + (v9 - v7) * t / s;
        let d22 = v15 + (v17 - v15) * t / s;
        let d24 = v11 + (v13 - v11) * t / s;
        let d26 = double(w) * s / 16.0;
        let wave = (sin(i as f32 * std::f32::consts::PI / sz) + 1.0f32) as f64;
        let d28 = wave * d26 + 1.0;
        let d30 = wave * d26 + 1.0;
        let x0 = floor(d20 - d28 / 2.0);
        let y0 = floor(d22 - d30 / 2.0);
        let z0 = floor(d24 - d28 / 2.0);
        let x1 = floor(d20 + d28 / 2.0);
        let y1 = floor(d22 + d30 / 2.0);
        let z1 = floor(d24 + d28 / 2.0);
        for ix in x0..=x1 {
            let d39 = (ix as f64 + 0.5 - d20) / (d28 / 2.0);
            if d39 * d39 < 1.0 {
                for iy in y0..=y1 {
                    let d42 = (iy as f64 + 0.5 - d22) / (d30 / 2.0);
                    if d39 * d39 + d42 * d42 < 1.0 {
                        for iz in z0..=z1 {
                            let d45 = (iz as f64 + 0.5 - d24) / (d28 / 2.0);
                            if d39 * d39 + d42 * d42 + d45 * d45 < 1.0 && w.block(ix, iy, iz) == STONE {
                                w.set_block(ix, iy, iz, id);
                            }
                        }
                    }
                }
            }
        }
    }
    true
}

fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

#[allow(dead_code)]
const _EMIT: u8 = LIGHT_EMISSION[0];

/// Os animais de cada bioma (`sr.a(jf.b)`, exportado do jar): (bicho, peso, mínimo, máximo). Bichos: 0 porco, 1 vaca, 2 ovelha,
/// 3 galinha, 15 lobo (os índices de `mobs`), 18 vaca-cogumelo.
fn creatures(biome: i32) -> &'static [(u8, i32, i32, i32)] {
    const COMMON: [(u8, i32, i32, i32); 4] = [(2, 12, 4, 4), (0, 10, 4, 4), (3, 10, 4, 4), (1, 8, 4, 4)];
    const FOREST: [(u8, i32, i32, i32); 5] = [(2, 12, 4, 4), (0, 10, 4, 4), (3, 10, 4, 4), (1, 8, 4, 4), (15, 5, 4, 4)];
    const TAIGA: [(u8, i32, i32, i32); 5] = [(2, 12, 4, 4), (0, 10, 4, 4), (3, 10, 4, 4), (1, 8, 4, 4), (15, 8, 4, 4)];
    const MUSHROOM: [(u8, i32, i32, i32); 1] = [(18, 8, 4, 8)];
    match biome {
        1 | 3 | 6 | 12 | 13 => &COMMON,
        4 => &FOREST,
        5 => &TAIGA,
        14 | 15 => &MUSHROOM,
        _ => &[],
    }
}

/// `we.a(ry, sr, x, z, 16, 16, Random)`: os animais que nascem com o chunk. O tipo sai do `ry.w` (`nc.a(ry.w, lista)`), o resto
/// do `Random` da população; a ovelha sorteia a cor da lã no `ry.w` (`hm.a(Random)`). Vão para `World::initial_animals`.
fn initial_animals(w: &mut World, biome: i32, x0: i32, z0: i32) {
    let list = creatures(biome);
    if list.is_empty() {
        return;
    }
    let (sx, sz) = (16, 16);
    while float(w) < 0.1 {
        let total: i32 = list.iter().map(|e| e.1).sum();
        let mut r = w.rng.next_int_bound(total);
        let mut entry = list[0];
        for e in list {
            r -= e.1;
            if r < 0 {
                entry = *e;
                break;
            }
        }
        let count = entry.2 + int(w, 1 + entry.3 - entry.2);
        let mut x = x0 + int(w, sx);
        let mut z = z0 + int(w, sz);
        let (ox, oz) = (x, z);
        for _ in 0..count {
            let mut done = false;
            let mut tries = 0;
            while !done && tries < 4 {
                let y = w.top_solid(x, z);
                if creature_can_spawn(w, x, y, z) {
                    let yaw = float(w) * 360.0;
                    let wool = if entry.0 == 2 { sheep_color(&mut w.rng) } else { 0 };
                    w.initial_animals.push((entry.0, [x as f64 + 0.5, y as f64, z as f64 + 0.5], yaw, wool));
                    done = true;
                }
                x += int(w, 5) - int(w, 5);
                z += int(w, 5) - int(w, 5);
                while x < x0 || x >= x0 + sx || z < z0 || z >= z0 + sx {
                    x = ox + int(w, 5) - int(w, 5);
                    z = oz + int(w, 5) - int(w, 5);
                }
                tries += 1;
            }
        }
    }
}

/// `we.a(jf.b, ry, x, y, z)`: chão de cubo normal, a célula e a de cima livres, sem líquido.
fn creature_can_spawn(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    w.is_normal_cube(x, y - 1, z) && !w.is_normal_cube(x, y, z) && !material(w.block(x, y, z)).liquid && !w.is_normal_cube(x, y + 1, z)
}

/// `hm.a(Random)`: preta 5%, cinza 5%, cinza-claro 5%, marrom 3%, rosa 1 em 500 do resto, senão branca.
pub fn sheep_color(rng: &mut mcr_core::jrandom::JavaRandom) -> i32 {
    let r = rng.next_int_bound(100);
    if r < 5 {
        15
    } else if r < 10 {
        7
    } else if r < 15 {
        8
    } else if r < 18 {
        12
    } else if rng.next_int_bound(500) == 0 {
        6
    } else {
        0
    }
}
