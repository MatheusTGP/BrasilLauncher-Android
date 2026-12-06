//! `hj` (GuiContainerCreative) do 1.0: a lista de todos os blocos e itens (8 colunas × 9 linhas, com rolagem) e a barra do jogador.
//! Clicar num item da lista pega uma pilha (botão direito: um só); clicar na lista com item na mão joga o item fora.
use mcr_core::{
    inventory::{Inventory, ItemRules, ItemStack},
    version::{Container, SlotView},
};

use crate::{creative_data::CREATIVE_ITEMS, items::Items};

const COLS: usize = 8;
const ROWS: usize = 9;

pub struct CreativeScreen {
    items: Vec<ItemStack>,
    scroll: usize,
    cursor: Option<ItemStack>,
}

/// A lista do criativo do 1.0 (`afp`): a mesma ordem e os mesmos itens, gerados do jogo original pelo `CreativeOracle`.
pub fn all_items() -> Vec<ItemStack> {
    CREATIVE_ITEMS.iter().map(|(id, damage)| ItemStack::new(*id, 1, *damage as i32)).collect()
}

impl CreativeScreen {
    pub fn new() -> Self {
        Self { items: all_items(), scroll: 0, cursor: None }
    }

    fn max_scroll(&self) -> usize {
        self.items.len().div_ceil(COLS).saturating_sub(ROWS)
    }
}

impl Default for CreativeScreen {
    fn default() -> Self {
        Self::new()
    }
}

impl Container for CreativeScreen {
    fn background(&self) -> &'static str {
        "gui/allitems.png"
    }

    fn height(&self) -> Option<i32> {
        Some(208)
    }

    fn scroll(&mut self, dir: i32) {
        self.scroll = if dir > 0 { self.scroll.saturating_sub(1) } else { (self.scroll + 1).min(self.max_scroll()) };
    }

    fn labels(&self) -> Vec<(&'static str, i32, i32)> {
        vec![("Item selection", 8, 6)]
    }

    fn slots(&self, inventory: &Inventory) -> Vec<SlotView> {
        let mut v = Vec::with_capacity(COLS * ROWS + 9);
        for row in 0..ROWS {
            for col in 0..COLS {
                let stack = self.items.get((self.scroll + row) * COLS + col).copied();
                v.push(SlotView { x: 8 + col as i32 * 18, y: 18 + row as i32 * 18, stack });
            }
        }
        for i in 0..9 {
            v.push(SlotView { x: 8 + i as i32 * 18, y: 184, stack: inventory.slots[i] });
        }
        // a barra de rolagem: tocar em cima sobe, embaixo desce (no celular não há roda do mouse)
        v.push(SlotView { x: 155, y: 18, stack: None });
        v.push(SlotView { x: 155, y: 162, stack: None });
        v
    }

    fn cursor(&self) -> Option<ItemStack> {
        self.cursor
    }

    fn click(&mut self, slot: i32, button: u8, shift: bool, inv: &mut Inventory) -> Option<ItemStack> {
        if button > 1 {
            return None;
        }
        if slot == -999 {
            return self.cursor.take();
        }
        if slot < 0 {
            return None;
        }
        let slot = slot as usize;
        if slot < COLS * ROWS {
            let Some(item) = self.items.get((self.scroll + slot / COLS) * COLS + slot % COLS).copied() else {
                self.cursor = None;
                return None;
            };
            let max = Items.max_stack(item.id);
            match self.cursor {
                // o mesmo item de novo: soma um (até a pilha cheia); outro item na mão: joga fora
                Some(mut c) if c.id == item.id && c.damage == item.damage => {
                    if button == 0 {
                        c.count = (c.count + 1).min(max);
                    } else {
                        c.count -= 1;
                    }
                    self.cursor = (c.count > 0).then_some(c);
                }
                Some(_) => self.cursor = None,
                None => self.cursor = Some(ItemStack::new(item.id, if shift || button == 0 { max } else { 1 }, item.damage)),
            }
            if shift {
                // shift: direto para o primeiro espaço livre da barra
                if let (Some(c), Some(free)) = (self.cursor, (0..9).find(|i| inv.slots[*i].is_none())) {
                    inv.slots[free] = Some(c);
                    self.cursor = None;
                }
            }
            return None;
        }
        let i = slot - COLS * ROWS;
        if i == 9 || i == 10 {
            for _ in 0..3 {
                self.scroll(if i == 9 { 1 } else { -1 });
            }
            return None;
        }
        if i < 9 {
            if shift {
                inv.slots[i] = None;
            } else {
                std::mem::swap(&mut inv.slots[i], &mut self.cursor);
            }
        }
        None
    }

    fn close(&mut self) -> Vec<ItemStack> {
        self.cursor = None;
        Vec::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_item_in_the_list_has_an_icon_and_a_stack_size() {
        for it in all_items() {
            assert!(!matches!(crate::items::icon(it.id, it.damage), mcr_core::version::ItemIcon::None), "sem ícone: {} {}", it.id, it.damage);
            assert!(Items.max_stack(it.id) >= 1);
        }
        assert_eq!(Items.max_stack(2256), 1, "disco de música não empilha");
    }

    #[test]
    fn picks_a_full_stack_and_drops_it_on_the_hotbar() {
        let mut s = CreativeScreen::new();
        let mut inv = Inventory::default();
        assert!(s.items.len() > 150, "a lista tem blocos e itens: {}", s.items.len());
        s.click(0, 0, false, &mut inv);
        assert_eq!(s.cursor().map(|c| (c.id, c.count)), Some((4, 64)));
        s.click((COLS * ROWS) as i32 + 2, 0, false, &mut inv);
        assert_eq!(inv.slots[2].map(|c| c.id), Some(4));
        assert!(s.cursor().is_none());
        s.scroll(-1);
        assert_eq!(s.slots(&inv)[0].stack, Some(s.items[COLS]));
    }
}
