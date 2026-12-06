//! Entidades de bloco do 1.0: baú (`tu`, 27 espaços; dois lado a lado formam o baú grande, `adv`) e fornalha (`oe`, 3 espaços).
//! O conteúdo mora no mundo, compartilhado com a tela aberta (`Arc<Mutex<..>>`), e a fornalha queima mesmo com a tela fechada.
use std::{
    collections::HashMap,
    fs,
    sync::{Arc, Mutex},
};

use mcr_core::inventory::{ItemRules, ItemStack};

use crate::{
    items::Items,
    smelt_data::{FUEL, SMELTING},
    world::World,
};

pub const CHEST: u8 = 54;
pub const FURNACE: u8 = 61;
pub const FURNACE_LIT: u8 = 62;

pub fn is_tile_block(id: u8) -> bool {
    matches!(id, CHEST | FURNACE | FURNACE_LIT)
}

#[derive(Default, Clone)]
pub struct TileData {
    pub items: Vec<Option<ItemStack>>,
    /// `oe.a`: tiques de queima que faltam.
    pub burn: i32,
    /// `oe.b`: quanto durava o combustível aceso (para a altura da chama).
    pub burn_max: i32,
    /// `oe.j`: progresso do cozimento, de 0 a 200.
    pub cook: i32,
}

pub type TileRef = Arc<Mutex<TileData>>;

/// `oe.a(dk)`: quanto tempo o item queima como combustível.
pub fn fuel_time(stack: Option<&ItemStack>) -> i32 {
    stack.map_or(0, |s| FUEL.iter().find(|(id, _)| *id == s.id).map_or(0, |(_, t)| *t))
}

/// `mt.a(id)`: o resultado de fundir o item.
pub fn smelt_result(id: u16) -> Option<ItemStack> {
    SMELTING.iter().find(|(i, ..)| *i == id).map(|&(_, r, n, d)| ItemStack::new(r, n, d))
}

impl TileData {
    pub fn new(len: usize) -> Self {
        Self { items: vec![None; len], ..Self::default() }
    }

    /// `oe.p()`: dá para fundir o que está na entrada.
    fn can_smelt(&self) -> bool {
        let Some(input) = self.items[0] else { return false };
        let Some(result) = smelt_result(input.id) else { return false };
        let Some(out) = self.items[2] else { return true };
        if out.id != result.id || out.damage != result.damage {
            return false;
        }
        if out.count < 64 && out.count < Items.max_stack(out.id) {
            true
        } else {
            out.count < Items.max_stack(result.id)
        }
    }

    /// `oe.o()`: termina de fundir um item.
    fn smelt_one(&mut self) {
        if !self.can_smelt() {
            return;
        }
        let input = self.items[0].unwrap();
        let result = smelt_result(input.id).unwrap();
        match &mut self.items[2] {
            None => self.items[2] = Some(result),
            Some(out) if out.id == result.id => out.count += 1,
            _ => {}
        }
        let i = self.items[0].as_mut().unwrap();
        i.count -= 1;
        if i.count <= 0 {
            self.items[0] = None;
        }
    }

    /// `oe.b()`: um tique da fornalha. Devolve se ela estava acesa e se está acesa agora.
    pub fn furnace_tick(&mut self) -> (bool, bool) {
        let was = self.burn > 0;
        if self.burn > 0 {
            self.burn -= 1;
        }
        if self.burn == 0 && self.can_smelt() {
            self.burn = fuel_time(self.items[1].as_ref());
            self.burn_max = self.burn;
            if self.burn > 0 {
                if let Some(f) = self.items[1].as_mut() {
                    f.count -= 1;
                    if f.count == 0 {
                        self.items[1] = None;
                    }
                }
            }
        }
        if self.burn > 0 && self.can_smelt() {
            self.cook += 1;
            if self.cook == 200 {
                self.cook = 0;
                self.smelt_one();
            }
        } else {
            self.cook = 0;
        }
        (was, self.burn > 0)
    }

    /// `oe.b(int)`: a altura da chama, de 0 a `scale`.
    pub fn flame(&self, scale: i32) -> i32 {
        let max = if self.burn_max == 0 { 200 } else { self.burn_max };
        self.burn * scale / max
    }

    /// `oe.a(int)`: o progresso da seta, de 0 a `scale`.
    pub fn arrow(&self, scale: i32) -> i32 {
        self.cook * scale / 200
    }
}

fn stack_text(s: &Option<ItemStack>) -> String {
    s.map_or("-".into(), |s| format!("{}:{}:{}", s.id, s.count, s.damage))
}

fn parse_stack(t: &str) -> Option<ItemStack> {
    let p: Vec<i32> = t.split(':').filter_map(|v| v.parse().ok()).collect();
    (p.len() == 3 && p[1] > 0).then(|| ItemStack::new(p[0] as u16, p[1], p[2]))
}

impl World {
    /// O conteúdo do bloco em `(x, y, z)`; cria vazio se o bloco é baú ou fornalha e ainda não tinha.
    pub fn tile(&mut self, x: i32, y: i32, z: i32) -> Option<TileRef> {
        let id = self.block(x, y, z);
        if !is_tile_block(id) {
            return None;
        }
        let len = if id == CHEST { 27 } else { 3 };
        Some(self.tiles.entry((x, y, z)).or_insert_with(|| Arc::new(Mutex::new(TileData::new(len)))).clone())
    }

    /// O bloco `(x, y, z)` deixou de ser baú/fornalha: o conteúdo cai (`yy.d(ry, x, y, z)` do baú e da fornalha).
    pub fn spill_tile(&mut self, x: i32, y: i32, z: i32) {
        if let Some(t) = self.tiles.remove(&(x, y, z)) {
            let mut t = t.lock().unwrap();
            for s in t.items.iter_mut() {
                if let Some(s) = s.take() {
                    self.spilled.push((x, y, z, s));
                }
            }
        }
    }

    /// Um tique de todas as fornalhas de chunks carregados.
    pub fn tick_tiles(&mut self) {
        let furnaces: Vec<((i32, i32, i32), TileRef)> = self.tiles.iter().map(|(k, v)| (*k, v.clone())).collect();
        for ((x, y, z), tile) in furnaces {
            if !self.is_loaded(x >> 4, z >> 4) {
                continue;
            }
            let id = self.block(x, y, z);
            if id != FURNACE && id != FURNACE_LIT {
                continue;
            }
            let (was, now) = tile.lock().unwrap().furnace_tick();
            if was != now {
                // `eu.a(boolean, ...)`: troca entre fornalha apagada e acesa, mantendo o lado para onde olha
                let meta = self.meta(x, y, z);
                self.set_block_meta_notify(x, y, z, if now { FURNACE_LIT } else { FURNACE }, meta);
                // `eu.a(boolean, ...)`: a troca roda o `onBlockAdded` (que reescolhe a frente) e depois devolve o lado
                self.set_meta_notify(x, y, z, meta);
            }
        }
    }

    /// Escreve todas as entidades de bloco em `tiles.txt` na pasta de salvamento.
    pub(crate) fn save_tiles(&self) {
        let Some(dir) = &self.save_dir else { return };
        let mut text = String::new();
        for ((x, y, z), t) in &self.tiles {
            let t = t.lock().unwrap();
            text.push_str(&format!("{x} {y} {z} {} {} {} {}\n", t.burn, t.burn_max, t.cook, t.items.iter().map(stack_text).collect::<Vec<_>>().join(" ")));
        }
        let tmp = dir.join("tiles.tmp");
        if fs::write(&tmp, text).is_ok() {
            let _ = fs::rename(&tmp, dir.join("tiles.txt"));
        }
    }

    /// `signs.txt`: `x y z` e as quatro linhas separadas por tabulação.
    pub(crate) fn save_signs(&self) {
        let Some(dir) = &self.save_dir else { return };
        let mut text = String::new();
        for ((x, y, z), lines) in &self.signs {
            text.push_str(&format!("{x} {y} {z}\t{}\n", lines.join("\t")));
        }
        let tmp = dir.join("signs.tmp");
        if fs::write(&tmp, text).is_ok() {
            let _ = fs::rename(&tmp, dir.join("signs.txt"));
        }
    }

    pub(crate) fn load_signs(&mut self) {
        let Some(dir) = &self.save_dir else { return };
        let Ok(text) = fs::read_to_string(dir.join("signs.txt")) else { return };
        let mut map = HashMap::new();
        for line in text.lines() {
            let f: Vec<&str> = line.split('\t').collect();
            if f.len() < 5 {
                continue;
            }
            let n: Vec<i32> = f[0].split_whitespace().map(|v| v.parse().unwrap_or(0)).collect();
            if n.len() == 3 {
                map.insert((n[0], n[1], n[2]), [f[1].to_string(), f[2].to_string(), f[3].to_string(), f[4].to_string()]);
            }
        }
        self.signs = map;
    }

    pub(crate) fn load_tiles(&mut self) {
        let Some(dir) = &self.save_dir else { return };
        let Ok(text) = fs::read_to_string(dir.join("tiles.txt")) else { return };
        let mut map: HashMap<(i32, i32, i32), TileRef> = HashMap::new();
        for line in text.lines() {
            let f: Vec<&str> = line.split_whitespace().collect();
            if f.len() < 7 {
                continue;
            }
            let n: Vec<i32> = f[..6].iter().map(|v| v.parse().unwrap_or(0)).collect();
            let items: Vec<Option<ItemStack>> = f[6..].iter().map(|t| parse_stack(t)).collect();
            map.insert((n[0], n[1], n[2]), Arc::new(Mutex::new(TileData { items, burn: n[3], burn_max: n[4], cook: n[5] })));
        }
        self.tiles = map;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn furnace(input: Option<ItemStack>, fuel: Option<ItemStack>) -> TileData {
        let mut t = TileData::new(3);
        t.items[0] = input;
        t.items[1] = fuel;
        t
    }

    #[test]
    fn coal_smelts_eight_items_and_iron_ore_becomes_an_ingot() {
        let mut t = furnace(Some(ItemStack::new(15, 9, 0)), Some(ItemStack::new(263, 1, 0)));
        for _ in 0..(200 * 8) {
            t.furnace_tick();
        }
        // 1600 tiques de carvão = 8 fundições
        assert_eq!(t.items[2].map(|s| (s.id, s.count)), Some((265, 8)));
        assert_eq!(t.items[0].map(|s| s.count), Some(1));
        assert!(t.items[1].is_none());
    }

    #[test]
    fn fuel_burns_even_for_a_single_item_and_stops_without_input() {
        let mut t = furnace(Some(ItemStack::new(12, 1, 0)), Some(ItemStack::new(5, 2, 0)));
        for _ in 0..200 {
            t.furnace_tick();
        }
        assert_eq!(t.items[2].map(|s| s.id), Some(20));
        // o resto da tábua queima sem entrada, sem consumir uma segunda
        for _ in 0..400 {
            t.furnace_tick();
        }
        assert_eq!(t.items[1].map(|s| s.count), Some(1));
        assert_eq!(t.burn, 0);
    }

    #[test]
    fn output_of_a_different_item_blocks_smelting() {
        let mut t = furnace(Some(ItemStack::new(15, 1, 0)), Some(ItemStack::new(263, 1, 0)));
        t.items[2] = Some(ItemStack::new(266, 1, 0));
        for _ in 0..300 {
            t.furnace_tick();
        }
        assert_eq!(t.items[0].map(|s| s.count), Some(1));
        assert_eq!(t.cook, 0);
    }

    #[test]
    fn tiles_survive_a_save_and_load() {
        let dir = std::env::temp_dir().join(format!("mcr-tiles-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let mut w = World::new(5);
        w.set_save_dir(Some(dir.clone()));
        w.load(0, 0);
        w.set_block_notify(3, 100, 3, 54);
        let t = w.tile(3, 100, 3).unwrap();
        t.lock().unwrap().items[5] = Some(ItemStack::new(264, 12, 0));
        w.save_dirty();
        let mut w2 = World::new(5);
        w2.set_save_dir(Some(dir.clone()));
        w2.load(0, 0);
        let t2 = w2.tile(3, 100, 3).unwrap();
        assert_eq!(t2.lock().unwrap().items[5].map(|s| (s.id, s.count)), Some((264, 12)));
        let _ = fs::remove_dir_all(&dir);
    }
}

impl World {
    /// `au.a(ry, x, y, z)` (onBlockAdded do baú): escolhe a frente deste baú e dos baús vizinhos.
    pub(crate) fn chest_added(&mut self, x: i32, y: i32, z: i32) {
        self.chest_face(x, y, z);
        for (dx, dz) in [(0, -1), (0, 1), (-1, 0), (1, 0)] {
            if self.block(x + dx, y, z + dz) == CHEST {
                self.chest_face(x + dx, y, z + dz);
            }
        }
    }

    /// `au.a_(ry, x, y, z)`: a frente do baú (2 a 5) vira para o lado livre; num baú duplo, os dois concordam.
    fn chest_face(&mut self, x: i32, y: i32, z: i32) {
        use crate::block_data::OPAQUE_CUBE;
        let m = |id: u8| OPAQUE_CUBE[id as usize];
        let n = self.block(x, y, z - 1);
        let s = self.block(x, y, z + 1);
        let w = self.block(x - 1, y, z);
        let e = self.block(x + 1, y, z);
        let mut face: u8 = 4;
        if n == CHEST || s == CHEST {
            let oz = if n == CHEST { z - 1 } else { z + 1 };
            let w2 = self.block(x - 1, y, oz);
            let e2 = self.block(x + 1, y, oz);
            face = 5;
            let other = self.meta(x, y, oz);
            if other == 4 {
                face = 4;
            }
            if (m(w) || m(w2)) && !m(e) && !m(e2) {
                face = 5;
            }
            if (m(e) || m(e2)) && !m(w) && !m(w2) {
                face = 4;
            }
        } else if w != CHEST && e != CHEST {
            face = 3;
            if m(n) && !m(s) {
                face = 3;
            }
            if m(s) && !m(n) {
                face = 2;
            }
            if m(w) && !m(e) {
                face = 5;
            }
            if m(e) && !m(w) {
                face = 4;
            }
        } else {
            let ox = if w == CHEST { x - 1 } else { x + 1 };
            let n2 = self.block(ox, y, z - 1);
            let s2 = self.block(ox, y, z + 1);
            face = 3;
            let other = self.meta(ox, y, z);
            if other == 2 {
                face = 2;
            }
            if (m(n) || m(n2)) && !m(s) && !m(s2) {
                face = 3;
            }
            if (m(s) || m(s2)) && !m(n) && !m(n2) {
                face = 2;
            }
        }
        self.set_meta_notify(x, y, z, face);
    }
}

impl World {
    /// `eu.a(ry, x, y, z)` → `eu.g`: a fornalha posta vira a frente para o lado sem cubo opaco (o jogador depois a gira, `eu.a(ry,
    /// x, y, z, nq)`).
    pub(crate) fn furnace_added(&mut self, x: i32, y: i32, z: i32) {
        use crate::block_data::OPAQUE_CUBE;
        let m = |id: u8| OPAQUE_CUBE[id as usize];
        let n = self.block(x, y, z - 1);
        let s = self.block(x, y, z + 1);
        let w = self.block(x - 1, y, z);
        let e = self.block(x + 1, y, z);
        let mut face = 3;
        if m(n) && !m(s) {
            face = 3;
        }
        if m(s) && !m(n) {
            face = 2;
        }
        if m(w) && !m(e) {
            face = 5;
        }
        if m(e) && !m(w) {
            face = 4;
        }
        self.set_meta_notify(x, y, z, face);
    }
}
