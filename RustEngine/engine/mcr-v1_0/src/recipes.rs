//! Receitas de criação do 1.0: porte de `sl` (CraftingManager), `aga` (com forma) e `bc` (sem forma). Os dados vêm do jogo
//! (`recipe_data.rs`, gerado pelo `RecipeOracle`); aqui só o casamento, na mesma ordem de busca.
use mcr_core::inventory::ItemStack;

use crate::{item_data::ITEM_MAX_DAMAGE, recipe_data::RECIPES};

/// Ingrediente `(id, dano)`: id 0 = célula vazia; dano -1 = qualquer.
pub type Cell = (i16, i16);
/// Resultado `(id, quantidade, dano)`.
pub type Output = (u16, u8, i16);

pub enum Recipe {
    /// `aga(largura, altura, células, resultado)`: casa em qualquer posição da grade e também espelhada.
    Shaped(u8, u8, &'static [Cell], Output),
    /// `bc(ingredientes, resultado)`: qualquer disposição.
    Shapeless(&'static [Cell], Output),
}

/// Uma grade de criação (2×2 do inventário ou 3×3 da mesa): `cells[x + y * width]`.
pub struct Grid<'a> {
    pub width: usize,
    pub cells: &'a [Option<ItemStack>],
}

impl Grid<'_> {
    /// `lm.b(x, y)`: fora da grade é vazio.
    fn at(&self, x: usize, y: usize) -> Option<&ItemStack> {
        if x < self.width && y < self.cells.len() / self.width { self.cells[x + y * self.width].as_ref() } else { None }
    }
}

fn shaped_at(grid: &Grid, w: usize, h: usize, cells: &[Cell], ox: usize, oy: usize, mirror: bool) -> bool {
    for gy in 0..3usize {
        for gx in 0..3usize {
            let (rx, ry) = (gx as isize - ox as isize, gy as isize - oy as isize);
            let want: Option<Cell> = if rx >= 0 && ry >= 0 && (rx as usize) < w && (ry as usize) < h {
                let i = if mirror { w - rx as usize - 1 + ry as usize * w } else { rx as usize + ry as usize * w };
                Some(cells[i]).filter(|c| c.0 != 0)
            } else {
                None
            };
            match (want, grid.at(gx, gy)) {
                (None, None) => {}
                (Some(w), Some(have)) => {
                    if w.0 as u16 != have.id || (w.1 != -1 && w.1 as i32 != have.damage) {
                        return false;
                    }
                }
                _ => return false,
            }
        }
    }
    true
}

fn matches(recipe: &Recipe, grid: &Grid) -> bool {
    match recipe {
        Recipe::Shaped(w, h, cells, _) => {
            let (w, h) = (*w as usize, *h as usize);
            for ox in 0..=3 - w {
                for oy in 0..=3 - h {
                    if shaped_at(grid, w, h, cells, ox, oy, true) || shaped_at(grid, w, h, cells, ox, oy, false) {
                        return true;
                    }
                }
            }
            false
        }
        Recipe::Shapeless(list, _) => {
            let mut left: Vec<Cell> = list.to_vec();
            for gy in 0..3 {
                for gx in 0..3 {
                    if let Some(have) = grid.at(gx, gy) {
                        let Some(pos) = left.iter().position(|w| w.0 as u16 == have.id && (w.1 == -1 || w.1 as i32 == have.damage)) else {
                            return false;
                        };
                        left.remove(pos);
                    }
                }
            }
            left.is_empty()
        }
    }
}

/// `sl.a(lm)`: o que a grade produz, ou `None`. Duas ferramentas iguais e gastas viram uma só (com 10% de bônus de durabilidade).
pub fn craft(grid: &Grid) -> Option<ItemStack> {
    let items: Vec<&ItemStack> = grid.cells.iter().flatten().collect();
    if items.len() == 2 && items[0].id == items[1].id && items[0].count == 1 && items[1].count == 1 {
        let max = ITEM_MAX_DAMAGE.get(items[0].id as usize).copied().unwrap_or(0) as i32;
        if max > 0 {
            let (a, b) = (max - items[0].damage, max - items[1].damage);
            let left = a + b + max * 10 / 100;
            return Some(ItemStack::new(items[0].id, 1, (max - left).max(0)));
        }
    }
    RECIPES.iter().find(|r| matches(r, grid)).map(|r| match r {
        Recipe::Shaped(_, _, _, o) | Recipe::Shapeless(_, o) => ItemStack::new(o.0, o.1 as i32, o.2 as i32),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn s(id: u16) -> Option<ItemStack> {
        Some(ItemStack::new(id, 1, 0))
    }

    #[test]
    fn log_becomes_four_planks_anywhere_in_the_2x2_grid() {
        for pos in 0..4 {
            let mut cells = vec![None; 4];
            cells[pos] = Some(ItemStack::new(17, 1, 0));
            assert_eq!(craft(&Grid { width: 2, cells: &cells }), Some(ItemStack::new(5, 4, 0)));
        }
    }

    #[test]
    fn planks_make_sticks_and_a_pickaxe_needs_the_3x3_shape() {
        let sticks = vec![s(5), None, s(5), None];
        assert_eq!(craft(&Grid { width: 2, cells: &sticks }), Some(ItemStack::new(280, 4, 0)));
        let pick = vec![s(5), s(5), s(5), None, s(280), None, None, s(280), None];
        assert_eq!(craft(&Grid { width: 3, cells: &pick }), Some(ItemStack::new(270, 1, 0))); // picareta de madeira
        let empty: Vec<Option<ItemStack>> = vec![None; 4];
        assert_eq!(craft(&Grid { width: 2, cells: &empty }), None);
    }
}
