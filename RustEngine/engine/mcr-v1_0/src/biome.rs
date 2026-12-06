//! Tabela de biomas do 1.0 (original: classe `sr` e subclasses). Só o que a geração de terreno e de camadas usa.
//! Os ids são os do jogo (`sr.F`).
pub const OCEAN: i32 = 0;
pub const PLAINS: i32 = 1;
pub const DESERT: i32 = 2;
pub const EXTREME_HILLS: i32 = 3;
pub const FOREST: i32 = 4;
pub const TAIGA: i32 = 5;
pub const SWAMPLAND: i32 = 6;
pub const RIVER: i32 = 7;
pub const HELL: i32 = 8;
pub const SKY: i32 = 9;
pub const FROZEN_OCEAN: i32 = 10;
pub const FROZEN_RIVER: i32 = 11;
pub const ICE_PLAINS: i32 = 12;
pub const ICE_MOUNTAINS: i32 = 13;
pub const MUSHROOM_ISLAND: i32 = 14;
pub const MUSHROOM_SHORE: i32 = 15;

/// Bloco de superfície e de preenchimento, como ids do jogo.
#[derive(Clone, Copy, Debug)]
pub struct Biome {
    pub id: i32,
    pub name: &'static str,
    /// `y` no original: temperatura.
    pub temperature: f32,
    /// `z` no original: umidade.
    pub rainfall: f32,
    /// `w`: altura mínima (raiz).
    pub min_height: f32,
    /// `x`: variação de altura.
    pub max_height: f32,
    /// `t`: bloco do topo (grama = 2).
    pub top: u8,
    /// `u`: bloco abaixo do topo (terra = 3).
    pub filler: u8,
}

const fn b(id: i32, name: &'static str, temperature: f32, rainfall: f32, min_height: f32, max_height: f32) -> Biome {
    Biome { id, name, temperature, rainfall, min_height, max_height, top: 2, filler: 3 }
}

/// Valores padrão do original: temperatura 0.5, umidade 0.5, altura 0.1 / 0.3.
pub const BIOMES: [Biome; 16] = [
    b(OCEAN, "Ocean", 0.5, 0.5, -1.0, 0.4),
    b(PLAINS, "Plains", 0.8, 0.4, 0.1, 0.3),
    Biome { top: 12, filler: 12, ..b(DESERT, "Desert", 2.0, 0.0, 0.1, 0.2) },
    b(EXTREME_HILLS, "Extreme Hills", 0.2, 0.3, 0.2, 1.8),
    b(FOREST, "Forest", 0.7, 0.8, 0.1, 0.3),
    b(TAIGA, "Taiga", 0.3, 0.8, 0.1, 0.4),
    b(SWAMPLAND, "Swampland", 0.8, 0.9, -0.2, 0.1),
    b(RIVER, "River", 0.5, 0.5, -0.5, 0.0),
    b(HELL, "Hell", 2.0, 0.0, 0.1, 0.3),
    b(SKY, "Sky", 0.5, 0.5, 0.1, 0.3),
    b(FROZEN_OCEAN, "FrozenOcean", 0.0, 0.5, -1.0, 0.5),
    b(FROZEN_RIVER, "FrozenRiver", 0.0, 0.5, -0.5, 0.0),
    b(ICE_PLAINS, "Ice Plains", 0.0, 0.5, 0.1, 0.3),
    b(ICE_MOUNTAINS, "Ice Mountains", 0.0, 0.5, 0.2, 1.8),
    Biome { top: 110, ..b(MUSHROOM_ISLAND, "MushroomIsland", 0.9, 1.0, 0.2, 1.0) },
    Biome { top: 110, ..b(MUSHROOM_SHORE, "MushroomIslandShore", 0.9, 1.0, -1.0, 0.1) },
];

pub fn biome(id: i32) -> &'static Biome {
    &BIOMES[id as usize]
}

/// `sr.f()`: a temperatura como inteiro de 16.16 (usado pelas camadas de temperatura).
pub fn temperature_fixed(id: i32) -> i32 {
    (biome(id).temperature * 65536.0) as i32
}

/// `sr.e()`: a umidade como inteiro de 16.16.
pub fn rainfall_fixed(id: i32) -> i32 {
    (biome(id).rainfall * 65536.0) as i32
}
