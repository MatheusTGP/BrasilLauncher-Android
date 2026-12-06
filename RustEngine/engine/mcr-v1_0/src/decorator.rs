//! Decorador de bioma do 1.0: porte fiel de `ql` (BiomeDecorator) e dos geradores que ele usa (`fc` discos, `adp` argila,
//! `gq`/`jp`/`ty`/`us`/`qj`/`yd` árvores, `bu`/`ahu`/`mb` plantas, `tw` cana, `ade` cacto, `sz` abóbora, `jj` vitória-régia).
//! A ordem das chamadas é a de `ql.a()`; o `Random` é o `xj.n` compartilhado (`World::terrain.rng`).
use mcr_core::jrandom::JavaRandom;

use crate::{
    biome,
    block_data::{MATERIAL_B_SOLID, MATERIAL_I_REPLACEABLE, OPAQUE_CUBE},
    population::vein,
    world::{material, World},
};

const H: i32 = 128;
const STONE: u8 = 1;
const GRASS: u8 = 2;
const DIRT: u8 = 3;
const WATER: u8 = 9;
const SAND: u8 = 12;
const GRAVEL: u8 = 13;
const GOLD_ORE: u8 = 14;
const IRON_ORE: u8 = 15;
const COAL_ORE: u8 = 16;
const LOG: u8 = 17;
const LEAVES: u8 = 18;
const LAPIS_ORE: u8 = 21;
const TALL_GRASS: u8 = 31;
const DEAD_BUSH: u8 = 32;
const DANDELION: u8 = 37;
const ROSE: u8 = 38;
const BROWN_MUSHROOM: u8 = 39;
const RED_MUSHROOM: u8 = 40;
const DIAMOND_ORE: u8 = 56;
const FARMLAND: u8 = 60;
const REDSTONE_ORE: u8 = 73;
const CACTUS: u8 = 81;
const CLAY: u8 = 82;
const REEDS: u8 = 83;
const PUMPKIN: u8 = 86;
const VINE: u8 = 106;
const MYCELIUM: u8 = 110;
const LILY_PAD: u8 = 111;
const MATERIAL_WATER: u8 = 6;

fn int(w: &mut World, bound: i32) -> i32 {
    w.terrain.rng.next_int_bound(bound)
}

// ---------------------------------------------------------------------------------------------- configuração por bioma

/// Contagens do `ql` de cada bioma (campos `z`, `A`, `B`, ... do original), com os padrões de `ql` e as trocas das subclasses de `sr`.
struct Config {
    trees: i32,      // z
    flowers: i32,    // A
    grass: i32,      // B
    dead_bush: i32,  // C
    mushrooms: i32,  // D
    reeds: i32,      // E
    cactus: i32,     // F
    sand2: i32,      // G
    sand: i32,       // H
    clay: i32,       // I
    big_mushrooms: i32, // J
    lily: i32,       // y
}

fn config(biome_id: i32) -> Config {
    let mut c = Config { trees: 0, flowers: 2, grass: 1, dead_bush: 0, mushrooms: 0, reeds: 0, cactus: 0, sand2: 1, sand: 3, clay: 1, big_mushrooms: 0, lily: 0 };
    match biome_id {
        biome::PLAINS => {
            c.trees = -999;
            c.flowers = 4;
            c.grass = 10;
        }
        biome::DESERT => {
            c.trees = -999;
            c.dead_bush = 2;
            c.reeds = 50;
            c.cactus = 10;
        }
        biome::FOREST => {
            c.trees = 10;
            c.grass = 2;
        }
        biome::TAIGA => {
            c.trees = 10;
            c.grass = 1;
        }
        biome::SWAMPLAND => {
            c.trees = 2;
            c.flowers = -999;
            c.dead_bush = 1;
            c.mushrooms = 8;
            c.reeds = 10;
            c.clay = 1;
            c.lily = 4;
        }
        biome::MUSHROOM_ISLAND | biome::MUSHROOM_SHORE => {
            c.trees = -100;
            c.flowers = -100;
            c.grass = -100;
            c.mushrooms = 1;
            c.big_mushrooms = 1;
        }
        _ => {}
    }
    c
}

#[derive(Clone, Copy)]
enum Tree {
    Oak,   // gq
    Big,   // yd
    Birch, // jp
    Spruce, // ty
    Pine,  // us
    Swamp, // qj
}

/// `sr.a(Random)` de cada bioma: qual gerador de árvore usar (consome o `Random` onde o original consome).
fn choose_tree(w: &mut World, biome_id: i32) -> Tree {
    match biome_id {
        biome::FOREST => {
            if int(w, 5) == 0 {
                Tree::Birch
            } else if int(w, 10) == 0 {
                Tree::Big
            } else {
                Tree::Oak
            }
        }
        biome::TAIGA => {
            if int(w, 3) == 0 { Tree::Pine } else { Tree::Spruce }
        }
        biome::SWAMPLAND => Tree::Swamp,
        _ => {
            if int(w, 10) == 0 { Tree::Big } else { Tree::Oak }
        }
    }
}

// ---------------------------------------------------------------------------------------------- minérios (ql.b)

fn veins(w: &mut World, x0: i32, z0: i32, count: i32, id: u8, size: i32, min: i32, max: i32) {
    for _ in 0..count {
        let x = x0 + int(w, 16);
        let y = int(w, max - min) + min;
        let z = z0 + int(w, 16);
        vein(w, id, size, x, y, z);
    }
}

fn veins_triangular(w: &mut World, x0: i32, z0: i32, count: i32, id: u8, size: i32, center: i32, spread: i32) {
    for _ in 0..count {
        let x = x0 + int(w, 16);
        let y = int(w, spread) + int(w, spread) + (center - spread);
        let z = z0 + int(w, 16);
        vein(w, id, size, x, y, z);
    }
}

fn ores(w: &mut World, x0: i32, z0: i32) {
    veins(w, x0, z0, 20, DIRT, 32, 0, H);
    veins(w, x0, z0, 10, GRAVEL, 32, 0, H);
    veins(w, x0, z0, 20, COAL_ORE, 16, 0, H);
    veins(w, x0, z0, 20, IRON_ORE, 8, 0, H / 2);
    veins(w, x0, z0, 2, GOLD_ORE, 8, 0, H / 4);
    veins(w, x0, z0, 8, REDSTONE_ORE, 7, 0, H / 8);
    veins(w, x0, z0, 1, DIAMOND_ORE, 7, 0, H / 8);
    veins_triangular(w, x0, z0, 1, LAPIS_ORE, 6, H / 8, H / 8);
}

// ---------------------------------------------------------------------------------------------- discos (fc, adp)

/// `fc.a`: disco de areia (`size` 7) ou cascalho (`size` 6) que substitui terra e grama na água rasa.
fn disc(w: &mut World, id: u8, size: i32, x: i32, y: i32, z: i32) -> bool {
    if w.material_of(x, y, z).kind != MATERIAL_WATER {
        return false;
    }
    let r = int(w, size - 2) + 2;
    for xx in (x - r)..=(x + r) {
        for zz in (z - r)..=(z + r) {
            let (dx, dz) = (xx - x, zz - z);
            if dx * dx + dz * dz <= r * r {
                for yy in (y - 2)..=(y + 2) {
                    let b = w.block(xx, yy, zz);
                    if b == DIRT || b == GRASS {
                        w.set_block(xx, yy, zz, id);
                    }
                }
            }
        }
    }
    true
}

/// `adp.a`: disco de argila (`size` 4) que substitui terra e argila.
fn clay(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    if w.material_of(x, y, z).kind != MATERIAL_WATER {
        return false;
    }
    let r = int(w, 4 - 2) + 2;
    for xx in (x - r)..=(x + r) {
        for zz in (z - r)..=(z + r) {
            let (dx, dz) = (xx - x, zz - z);
            if dx * dx + dz * dz <= r * r {
                for yy in (y - 1)..=(y + 1) {
                    let b = w.block(xx, yy, zz);
                    if b == DIRT || b == CLAY {
                        w.set_block(xx, yy, zz, CLAY);
                    }
                }
            }
        }
    }
    true
}

// ---------------------------------------------------------------------------------------------- plantas

/// `wg.e` (padrão das plantas) com o `d(id)` de cada classe: o chão que a planta aceita.
fn plant_can_stay(w: &mut World, id: u8, x: i32, y: i32, z: i32) -> bool {
    let light_ok = w.brightness(x, y, z) >= 8 || w.can_see_sky(x, y, z);
    let below = w.block(x, y - 1, z);
    if !light_ok {
        return false;
    }
    match id {
        DEAD_BUSH => below == SAND,
        BROWN_MUSHROOM | RED_MUSHROOM => {
            if y < 0 || y >= H {
                return false;
            }
            // `js.e`: no micélio, ou em escuro (< 13) sobre um cubo opaco — NÃO exige a luz de `wg.e`
            let b = w.block(x, y - 1, z);
            return b == MYCELIUM || (w.brightness(x, y, z) < 13 && OPAQUE_CUBE[b as usize]);
        }
        _ => below == GRASS || below == DIRT || below == FARMLAND,
    }
}

fn mushroom_can_stay(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    if y < 0 || y >= H {
        return false;
    }
    let b = w.block(x, y - 1, z);
    b == MYCELIUM || (w.brightness(x, y, z) < 13 && OPAQUE_CUBE[b as usize])
}

fn can_stay(w: &mut World, id: u8, x: i32, y: i32, z: i32) -> bool {
    match id {
        BROWN_MUSHROOM | RED_MUSHROOM => mushroom_can_stay(w, x, y, z),
        _ => plant_can_stay(w, id, x, y, z),
    }
}

/// `bu.a`: 64 tentativas de espalhar uma planta (flores e cogumelos).
fn scatter_plant(w: &mut World, id: u8, x: i32, y: i32, z: i32) {
    for _ in 0..64 {
        let px = x + int(w, 8) - int(w, 8);
        let py = y + int(w, 4) - int(w, 4);
        let pz = z + int(w, 8) - int(w, 8);
        if w.is_air(px, py, pz) && can_stay(w, id, px, py, pz) {
            w.set_block(px, py, pz, id);
        }
    }
}

/// `ahu.a` (grama alta, 128 tentativas, metadado 1) e `mb.a` (arbusto seco, 4 tentativas).
fn scatter_ground_cover(w: &mut World, id: u8, tries: i32, meta: Option<u8>, x: i32, mut y: i32, z: i32) {
    loop {
        let b = w.block(x, y, z);
        if !((b == 0 || b == LEAVES) && y > 0) {
            break;
        }
        y -= 1;
    }
    for _ in 0..tries {
        let px = x + int(w, 8) - int(w, 8);
        let py = y + int(w, 4) - int(w, 4);
        let pz = z + int(w, 8) - int(w, 8);
        if w.is_air(px, py, pz) && can_stay(w, id, px, py, pz) {
            match meta {
                Some(m) => w.set_block_meta(px, py, pz, id, m),
                None => w.set_block(px, py, pz, id),
            };
        }
    }
}

/// `md.e` / `md.c`: a cana precisa de cana embaixo, ou de terra/areia ao lado da água.
fn reeds_can_stay(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    let below = w.block(x, y - 1, z);
    if below == REEDS {
        return true;
    }
    if below != GRASS && below != DIRT && below != SAND {
        return false;
    }
    [(-1, 0), (1, 0), (0, -1), (0, 1)].iter().any(|&(dx, dz)| w.material_of(x + dx, y - 1, z + dz).kind == MATERIAL_WATER)
}

/// `tw.a`: cana-de-açúcar.
fn reeds(w: &mut World, x: i32, y: i32, z: i32) {
    for _ in 0..20 {
        let px = x + int(w, 4) - int(w, 4);
        let pz = z + int(w, 4) - int(w, 4);
        if w.is_air(px, y, pz)
            && [(-1, 0), (1, 0), (0, -1), (0, 1)].iter().any(|&(dx, dz)| w.material_of(px + dx, y - 1, pz + dz).kind == MATERIAL_WATER)
        {
            let inner = int(w, 3) + 1;
            let height = 2 + int(w, inner);
            for k in 0..height {
                if reeds_can_stay(w, px, y + k, pz) {
                    w.set_block(px, y + k, pz, REEDS);
                }
            }
        }
    }
}

/// `ow.e`: o cacto não pode ter bloco sólido ao lado e precisa de cacto ou areia embaixo.
fn cactus_can_stay(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
        if w.material_of(x + dx, y, z + dz).solid {
            return false;
        }
    }
    let b = w.block(x, y - 1, z);
    b == CACTUS || b == SAND
}

/// `ade.a`: cactos.
fn cactus(w: &mut World, x: i32, y: i32, z: i32) {
    for _ in 0..10 {
        let px = x + int(w, 8) - int(w, 8);
        let py = y + int(w, 4) - int(w, 4);
        let pz = z + int(w, 8) - int(w, 8);
        if w.is_air(px, py, pz) {
            let inner = int(w, 3) + 1;
            let height = 1 + int(w, inner);
            for k in 0..height {
                if cactus_can_stay(w, px, py + k, pz) {
                    w.set_block(px, py + k, pz, CACTUS);
                }
            }
        }
    }
}

/// `sz.a`: abóboras.
fn pumpkin(w: &mut World, x: i32, y: i32, z: i32) {
    for _ in 0..64 {
        let px = x + int(w, 8) - int(w, 8);
        let py = y + int(w, 4) - int(w, 4);
        let pz = z + int(w, 8) - int(w, 8);
        if w.is_air(px, py, pz) && w.block(px, py - 1, pz) == GRASS {
            // `nf.c`: ar (ou material substituível) e cubo normal embaixo
            let here = w.block(px, py, pz);
            if (here == 0 || MATERIAL_I_REPLACEABLE[here as usize]) && w.is_normal_cube(px, py - 1, pz) {
                let facing = int(w, 4);
                w.set_block_meta(px, py, pz, PUMPKIN, facing as u8);
            }
        }
    }
}

/// `jj.a`: vitórias-régias.
fn lily_pads(w: &mut World, x: i32, y: i32, z: i32) {
    for _ in 0..10 {
        let px = x + int(w, 8) - int(w, 8);
        let py = y + int(w, 4) - int(w, 4);
        let pz = z + int(w, 8) - int(w, 8);
        if w.is_air(px, py, pz) {
            // `qi.c` = `wg.c`: ar/substituível e água parada embaixo
            let here = w.block(px, py, pz);
            if (here == 0 || MATERIAL_I_REPLACEABLE[here as usize]) && w.block(px, py - 1, pz) == WATER {
                w.set_block(px, py, pz, LILY_PAD);
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------- árvores

/// Gera a árvore `tree` em `(x, y, z)`; devolve se gerou.
fn grow_tree(w: &mut World, tree: Tree, biome_id: i32, x: i32, y: i32, z: i32) -> bool {
    match tree {
        Tree::Oak => round_tree(w, x, y, z, 4, 0, Some(0)),
        Tree::Birch => round_tree(w, x, y, z, 5, 2, Some(2)),
        Tree::Spruce => spruce(w, x, y, z),
        Tree::Pine => pine(w, x, y, z),
        Tree::Swamp => swamp_tree(w, x, y, z),
        Tree::Big => big_tree(w, biome_id, x, y, z),
    }
}

/// `gq.a` (carvalho: altura 4+nextInt(3), metadado 0) e `jp.a` (bétula: 5+nextInt(3), metadado 2).
fn round_tree(w: &mut World, x: i32, y: i32, z: i32, base: i32, meta: u8, _m: Option<u8>) -> bool {
    let height = int(w, 3) + base;
    let mut ok = true;
    if y >= 1 && y + height + 1 <= H {
        for yy in y..=(y + 1 + height) {
            let mut r = 1;
            if yy == y {
                r = 0;
            }
            if yy >= y + 1 + height - 2 {
                r = 2;
            }
            let mut xx = x - r;
            while xx <= x + r && ok {
                let mut zz = z - r;
                while zz <= z + r && ok {
                    if yy >= 0 && yy < H {
                        let b = w.block(xx, yy, zz);
                        if b != 0 && b != LEAVES {
                            ok = false;
                        }
                    } else {
                        ok = false;
                    }
                    zz += 1;
                }
                xx += 1;
            }
        }
        if !ok {
            return false;
        }
        let below = w.block(x, y - 1, z);
        if (below == GRASS || below == DIRT) && y < H - height - 1 {
            w.set_block(x, y - 1, z, DIRT);
            for ly in (y - 3 + height)..=(y + height) {
                let dy = ly - (y + height);
                let r = 1 - dy / 2;
                for lx in (x - r)..=(x + r) {
                    let dx = lx - x;
                    for lz in (z - r)..=(z + r) {
                        let dz = lz - z;
                        if (dx.abs() != r || dz.abs() != r || (int(w, 2) != 0 && dy != 0)) && !OPAQUE_CUBE[w.block(lx, ly, lz) as usize] {
                            w.set_block_meta(lx, ly, lz, LEAVES, meta);
                        }
                    }
                }
            }
            for k in 0..height {
                let b = w.block(x, y + k, z);
                if b == 0 || b == LEAVES {
                    w.set_block_meta(x, y + k, z, LOG, meta);
                }
            }
            return true;
        }
        false
    } else {
        false
    }
}

/// `ty.a`: abeto (taiga), com cone de folhas em camadas.
fn spruce(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    let height = int(w, 4) + 6;
    let bare = 1 + int(w, 2);
    let leafy = height - bare;
    let max_r = 2 + int(w, 2);
    let mut ok = true;
    if y >= 1 && y + height + 1 <= H {
        let mut yy = y;
        while yy <= y + 1 + height && ok {
            let r = if yy - y < bare { 0 } else { max_r };
            let mut xx = x - r;
            while xx <= x + r && ok {
                let mut zz = z - r;
                while zz <= z + r && ok {
                    if yy >= 0 && yy < H {
                        let b = w.block(xx, yy, zz);
                        if b != 0 && b != LEAVES {
                            ok = false;
                        }
                    } else {
                        ok = false;
                    }
                    zz += 1;
                }
                xx += 1;
            }
            yy += 1;
        }
        if !ok {
            return false;
        }
        let below = w.block(x, y - 1, z);
        if (below == GRASS || below == DIRT) && y < H - height - 1 {
            w.set_block(x, y - 1, z, DIRT);
            let mut r = int(w, 2);
            let mut limit = 1;
            let mut prev = 0;
            for k in 0..=leafy {
                let ly = y + height - k;
                for lx in (x - r)..=(x + r) {
                    let dx = lx - x;
                    for lz in (z - r)..=(z + r) {
                        let dz = lz - z;
                        if (dx.abs() != r || dz.abs() != r || r <= 0) && !OPAQUE_CUBE[w.block(lx, ly, lz) as usize] {
                            w.set_block_meta(lx, ly, lz, LEAVES, 1);
                        }
                    }
                }
                if r >= limit {
                    r = prev;
                    prev = 1;
                    limit += 1;
                    if limit > max_r {
                        limit = max_r;
                    }
                } else {
                    r += 1;
                }
            }
            let cut = int(w, 3);
            for k in 0..(height - cut) {
                let b = w.block(x, y + k, z);
                if b == 0 || b == LEAVES {
                    w.set_block_meta(x, y + k, z, LOG, 1);
                }
            }
            return true;
        }
        false
    } else {
        false
    }
}

/// `us.a`: pinheiro (taiga).
fn pine(w: &mut World, x: i32, y: i32, z: i32) -> bool {
    let height = int(w, 5) + 7;
    let bare = height - int(w, 2) - 3;
    let leafy = height - bare;
    let max_r = 1 + int(w, leafy + 1);
    let mut ok = true;
    if y >= 1 && y + height + 1 <= H {
        let mut yy = y;
        while yy <= y + 1 + height && ok {
            let r = if yy - y < bare { 0 } else { max_r };
            let mut xx = x - r;
            while xx <= x + r && ok {
                let mut zz = z - r;
                while zz <= z + r && ok {
                    if yy >= 0 && yy < H {
                        let b = w.block(xx, yy, zz);
                        if b != 0 && b != LEAVES {
                            ok = false;
                        }
                    } else {
                        ok = false;
                    }
                    zz += 1;
                }
                xx += 1;
            }
            yy += 1;
        }
        if !ok {
            return false;
        }
        let below = w.block(x, y - 1, z);
        if (below == GRASS || below == DIRT) && y < H - height - 1 {
            w.set_block(x, y - 1, z, DIRT);
            let mut r = 0;
            let mut ly = y + height;
            while ly >= y + bare {
                for lx in (x - r)..=(x + r) {
                    let dx = lx - x;
                    for lz in (z - r)..=(z + r) {
                        let dz = lz - z;
                        if (dx.abs() != r || dz.abs() != r || r <= 0) && !OPAQUE_CUBE[w.block(lx, ly, lz) as usize] {
                            w.set_block_meta(lx, ly, lz, LEAVES, 1);
                        }
                    }
                }
                if r >= 1 && ly == y + bare + 1 {
                    r -= 1;
                } else if r < max_r {
                    r += 1;
                }
                ly -= 1;
            }
            for k in 0..(height - 1) {
                let b = w.block(x, y + k, z);
                if b == 0 || b == LEAVES {
                    w.set_block_meta(x, y + k, z, LOG, 1);
                }
            }
            return true;
        }
        false
    } else {
        false
    }
}

/// `qj.a`: árvore do pântano, com cipós.
fn swamp_tree(w: &mut World, x: i32, mut y: i32, z: i32) -> bool {
    let height = int(w, 4) + 5;
    while w.material_of(x, y - 1, z).kind == MATERIAL_WATER {
        y -= 1;
    }
    let mut ok = true;
    if y >= 1 && y + height + 1 <= H {
        for yy in y..=(y + 1 + height) {
            let mut r = 1;
            if yy == y {
                r = 0;
            }
            if yy >= y + 1 + height - 2 {
                r = 3;
            }
            let mut xx = x - r;
            while xx <= x + r && ok {
                let mut zz = z - r;
                while zz <= z + r && ok {
                    if yy >= 0 && yy < H {
                        let b = w.block(xx, yy, zz);
                        if b != 0 && b != LEAVES {
                            if b != WATER && b != 8 {
                                ok = false;
                            } else if yy > y {
                                ok = false;
                            }
                        }
                    } else {
                        ok = false;
                    }
                    zz += 1;
                }
                xx += 1;
            }
        }
        if !ok {
            return false;
        }
        let below = w.block(x, y - 1, z);
        if (below == GRASS || below == DIRT) && y < H - height - 1 {
            w.set_block(x, y - 1, z, DIRT);
            for ly in (y - 3 + height)..=(y + height) {
                let dy = ly - (y + height);
                let r = 2 - dy / 2;
                for lx in (x - r)..=(x + r) {
                    let dx = lx - x;
                    for lz in (z - r)..=(z + r) {
                        let dz = lz - z;
                        if (dx.abs() != r || dz.abs() != r || (int(w, 2) != 0 && dy != 0)) && !OPAQUE_CUBE[w.block(lx, ly, lz) as usize] {
                            w.set_block(lx, ly, lz, LEAVES);
                        }
                    }
                }
            }
            for k in 0..height {
                let b = w.block(x, y + k, z);
                if b == 0 || b == LEAVES || b == 8 || b == WATER {
                    w.set_block(x, y + k, z, LOG);
                }
            }
            for ly in (y - 3 + height)..=(y + height) {
                let dy = ly - (y + height);
                let r = 2 - dy / 2;
                for lx in (x - r)..=(x + r) {
                    for lz in (z - r)..=(z + r) {
                        if w.block(lx, ly, lz) == LEAVES {
                            if int(w, 4) == 0 && w.block(lx - 1, ly, lz) == 0 {
                                vines(w, lx - 1, ly, lz, 8);
                            }
                            if int(w, 4) == 0 && w.block(lx + 1, ly, lz) == 0 {
                                vines(w, lx + 1, ly, lz, 2);
                            }
                            if int(w, 4) == 0 && w.block(lx, ly, lz - 1) == 0 {
                                vines(w, lx, ly, lz - 1, 1);
                            }
                            if int(w, 4) == 0 && w.block(lx, ly, lz + 1) == 0 {
                                vines(w, lx, ly, lz + 1, 4);
                            }
                        }
                    }
                }
            }
            return true;
        }
        false
    } else {
        false
    }
}

/// `qj.a(ry, x, y, z, meta)`: cipó que desce até 4 blocos.
fn vines(w: &mut World, x: i32, mut y: i32, z: i32, meta: u8) {
    w.set_block_meta_notify(x, y, z, VINE, meta); // `ry.d(x, y, z, id, meta)`: com aviso aos vizinhos
    let mut left = 4;
    loop {
        y -= 1;
        if !(w.block(x, y, z) == 0 && left > 0) {
            break;
        }
        w.set_block_meta_notify(x, y, z, VINE, meta);
        left -= 1;
    }
}

/// `yd`: árvore grande ("fancy"), com um `Random` próprio semeado pelo `nextLong` do decorador.
struct BigTree {
    rng: JavaRandom,
    base: [i32; 3],
    /// `yd.e`: altura; fica guardada entre chamadas (por decorador de bioma)
    e: i32,
    /// `yd.f`: altura do tronco
    f: i32,
    n: i32,
    m: i32,
    j: f64,
    k: f64,
    l: i32,
    clusters: Vec<[i32; 4]>,
}

const AXES: [usize; 6] = [2, 0, 0, 1, 2, 1];

impl BigTree {
    fn sets(&self, w: &mut World, p: [i32; 3], id: u8) {
        w.set_block_meta(p[0], p[1], p[2], id, 0);
    }

    /// `yd.a()`: calcula os aglomerados de folhas.
    fn compute_clusters(&mut self, w: &mut World) {
        let _ = w;
        self.f = (self.e as f64 * 0.618) as i32;
        if self.f >= self.e {
            self.f = self.e - 1;
        }
        let mut per_layer = (1.382 + (self.k * self.e as f64 / 13.0).powi(2)) as i32;
        if per_layer < 1 {
            per_layer = 1;
        }
        let mut list = vec![[0i32; 4]; (per_layer * self.e) as usize];
        let mut y = self.base[1] + self.e - self.n;
        let mut count = 1usize;
        let branch_base = self.base[1] + self.f;
        let mut layer = y - self.base[1];
        list[0] = [self.base[0], y, self.base[2], branch_base];
        y -= 1;
        while layer >= 0 {
            let mut placed = 0;
            let radius = self.layer_radius(layer);
            if radius < 0.0 {
                y -= 1;
                layer -= 1;
            } else {
                let half = 0.5;
                while placed < per_layer {
                    let dist = self.j * (radius as f64 * (self.rng.next_float() as f64 + 0.328));
                    let angle = self.rng.next_float() as f64 * 2.0 * 3.14159;
                    let cx = floor(dist * angle.sin() + self.base[0] as f64 + half);
                    let cz = floor(dist * angle.cos() + self.base[2] as f64 + half);
                    let a = [cx, y, cz];
                    let b = [cx, y + self.n, cz];
                    if self.obstructed(w_ref(w), a, b) == -1 {
                        let mut start = [self.base[0], self.base[1], self.base[2]];
                        let horizontal = (((self.base[0] - a[0]).abs() as f64).powi(2) + ((self.base[2] - a[2]).abs() as f64).powi(2)).sqrt();
                        let drop = horizontal * 0.381;
                        if a[1] as f64 - drop > branch_base as f64 {
                            start[1] = branch_base;
                        } else {
                            start[1] = (a[1] as f64 - drop) as i32;
                        }
                        if self.obstructed(w_ref(w), start, a) == -1 {
                            list[count] = [cx, y, cz, start[1]];
                            count += 1;
                        }
                    }
                    placed += 1;
                }
                y -= 1;
                layer -= 1;
            }
        }
        list.truncate(count);
        self.clusters = list;
    }

    /// `yd.a(int)`: raio do aglomerado na camada.
    fn layer_radius(&self, layer: i32) -> f32 {
        if (layer as f64) < self.e as f64 * 0.3 {
            return -1.618f32;
        }
        let half = self.e as f32 / 2.0f32;
        let off = self.e as f32 / 2.0f32 - layer as f32;
        let r = if off == 0.0 {
            half
        } else if off.abs() >= half {
            0.0
        } else {
            ((half.abs() as f64).powi(2) - (off.abs() as f64).powi(2)).sqrt() as f32
        };
        r * 0.5f32
    }

    /// `yd.b(int)`: raio da camada de folhas (para o aglomerado) por altura relativa.
    fn leaf_radius(&self, h: i32) -> f32 {
        if h < 0 || h >= self.n {
            -1.0
        } else if h != 0 && h != self.n - 1 {
            3.0
        } else {
            2.0
        }
    }

    /// `yd.a(x, y, z, raio, eixo, bloco)`: disco de folhas.
    fn disc(&self, w: &mut World, x: i32, y: i32, z: i32, radius: f32, axis: usize, id: u8) {
        let r = (radius as f64 + 0.618) as i32;
        let a1 = AXES[axis];
        let a2 = AXES[axis + 3];
        let center = [x, y, z];
        let mut p = [0i32; 3];
        p[axis] = center[axis];
        let mut i = -r;
        while i <= r {
            p[a1] = center[a1] + i;
            let mut j = -r;
            while j <= r {
                let d = (((i.abs() as f64) + 0.5).powi(2) + ((j.abs() as f64) + 0.5).powi(2)).sqrt();
                if d > radius as f64 {
                    j += 1;
                } else {
                    p[a2] = center[a2] + j;
                    let b = w.block(p[0], p[1], p[2]);
                    if b != 0 && b != 18 {
                        j += 1;
                    } else {
                        self.sets(w, p, id);
                        j += 1;
                    }
                }
            }
            i += 1;
        }
    }

    /// `yd.a(int, int, int)`: as camadas de folhas de um aglomerado.
    fn leaf_cluster(&self, w: &mut World, x: i32, y: i32, z: i32) {
        for ly in y..(y + self.n) {
            let r = self.leaf_radius(ly - y);
            self.disc(w, x, ly, z, r, 1, LEAVES);
        }
    }

    /// `yd.a(int[], int[], int)`: linha de blocos entre dois pontos.
    fn line(&self, w: &mut World, from: [i32; 3], to: [i32; 3], id: u8) {
        let mut d = [0i32; 3];
        let mut major = 0usize;
        for i in 0..3 {
            d[i] = to[i] - from[i];
            if d[i].abs() > d[major].abs() {
                major = i;
            }
        }
        if d[major] != 0 {
            let a1 = AXES[major];
            let a2 = AXES[major + 3];
            let step = if d[major] > 0 { 1 } else { -1 };
            let s1 = d[a1] as f64 / d[major] as f64;
            let s2 = d[a2] as f64 / d[major] as f64;
            let mut p = [0i32; 3];
            let mut t = 0i32;
            let end = d[major] + step;
            while t != end {
                p[major] = floor(from[major] as f64 + t as f64 + 0.5);
                p[a1] = floor(from[a1] as f64 + t as f64 * s1 + 0.5);
                p[a2] = floor(from[a2] as f64 + t as f64 * s2 + 0.5);
                self.sets(w, p, id);
                t += step;
            }
        }
    }

    fn leaves(&self, w: &mut World) {
        for i in 0..self.clusters.len() {
            let c = self.clusters[i];
            self.leaf_cluster(w, c[0], c[1], c[2]);
        }
    }

    fn trunk(&self, w: &mut World) {
        let a = [self.base[0], self.base[1], self.base[2]];
        let b = [self.base[0], self.base[1] + self.f, self.base[2]];
        self.line(w, a, b, LOG);
        if self.l == 2 {
            // (não usado: `l` fica em 1)
        }
    }

    fn branches(&self, w: &mut World) {
        let mut start = [self.base[0], self.base[1], self.base[2]];
        for c in &self.clusters {
            let end = [c[0], c[1], c[2]];
            start[1] = c[3];
            let rel = start[1] - self.base[1];
            if (rel as f64) >= self.e as f64 * 0.2 {
                self.line(w, start, end, LOG);
            }
        }
    }

    /// `yd.a(int[], int[])`: -1 se o caminho está livre, senão a distância até o primeiro obstáculo.
    fn obstructed(&self, w: &mut World, a: [i32; 3], b: [i32; 3]) -> i32 {
        let mut d = [0i32; 3];
        let mut major = 0usize;
        for i in 0..3 {
            d[i] = b[i] - a[i];
            if d[i].abs() > d[major].abs() {
                major = i;
            }
        }
        if d[major] == 0 {
            return -1;
        }
        let a1 = AXES[major];
        let a2 = AXES[major + 3];
        let step = if d[major] > 0 { 1 } else { -1 };
        let s1 = d[a1] as f64 / d[major] as f64;
        let s2 = d[a2] as f64 / d[major] as f64;
        let mut p = [0i32; 3];
        let mut t = 0i32;
        let end = d[major] + step;
        while t != end {
            p[major] = a[major] + t;
            p[a1] = floor(a[a1] as f64 + t as f64 * s1);
            p[a2] = floor(a[a2] as f64 + t as f64 * s2);
            let id = w.block(p[0], p[1], p[2]);
            if id != 0 && id != 18 {
                break;
            }
            t += step;
        }
        if t == end { -1 } else { t.abs() }
    }

    /// `yd.e()`: o chão serve e o tronco cabe.
    fn can_grow(&mut self, w: &mut World) -> bool {
        let a = [self.base[0], self.base[1], self.base[2]];
        let b = [self.base[0], self.base[1] + self.e - 1, self.base[2]];
        let below = w.block(self.base[0], self.base[1] - 1, self.base[2]);
        if below != GRASS && below != DIRT {
            return false;
        }
        let free = self.obstructed(w, a, b);
        if free == -1 {
            return true;
        }
        if free < 6 {
            return false;
        }
        self.e = free;
        true
    }
}

fn w_ref(w: &mut World) -> &mut World {
    w
}

fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

/// `yd.a(ry, Random, x, y, z)` com `yd.a(1.0, 1.0, 1.0)` já aplicado (como `ql.a()` faz antes de cada árvore).
fn big_tree(w: &mut World, biome_id: i32, x: i32, y: i32, z: i32) -> bool {
    let seed = w.terrain.rng.next_long();
    let mut t = BigTree {
        rng: JavaRandom::new(seed),
        base: [x, y, z],
        e: w.big_tree_height[biome_id as usize],
        f: 0,
        n: 4,
        m: 12,
        j: 1.0,
        k: 1.0,
        l: 1,
        clusters: Vec::new(),
    };
    // `yd.a(1.0, 1.0, 1.0)`: m = 12; como 1.0 > 0.5, n = 5; j = k = 1.0
    t.m = 12;
    t.n = 5;
    if t.e == 0 {
        t.e = 5 + t.rng.next_int_bound(t.m);
    }
    let grew = t.can_grow(w);
    w.big_tree_height[biome_id as usize] = t.e;
    if !grew {
        return false;
    }
    t.compute_clusters(w);
    t.leaves(w);
    t.trunk(w);
    t.branches(w);
    true
}

// ---------------------------------------------------------------------------------------------- ql.a()

/// `ql.a(ry, Random, x, z)` para o bioma `biome_id`.
pub fn decorate(w: &mut World, biome_id: i32, x0: i32, z0: i32) {
    let cfg = config(biome_id);
    ores(w, x0, z0);

    for _ in 0..cfg.sand {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let y = w.top_solid(x, z);
        disc(w, SAND, 7, x, y, z);
    }
    for _ in 0..cfg.clay {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let y = w.top_solid(x, z);
        clay(w, x, y, z);
    }
    for _ in 0..cfg.sand2 {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let y = w.top_solid(x, z);
        disc(w, SAND, 7, x, y, z);
    }

    let mut trees = cfg.trees;
    if int(w, 10) == 0 {
        trees += 1;
    }
    for _ in 0..trees {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let tree = choose_tree(w, biome_id);
        let y = w.height_at(x, z);
        grow_tree(w, tree, biome_id, x, y, z);
    }

    // `J`: cogumelos gigantes (ilha de cogumelos) — a portar (`acp`)
    for _ in 0..cfg.big_mushrooms {
        let _ = int(w, 16);
        let _ = int(w, 16);
    }

    for _ in 0..cfg.flowers {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        scatter_plant(w, DANDELION, x, y, z);
        if int(w, 4) == 0 {
            let x = x0 + int(w, 16) + 8;
            let y = int(w, H);
            let z = z0 + int(w, 16) + 8;
            scatter_plant(w, ROSE, x, y, z);
        }
    }
    for _ in 0..cfg.grass {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        scatter_ground_cover(w, TALL_GRASS, 128, Some(1), x, y, z);
    }
    for _ in 0..cfg.dead_bush {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        scatter_ground_cover(w, DEAD_BUSH, 4, None, x, y, z);
    }
    for _ in 0..cfg.lily {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let mut y = int(w, H);
        while y > 0 && w.block(x, y - 1, z) == 0 {
            y -= 1;
        }
        lily_pads(w, x, y, z);
    }
    for _ in 0..cfg.mushrooms {
        if int(w, 4) == 0 {
            let x = x0 + int(w, 16) + 8;
            let z = z0 + int(w, 16) + 8;
            let y = w.height_at(x, z);
            scatter_plant(w, BROWN_MUSHROOM, x, y, z);
        }
        if int(w, 8) == 0 {
            let x = x0 + int(w, 16) + 8;
            let z = z0 + int(w, 16) + 8;
            let y = int(w, H);
            scatter_plant(w, RED_MUSHROOM, x, y, z);
        }
    }
    if int(w, 4) == 0 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        scatter_plant(w, BROWN_MUSHROOM, x, y, z);
    }
    if int(w, 8) == 0 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        scatter_plant(w, RED_MUSHROOM, x, y, z);
    }
    for _ in 0..cfg.reeds {
        let x = x0 + int(w, 16) + 8;
        let z = z0 + int(w, 16) + 8;
        let y = int(w, H);
        reeds(w, x, y, z);
    }
    for _ in 0..10 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        reeds(w, x, y, z);
    }
    if int(w, 32) == 0 {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        pumpkin(w, x, y, z);
    }
    for _ in 0..cfg.cactus {
        let x = x0 + int(w, 16) + 8;
        let y = int(w, H);
        let z = z0 + int(w, 16) + 8;
        cactus(w, x, y, z);
    }
    // `ql.K`: fontes de água (50) e de lava (20)
    for _ in 0..50 {
        let x = x0 + int(w, 16) + 8;
        let inner = int(w, H - 8) + 8;
        let y = int(w, inner);
        let z = z0 + int(w, 16) + 8;
        spring(w, 8, x, y, z);
    }
    for _ in 0..20 {
        let x = x0 + int(w, 16) + 8;
        let a = int(w, H - 16) + 8;
        let b = int(w, a) + 8;
        let y = int(w, b);
        let z = z0 + int(w, 16) + 8;
        spring(w, 10, x, y, z);
    }
    let _ = (MATERIAL_B_SOLID.len(), material(0));
}

/// `ib.a(ry, Random, x, y, z)`: uma fonte num buraco de pedra com pedra em cima e embaixo, pedra em 3 lados e ar no quarto; ela é
/// posta com `ry.g` e corre na hora (`ry.f = true` + o tique do líquido com o `Random` da população).
fn spring(w: &mut World, id: u8, x: i32, y: i32, z: i32) -> bool {
    if w.block(x, y + 1, z) != STONE || w.block(x, y - 1, z) != STONE {
        return false;
    }
    let here = w.block(x, y, z);
    if here != 0 && here != STONE {
        return false;
    }
    let mut stone = 0;
    let mut air = 0;
    for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
        if w.block(x + dx, y, z + dz) == STONE {
            stone += 1;
        }
    }
    for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
        if w.is_air(x + dx, y, z + dz) {
            air += 1;
        }
    }
    if stone == 3 && air == 1 {
        w.set_block_notify(x, y, z, id);
        w.immediate_ticks = true;
        w.tick_uses_terrain_rng = true;
        w.update_tick(x, y, z, id);
        w.tick_uses_terrain_rng = false;
        w.immediate_ticks = false;
    }
    true
}

/// O que uma muda faz ao crescer (`aet.c`): tipo 1 = abeto (`ty`), 2 = bétula (`jp`), senão carvalho (`gq`) ou, com 1/10, árvore grande
/// (`yd`). Devolve se a árvore coube.
pub fn grow_sapling_tree(w: &mut World, kind: u8, big: bool, x: i32, y: i32, z: i32) -> bool {
    match kind {
        1 => spruce(w, x, y, z),
        2 => round_tree(w, x, y, z, 5, 2, Some(2)),
        _ => {
            if big {
                big_tree(w, 0, x, y, z)
            } else {
                round_tree(w, x, y, z, 4, 0, Some(0))
            }
        }
    }
}
