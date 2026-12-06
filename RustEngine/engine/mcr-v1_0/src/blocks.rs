//! Ids de bloco da 1.0 e o tile de cada face em `terrain.png` (índice = linha × 16 + coluna).
use mcr_core::block::{BlockInfo, BlockRegistry, Render, Tint};

pub const STONE: u16 = 1;
pub const GRASS: u16 = 2;
pub const DIRT: u16 = 3;
pub const COBBLE: u16 = 4;
pub const PLANKS: u16 = 5;
pub const BEDROCK: u16 = 7;
pub const WATER: u16 = 9;
pub const LAVA: u16 = 11;
pub const SAND: u16 = 12;
pub const GRAVEL: u16 = 13;
pub const GOLD_ORE: u16 = 14;
pub const IRON_ORE: u16 = 15;
pub const COAL_ORE: u16 = 16;
pub const LOG: u16 = 17;
pub const LEAVES: u16 = 18;
pub const LAPIS_ORE: u16 = 21;
pub const DIAMOND_ORE: u16 = 56;
pub const REDSTONE_ORE: u16 = 73;
pub const SNOW: u16 = 80;
pub const CLAY: u16 = 82;

pub fn registry() -> BlockRegistry {
    let mut r = BlockRegistry::new();
    let cube = |name, tile| BlockInfo::cube(name, tile);
    r.set(STONE, cube("stone", 1));
    r.set(
        GRASS,
        BlockInfo { tint_top: Tint::Grass, ..BlockInfo::top_side_bottom("grass", 0, 3, 2) },
    );
    r.set(DIRT, cube("dirt", 2));
    r.set(COBBLE, cube("cobblestone", 16));
    r.set(PLANKS, cube("planks", 4));
    r.set(BEDROCK, cube("bedrock", 17));
    // 8 = água em movimento, 9 = parada; as duas se desenham igual
    for id in [8, WATER] {
        r.set(id, BlockInfo { render: Render::Translucent, solid: false, ..cube("water", 205) });
    }
    for id in [10, LAVA] {
        r.set(id, BlockInfo { solid: false, ..cube("lava", 237) });
    }
    r.set(SAND, cube("sand", 18));
    r.set(GRAVEL, cube("gravel", 19));
    r.set(GOLD_ORE, cube("gold_ore", 32));
    r.set(IRON_ORE, cube("iron_ore", 33));
    r.set(COAL_ORE, cube("coal_ore", 34));
    r.set(LOG, BlockInfo::top_side_bottom("log", 21, 20, 21));
    r.set(
        LEAVES,
        BlockInfo { render: Render::Cutout, tint_top: Tint::Foliage, tint_side: Tint::Foliage, ..cube("leaves", 52) },
    );
    r.set(19, cube("sponge", 48));
    r.set(20, BlockInfo { render: Render::Cutout, ..cube("glass", 49) });
    r.set(LAPIS_ORE, cube("lapis_ore", 160));
    r.set(22, cube("lapis_block", 144));
    r.set(24, BlockInfo::top_side_bottom("sandstone", 176, 192, 208));
    r.set(35, cube("wool", 64));
    r.set(41, cube("gold_block", 23));
    r.set(42, cube("iron_block", 22));
    r.set(45, cube("bricks", 7));
    r.set(46, BlockInfo::top_side_bottom("tnt", 9, 8, 10));
    r.set(47, BlockInfo::top_side_bottom("bookshelf", 4, 35, 4));
    r.set(48, cube("mossy_cobblestone", 36));
    r.set(49, cube("obsidian", 37));
    r.set(DIAMOND_ORE, cube("diamond_ore", 50));
    r.set(57, cube("diamond_block", 24));
    r.set(REDSTONE_ORE, cube("redstone_ore", 51));
    r.set(SNOW, cube("snow_block", 66));
    r.set(79, cube("ice", 67));
    r.set(CLAY, cube("clay", 72));
    r.set(110, BlockInfo::top_side_bottom("mycelium", 78, 77, 2));
    fill_from_tables(&mut r);
    r
}

/// Os blocos cúbicos que não estão na lista à mão entram pelas tabelas geradas do jogo (texturas por face e opacidade), e as
/// texturas que dependem do metadado (lã colorida, madeiras...) valem para todos.
fn fill_from_tables(r: &mut BlockRegistry) {
    use mcr_core::block::Shape;
    use crate::{block_data::{BOUNDS, BOUNDS_BY_META, COLLISION, EXISTS, OPAQUE_CUBE, RENDER_TYPE}, meta_data::{FACE_TILES, TEX_META}};
    let full = [0.0f64, 0.0, 0.0, 1.0, 1.0, 1.0];
    for id in 1..256usize {
        if !EXISTS[id] || (RENDER_TYPE[id] == 255 && !matches!(id, 63 | 68)) {
            continue;
        }
        let shape = match RENDER_TYPE[id] {
            0 => if !OPAQUE_CUBE[id] && BOUNDS[id] != full { Shape::Boxed } else { Shape::Cube },
            1 => Shape::Cross,
            2 => Shape::Torch,
            3 => Shape::Fire,
            4 => Shape::Liquid,
            6 | 19 => Shape::Crops,
            7 => Shape::Door,
            8 => Shape::Ladder,
            9 => Shape::Rail,
            10 => Shape::Stairs,
            11 => Shape::Fence,
            13 => Shape::Cactus,
            18 => Shape::Pane,
            22 => Shape::Chest,
            255 => Shape::Sign,
            5 if id == 55 => Shape::Wire,
            20 => Shape::Vine,
            23 => Shape::LilyPad,
            15 => Shape::Boxed,
            12 | 14 | 15 | 16 | 17 | 21 | 22 | 24 | 25 | 26 | 27 => Shape::Boxed,
            _ => continue, // fogo, fio de redstone: ainda sem forma
        };
        let t = FACE_TILES[id];
        let mut info = r.get(id as u16).cloned().unwrap_or(BlockInfo {
            name: "block",
            render: if OPAQUE_CUBE[id] { Render::Opaque } else { Render::Cutout },
            solid: COLLISION[id].is_some(),
            tiles: [t[0] as u16, t[1] as u16, t[2] as u16, t[3] as u16, t[4] as u16, t[5] as u16],
            tint_top: Tint::None,
            tint_side: Tint::None,
            shape: Shape::Cube,
            bounds: [0.0, 0.0, 0.0, 1.0, 1.0, 1.0],
        });
        info.shape = shape;
        info.bounds = BOUNDS[id].map(|v| v as f32);
        if shape != Shape::Cube {
            info.render = match id { 8 | 9 => Render::Translucent, 10 | 11 => Render::Opaque, _ => Render::Cutout };
            info.solid = COLLISION[id].is_some();
            info.tiles = [t[0] as u16, t[1] as u16, t[2] as u16, t[3] as u16, t[4] as u16, t[5] as u16];
        }
        if id == 106 {
            info.tint_side = Tint::Foliage;
        }
        r.set(id as u16, info);
    }
    for (id, tiles) in TEX_META {
        let mut t = [[0u16; 16]; 6];
        for f in 0..6 {
            for m in 0..16 {
                t[f][m] = tiles[f][m] as u16;
            }
        }
        r.set_meta_tiles(*id as u16, t);
    }
    for (id, bounds) in BOUNDS_BY_META {
        let mut b = [[0f32; 6]; 16];
        for m in 0..16 {
            b[m] = bounds[m].map(|v| v as f32);
        }
        r.set_meta_bounds(*id as u16, b);
    }
}
