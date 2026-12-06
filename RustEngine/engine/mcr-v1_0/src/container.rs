//! Telas de inventário do 1.0: porte de `pj` (Container, cliques e `mergeItemStack`), `gd` (inventário do jogador, grade 2×2),
//! `ace` (mesa de trabalho, 3×3), `afe` (espaço de resultado) e `pi` (espaço de armadura). Os espaços ficam na mesma ordem do original.
use mcr_core::{
    inventory::{Inventory, ItemRules, ItemStack},
    version::{Container, ContainerKind, SlotView},
};

use crate::{
    item_data::ITEM_MAX_DAMAGE,
    items::Items,
    recipes::{craft, Grid},
    tiles::TileRef,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Slot {
    Result,
    Grid(usize),
    /// índice em `Inventory::armor` (0 botas … 3 capacete)
    Armor(usize),
    Inv(usize),
    /// espaço do baú ou da fornalha, contado em todas as entidades abertas juntas
    Tile(usize),
}

pub struct CraftingScreen {
    kind: ContainerKind,
    width: usize,
    grid: Vec<Option<ItemStack>>,
    result: Option<ItemStack>,
    cursor: Option<ItemStack>,
    /// Na ordem do original, com a posição de cada espaço.
    slots: Vec<(Slot, i32, i32)>,
    /// Baú(s) ou fornalha abertos: o conteúdo é do mundo.
    tiles: Vec<TileRef>,
}

impl CraftingScreen {
    pub fn new(kind: ContainerKind) -> Self {
        let mut slots = Vec::new();
        let width = match kind {
            ContainerKind::Inventory => 2,
            ContainerKind::Workbench => 3,
            ContainerKind::Chest | ContainerKind::Furnace | ContainerKind::Creative => 0,
        };
        match kind {
            ContainerKind::Inventory => {
                slots.push((Slot::Result, 144, 36));
                for y in 0..2 {
                    for x in 0..2 {
                        slots.push((Slot::Grid(x + y * 2), 88 + x as i32 * 18, 26 + y as i32 * 18));
                    }
                }
                for i in 0..4 {
                    slots.push((Slot::Armor(3 - i), 8, 8 + i as i32 * 18));
                }
            }
            ContainerKind::Workbench => {
                slots.push((Slot::Result, 124, 35));
                for y in 0..3 {
                    for x in 0..3 {
                        slots.push((Slot::Grid(x + y * 3), 30 + x as i32 * 18, 17 + y as i32 * 18));
                    }
                }
            }
            ContainerKind::Chest | ContainerKind::Furnace | ContainerKind::Creative => {}
        }
        for y in 0..3 {
            for x in 0..9 {
                slots.push((Slot::Inv(x + (y + 1) * 9), 8 + x as i32 * 18, 84 + y as i32 * 18));
            }
        }
        for x in 0..9 {
            slots.push((Slot::Inv(x), 8 + x as i32 * 18, 142));
        }
        Self { kind, width, grid: vec![None; width * width], result: None, cursor: None, slots, tiles: Vec::new() }
    }

    /// Tela de um baú (1 ou 2 entidades de 27 espaços) ou de uma fornalha (1 entidade de 3), `ia`/`mq`/`eg` do original.
    pub fn with_tiles(kind: ContainerKind, tiles: Vec<TileRef>) -> Self {
        let mut slots = Vec::new();
        let (main_y, hot_y) = match kind {
            ContainerKind::Furnace => {
                slots.push((Slot::Tile(0), 56, 17));
                slots.push((Slot::Tile(1), 56, 53));
                slots.push((Slot::Tile(2), 116, 35));
                (84, 142)
            }
            _ => {
                let rows = tiles.len() as i32 * 3;
                for i in 0..(rows * 9) as usize {
                    slots.push((Slot::Tile(i), 8 + (i % 9) as i32 * 18, 18 + (i / 9) as i32 * 18));
                }
                (103 + (rows - 4) * 18, 161 + (rows - 4) * 18)
            }
        };
        for y in 0..3 {
            for x in 0..9 {
                slots.push((Slot::Inv(x + (y + 1) * 9), 8 + x as i32 * 18, main_y + y as i32 * 18));
            }
        }
        for x in 0..9 {
            slots.push((Slot::Inv(x), 8 + x as i32 * 18, hot_y));
        }
        Self { kind, width: 0, grid: Vec::new(), result: None, cursor: None, slots, tiles }
    }

    /// Quantos espaços de entidade há (27 por baú, 3 na fornalha).
    fn tile_slots(&self) -> usize {
        self.slots.iter().filter(|(s, _, _)| matches!(s, Slot::Tile(_))).count()
    }

    fn tile_at(&self, t: usize) -> (&TileRef, usize) {
        let per = if self.kind == ContainerKind::Furnace { 3 } else { 27 };
        (&self.tiles[t / per], t % per)
    }

    /// Primeiro espaço de inventário principal na lista (depois do resultado, da grade e da armadura).
    fn main_start(&self) -> usize {
        self.slots.iter().position(|(s, _, _)| matches!(s, Slot::Inv(_))).unwrap()
    }

    fn get(&self, inv: &Inventory, i: usize) -> Option<ItemStack> {
        match self.slots[i].0 {
            Slot::Result => self.result,
            Slot::Grid(g) => self.grid[g],
            Slot::Armor(a) => inv.armor[a],
            Slot::Inv(n) => inv.slots[n],
            Slot::Tile(t) => {
                let (h, i) = self.tile_at(t);
                let g = h.lock().unwrap();
                g.items[i]
            }
        }
    }

    /// `vv.c(dk)`: guarda no espaço; mexer na grade recalcula o resultado (`pj.a(de)`).
    fn set(&mut self, inv: &mut Inventory, i: usize, v: Option<ItemStack>) {
        let v = v.filter(|s| s.count > 0);
        match self.slots[i].0 {
            Slot::Result => self.result = v,
            Slot::Grid(g) => {
                self.grid[g] = v;
                self.recompute();
            }
            Slot::Armor(a) => inv.armor[a] = v,
            Slot::Inv(n) => inv.slots[n] = v,
            Slot::Tile(t) => {
                let (h, i) = self.tile_at(t);
                h.lock().unwrap().items[i] = v;
            }
        }
    }

    fn recompute(&mut self) {
        self.result = craft(&Grid { width: self.width, cells: &self.grid });
    }

    /// `vv.a()`: o espaço de armadura guarda 1; os outros, 64.
    fn limit(&self, i: usize) -> i32 {
        if matches!(self.slots[i].0, Slot::Armor(_)) { 1 } else { 64 }
    }

    /// `vv.a(dk)`: o resultado não aceita nada; a armadura só o seu tipo (e a abóbora no capacete).
    fn valid(&self, i: usize, s: &ItemStack) -> bool {
        match self.slots[i].0 {
            Slot::Result => false,
            Slot::Tile(2) if self.kind == ContainerKind::Furnace => false,
            Slot::Armor(a) => {
                if (298..=317).contains(&s.id) { ((s.id - 298) % 4) as usize == 3 - a } else { s.id == 86 && a == 3 }
            }
            _ => true,
        }
    }

    /// `afe.b(dk)`: tirar o resultado gasta 1 de cada ingrediente (e recalcula).
    fn take_result_ingredients(&mut self) {
        for cell in self.grid.iter_mut() {
            if let Some(s) = cell {
                s.count -= 1;
                if s.count <= 0 {
                    *cell = None;
                }
            }
        }
        self.recompute();
    }

    fn is_stackable(&self, s: &ItemStack) -> bool {
        Items.max_stack(s.id) > 1 && !(ITEM_MAX_DAMAGE[s.id as usize & 511] > 0 && s.damage > 0)
    }

    /// `pj.a(dk, de, para, inverso)` (mergeItemStack): junta `stack` nos espaços `[from, to)`. Devolve se algo foi guardado.
    fn merge(&mut self, inv: &mut Inventory, stack: &mut ItemStack, from: usize, to: usize, reverse: bool) -> bool {
        let mut moved = false;
        let order: Vec<usize> = if reverse { (from..to).rev().collect() } else { (from..to).collect() };
        let max = Items.max_stack(stack.id);
        if self.is_stackable(stack) {
            for &i in &order {
                if stack.count <= 0 {
                    break;
                }
                if let Some(mut target) = self.get(inv, i) {
                    if target.id == stack.id && (!Items.has_subtypes(stack.id) || stack.damage == target.damage) {
                        let sum = target.count + stack.count;
                        if sum <= max {
                            stack.count = 0;
                            target.count = sum;
                            self.set(inv, i, Some(target));
                            moved = true;
                        } else if target.count < max {
                            stack.count -= max - target.count;
                            target.count = max;
                            self.set(inv, i, Some(target));
                            moved = true;
                        }
                    }
                }
            }
        }
        if stack.count > 0 {
            for &i in &order {
                if self.get(inv, i).is_none() {
                    self.set(inv, i, Some(*stack));
                    stack.count = 0;
                    moved = true;
                    break;
                }
            }
        }
        moved
    }

    /// `gd.a(int)` / `ace.a(int)`: shift+clique manda o item para o outro lado (resultado e grade → inventário inteiro,
    /// principal ↔ barra). Devolve uma cópia do que havia no espaço, ou `None` se nada mexeu.
    fn quick_move(&mut self, inv: &mut Inventory, i: usize) -> Option<ItemStack> {
        let orig = self.get(inv, i)?;
        let mut stack = orig;
        let main = self.main_start();
        let hotbar = main + 27;
        let end = hotbar + 9;
        let tiles = self.tile_slots();
        let ok = if self.kind == ContainerKind::Chest {
            if i < tiles { self.merge(inv, &mut stack, main, end, true) } else { self.merge(inv, &mut stack, 0, tiles, false) }
        } else if i == 0 || (self.kind == ContainerKind::Furnace && i == 2) {
            self.merge(inv, &mut stack, main, end, true)
        } else if i >= main && i < hotbar {
            self.merge(inv, &mut stack, hotbar, end, false)
        } else if i >= hotbar && i < end {
            self.merge(inv, &mut stack, main, hotbar, false)
        } else {
            self.merge(inv, &mut stack, main, end, false)
        };
        if !ok {
            return None;
        }
        if stack.count == 0 {
            self.set(inv, i, None);
        } else {
            self.set(inv, i, Some(stack));
        }
        if stack.count == orig.count {
            return None;
        }
        if matches!(self.slots[i].0, Slot::Result) {
            self.take_result_ingredients();
        }
        Some(orig)
    }
}

impl Container for CraftingScreen {
    fn background(&self) -> &'static str {
        match self.kind {
            ContainerKind::Inventory | ContainerKind::Creative => "gui/inventory.png",
            ContainerKind::Workbench => "gui/crafting.png",
            ContainerKind::Chest => "gui/container.png",
            ContainerKind::Furnace => "gui/furnace.png",
        }
    }

    fn chest_rows(&self) -> i32 {
        if self.kind == ContainerKind::Chest { self.tiles.len() as i32 * 3 } else { 0 }
    }

    fn decorations(&self) -> Vec<[i32; 6]> {
        if self.kind != ContainerKind::Furnace {
            return Vec::new();
        }
        let t = self.tiles[0].lock().unwrap();
        let mut out = Vec::new();
        if t.burn > 0 {
            let f = t.flame(12);
            out.push([56, 36 + 12 - f, 176, 12 - f, 14, f + 2]);
        }
        out.push([79, 34, 176, 14, t.arrow(24) + 1, 16]);
        out
    }

    fn labels(&self) -> Vec<(&'static str, i32, i32)> {
        match self.kind {
            ContainerKind::Inventory | ContainerKind::Creative => vec![("Crafting", 86, 16)],
            ContainerKind::Workbench => vec![("Crafting", 28, 6), ("Inventory", 8, 166 - 96 + 2)],
            ContainerKind::Chest => vec![(if self.tiles.len() > 1 { "Large chest" } else { "Chest" }, 8, 6), ("Inventory", 8, 114 + self.tiles.len() as i32 * 54 - 96 + 2)],
            ContainerKind::Furnace => vec![("Furnace", 60, 6), ("Inventory", 8, 166 - 96 + 2)],
        }
    }

    fn slots(&self, inventory: &Inventory) -> Vec<SlotView> {
        (0..self.slots.len()).map(|i| SlotView { x: self.slots[i].1, y: self.slots[i].2, stack: self.get(inventory, i) }).collect()
    }

    fn cursor(&self) -> Option<ItemStack> {
        self.cursor
    }

    /// `pj.a(slot, botão, shift, jogador)`.
    fn click(&mut self, slot: i32, button: u8, shift: bool, inv: &mut Inventory) -> Option<ItemStack> {
        if button > 1 {
            return None;
        }
        if slot == -999 {
            // fora da tela: joga o item da mão (tudo com o esquerdo, um com o direito)
            let cursor = self.cursor?;
            if button == 0 {
                self.cursor = None;
                return Some(cursor);
            }
            let mut c = cursor;
            c.count -= 1;
            self.cursor = Some(c).filter(|s| s.count > 0);
            return Some(ItemStack::new(cursor.id, 1, cursor.damage));
        }
        if slot < 0 || slot as usize >= self.slots.len() {
            return None;
        }
        let i = slot as usize;
        if shift {
            // repete enquanto o espaço ainda tem o mesmo item e algo se move (`pj.b` chama de novo)
            let id = self.get(inv, i)?.id;
            let first = self.quick_move(inv, i);
            let mut guard = 0;
            while first.is_some() && guard < 4096 {
                guard += 1;
                if self.get(inv, i).map(|s| s.id) != Some(id) || self.quick_move(inv, i).is_none() {
                    break;
                }
            }
            return None;
        }
        let here = self.get(inv, i);
        let cursor = self.cursor;
        let is_result = matches!(self.slots[i].0, Slot::Result);
        match (here, cursor) {
            (None, Some(mut c)) => {
                if self.valid(i, &c) {
                    let mut n = if button == 0 { c.count } else { 1 };
                    n = n.min(self.limit(i));
                    self.set(inv, i, Some(ItemStack::new(c.id, n, c.damage)));
                    c.count -= n;
                    self.cursor = Some(c).filter(|s| s.count > 0);
                }
            }
            (Some(mut s), None) => {
                // o resultado sai inteiro (o espaço de resultado devolve a pilha toda); nos outros, tudo ou a metade
                let n = if is_result || button == 0 { s.count } else { (s.count + 1) / 2 };
                let taken = ItemStack::new(s.id, n, s.damage);
                s.count -= n;
                self.cursor = Some(taken);
                self.set(inv, i, Some(s).filter(|v| v.count > 0));
                if is_result {
                    self.take_result_ingredients();
                }
            }
            (Some(mut s), Some(mut c)) => {
                if self.valid(i, &c) {
                    if s.id != c.id || (Items.has_subtypes(s.id) && s.damage != c.damage) {
                        // itens diferentes: troca, se a pilha da mão cabe no espaço
                        if c.count <= self.limit(i) {
                            self.set(inv, i, Some(c));
                            self.cursor = Some(s);
                        }
                    } else {
                        let mut n = if button == 0 { c.count } else { 1 };
                        n = n.min(self.limit(i) - s.count);
                        n = n.min(Items.max_stack(c.id) - s.count);
                        n = n.max(0);
                        c.count -= n;
                        s.count += n;
                        self.cursor = Some(c).filter(|v| v.count > 0);
                        self.set(inv, i, Some(s));
                    }
                } else if s.id == c.id && Items.max_stack(c.id) > 1 && (!Items.has_subtypes(c.id) || s.damage == c.damage) {
                    // espaço que não aceita (o resultado): a pilha da mão leva o que couber do resultado
                    let n = s.count;
                    if n > 0 && n + c.count <= Items.max_stack(c.id) {
                        c.count += n;
                        self.cursor = Some(c);
                        self.set(inv, i, None);
                        if is_result {
                            self.take_result_ingredients();
                        }
                    }
                }
            }
            (None, None) => {}
        }
        None
    }

    /// `pj.b(jogador)` + `gd.b`/`ace.b`: o cursor e a grade de criação são jogados ao mundo.
    fn close(&mut self) -> Vec<ItemStack> {
        let mut out: Vec<ItemStack> = self.cursor.take().into_iter().collect();
        for cell in self.grid.iter_mut() {
            out.extend(cell.take());
        }
        self.result = None;
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn stack(id: u16, count: i32) -> ItemStack {
        ItemStack::new(id, count, 0)
    }

    #[test]
    fn craft_planks_then_shift_click_the_result() {
        let mut inv = Inventory::default();
        inv.slots[0] = Some(stack(17, 3)); // 3 troncos na barra
        let mut c = CraftingScreen::new(ContainerKind::Inventory);
        // pega os troncos (barra = espaço 36 na lista do inventário), põe 1 na grade
        c.click(36, 0, false, &mut inv);
        assert_eq!(c.cursor(), Some(stack(17, 3)));
        c.click(1, 1, false, &mut inv); // botão direito: um tronco na grade
        assert_eq!(c.cursor(), Some(stack(17, 2)));
        assert_eq!(c.slots(&inv)[0].stack, Some(stack(5, 4))); // resultado: 4 tábuas
        c.click(0, 0, true, &mut inv); // shift no resultado: manda para o inventário
        assert_eq!(c.slots(&inv)[0].stack, None);
        let planks: i32 = inv.slots.iter().flatten().filter(|s| s.id == 5).map(|s| s.count).sum();
        assert_eq!(planks, 4);
    }

    #[test]
    fn closing_returns_the_cursor_and_grid_items() {
        let mut inv = Inventory::default();
        inv.slots[0] = Some(stack(3, 5));
        let mut c = CraftingScreen::new(ContainerKind::Workbench);
        c.click(37, 0, false, &mut inv);
        c.click(1, 1, false, &mut inv);
        let back = c.close();
        let total: i32 = back.iter().map(|s| s.count).sum();
        assert_eq!(total, 5);
    }

    #[test]
    fn armor_slot_only_takes_its_own_piece() {
        let mut inv = Inventory::default();
        inv.slots[0] = Some(stack(310, 1)); // capacete de diamante
        inv.slots[1] = Some(stack(311, 1)); // peitoral
        let mut c = CraftingScreen::new(ContainerKind::Inventory);
        c.click(36, 0, false, &mut inv);
        c.click(5, 0, false, &mut inv); // espaço do capacete
        assert_eq!(inv.armor[3], Some(stack(310, 1)));
        c.click(37, 0, false, &mut inv);
        c.click(5, 0, false, &mut inv); // peitoral no capacete: recusa
        assert_eq!(inv.armor[3], Some(stack(310, 1)));
        assert_eq!(c.cursor(), Some(stack(311, 1)));
    }
}
