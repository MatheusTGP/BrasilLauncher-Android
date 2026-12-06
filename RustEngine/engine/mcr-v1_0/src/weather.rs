//! O tempo do 1.0 (`ry.h()` e `ry.f()`): chuva e tempestade alternam por temporizadores sorteados; a intensidade sobe e desce 0,01 por
//! tique; quando chove, as colunas frias recebem neve e, na tempestade, raios caem de vez em quando.
use crate::{
    block_data::{LIGHT_OPACITY, MATERIAL_ID},
    world::{World, BLOCK},
};

#[derive(Clone, Debug, Default)]
pub struct WeatherState {
    pub raining: bool,
    pub rain_time: i32,
    pub thundering: bool,
    pub thunder_time: i32,
    pub rain: f32,
    pub prev_rain: f32,
    pub thunder: f32,
    pub prev_thunder: f32,
    /// `ry.q`: tiques que faltam do clarão de um raio.
    pub flash: i32,
}

impl World {
    /// `ry.h()`: um tique do tempo.
    pub fn weather_tick(&mut self) {
        let w = &mut self.weather;
        if w.flash > 0 {
            w.flash -= 1;
        }
        if w.rain_time <= 0 {
            w.rain_time = if w.raining { self.rng.next_int_bound(12000) + 3600 } else { self.rng.next_int_bound(168000) + 12000 };
        } else {
            w.rain_time -= 1;
            if w.rain_time <= 0 {
                w.raining = !w.raining;
            }
        }
        if w.thunder_time <= 0 {
            w.thunder_time = if w.thundering { self.rng.next_int_bound(12000) + 12000 } else { self.rng.next_int_bound(168000) + 12000 };
        } else {
            w.thunder_time -= 1;
            if w.thunder_time <= 0 {
                w.thundering = !w.thundering;
            }
        }
        w.prev_thunder = w.thunder;
        w.thunder = (w.thunder + if w.thundering { 0.01 } else { -0.01 }).clamp(0.0, 1.0);
        w.prev_rain = w.rain;
        w.rain = (w.rain + if w.raining { 0.01 } else { -0.01 }).clamp(0.0, 1.0);
    }

    /// `ry.r(x, y, z)`: a célula `y` aceita uma camada de neve (frio, pouca luz de bloco, ar em cima de um chão sólido e seco).
    pub(crate) fn can_snow_at(&mut self, x: i32, y: i32, z: i32) -> bool {
        if self.terrain.temperature_at(x, z) > 0.15f32 || y < 1 || y >= 128 || self.stored_light(BLOCK, x, y, z) >= 10 {
            return false;
        }
        let below = self.block(x, y - 1, z);
        let here = self.block(x, y, z);
        here == 0 && below != 0 && below != 79 && !matches!(below, 8..=11) && LIGHT_OPACITY[below as usize] >= 15 || here == 0 && below == 18 && MATERIAL_ID[below as usize] != 6
    }

    /// Para cada coluna do chunk: 0 sem chuva (deserto), 1 chuva, 2 neve (temperatura de `ry.a(...)` e `adt.g(float)`).
    pub fn climate_of(&mut self, cx: i32, cz: i32) -> Vec<u8> {
        let mut out = vec![0u8; 256];
        for lz in 0..16 {
            for lx in 0..16 {
                let (x, z) = (cx * 16 + lx, cz * 16 + lz);
                let b = self.biome_at(x, z);
                out[(lz * 16 + lx) as usize] = if b.rainfall <= 0.0 { 0 } else if self.terrain.temperature_at(x, z) >= 0.2 { 1 } else { 2 };
            }
        }
        out
    }
}
