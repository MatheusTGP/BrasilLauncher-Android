//! Inventário do jogador: porte fiel de `x` (InventoryPlayer) e `dk` (ItemStack) do 1.0. 36 espaços; os 9 primeiros são a barra.
//! As regras de pilha (tamanho máximo, subtipos) vêm da versão do jogo ([`ItemRules`]).

/// Uma pilha de itens (`dk`): `id` do item (< 256 é bloco), quantidade e dano/subtipo.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ItemStack {
    pub id: u16,
    pub count: i32,
    pub damage: i32,
}

impl ItemStack {
    pub fn new(id: u16, count: i32, damage: i32) -> Self {
        Self { id, count, damage }
    }
}

/// O que o inventário precisa saber dos itens da versão.
pub trait ItemRules {
    /// `acy.e()`: tamanho máximo da pilha.
    fn max_stack(&self, id: u16) -> i32;
    /// `acy.f()`: o item tem subtipos (a lã de cada cor...): só junta pilhas com o mesmo dano.
    fn has_subtypes(&self, id: u16) -> bool;
}

/// `x`: 36 espaços de inventário e o espaço selecionado da barra.
#[derive(Clone, Debug)]
pub struct Inventory {
    pub slots: [Option<ItemStack>; 36],
    /// `x.b`: armadura, 0 = botas … 3 = capacete.
    pub armor: [Option<ItemStack>; 4],
    /// `x.c`: 0..8
    pub selected: usize,
}

/// `x.e()`: nenhuma pilha passa de 64 no inventário.
const INVENTORY_LIMIT: i32 = 64;

impl Default for Inventory {
    fn default() -> Self {
        Self { slots: [None; 36], armor: [None; 4], selected: 0 }
    }
}

impl Inventory {
    /// `x.a()`: a pilha na mão.
    pub fn held(&self) -> Option<&ItemStack> {
        if self.selected < 9 { self.slots[self.selected].as_ref() } else { None }
    }

    /// `x.a(int)`: gira o espaço selecionado com a roda do mouse.
    pub fn scroll(&mut self, delta: i32) {
        let d = delta.signum();
        self.selected = (self.selected as i32 - d).rem_euclid(9) as usize;
    }

    /// `x.l()`: o primeiro espaço vazio.
    fn first_empty(&self) -> Option<usize> {
        self.slots.iter().position(|s| s.is_none())
    }

    /// `x.d(dk)`: um espaço com a mesma coisa e lugar sobrando.
    fn find_stackable(&self, item: &ItemStack, rules: &dyn ItemRules) -> Option<usize> {
        self.slots.iter().position(|s| match s {
            Some(s) => {
                s.id == item.id
                    && rules.max_stack(s.id) > 1
                    && s.count < rules.max_stack(s.id)
                    && s.count < INVENTORY_LIMIT
                    && (!rules.has_subtypes(s.id) || s.damage == item.damage)
            }
            None => false,
        })
    }

    /// `x.e(dk)`: guarda o máximo possível; devolve quantos sobraram.
    fn store(&mut self, item: &ItemStack, rules: &dyn ItemRules) -> i32 {
        let mut left = item.count;
        if rules.max_stack(item.id) == 1 {
            let Some(slot) = self.first_empty() else { return left };
            self.slots[slot] = Some(*item);
            return 0;
        }
        let slot = self.find_stackable(item, rules).or_else(|| self.first_empty());
        let Some(slot) = slot else { return left };
        if self.slots[slot].is_none() {
            self.slots[slot] = Some(ItemStack::new(item.id, 0, item.damage));
        }
        let cur = self.slots[slot].as_mut().unwrap();
        let mut moved = left;
        moved = moved.min(rules.max_stack(cur.id) - cur.count);
        moved = moved.min(INVENTORY_LIMIT - cur.count);
        if moved == 0 {
            return left;
        }
        left -= moved;
        cur.count += moved;
        left
    }

    /// `x.a(dk)`: guarda a pilha inteira que der; `item.count` fica com o que não coube. Devolve se guardou algo.
    pub fn add(&mut self, item: &mut ItemStack, rules: &dyn ItemRules) -> bool {
        if rules.max_stack(item.id) == 1 {
            // itens que não empilham (ferramentas...): o primeiro espaço vazio
            return match self.first_empty() {
                Some(slot) => {
                    self.slots[slot] = Some(*item);
                    item.count = 0;
                    true
                }
                None => false,
            };
        }
        loop {
            let before = item.count;
            item.count = self.store(item, rules);
            if !(item.count > 0 && item.count < before) {
                return item.count < before;
            }
        }
    }

    /// Gasta uma unidade da pilha na mão (colocar um bloco). Devolve o item gasto.
    pub fn take_one_held(&mut self) -> Option<ItemStack> {
        let s = self.slots.get_mut(self.selected)?;
        let stack = s.as_mut()?;
        let taken = ItemStack::new(stack.id, 1, stack.damage);
        stack.count -= 1;
        if stack.count <= 0 {
            *s = None;
        }
        Some(taken)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Rules;
    impl ItemRules for Rules {
        fn max_stack(&self, id: u16) -> i32 {
            if id == 257 { 1 } else { 64 }
        }
        fn has_subtypes(&self, id: u16) -> bool {
            id == 35
        }
    }

    #[test]
    fn stacks_fill_then_overflow_into_next_slot() {
        let mut inv = Inventory::default();
        let mut s = ItemStack::new(3, 70, 0);
        assert!(inv.add(&mut s, &Rules));
        assert_eq!(s.count, 0);
        assert_eq!(inv.slots[0], Some(ItemStack::new(3, 64, 0)));
        assert_eq!(inv.slots[1], Some(ItemStack::new(3, 6, 0)));
    }

    #[test]
    fn subtypes_do_not_merge_and_tools_take_a_slot_each() {
        let mut inv = Inventory::default();
        inv.add(&mut ItemStack::new(35, 1, 0), &Rules);
        inv.add(&mut ItemStack::new(35, 1, 5), &Rules);
        inv.add(&mut ItemStack::new(257, 1, 0), &Rules);
        assert_eq!(inv.slots[0].unwrap().damage, 0);
        assert_eq!(inv.slots[1].unwrap().damage, 5);
        assert_eq!(inv.slots[2].unwrap().id, 257);
    }

    #[test]
    fn taking_the_last_one_empties_the_slot() {
        let mut inv = Inventory::default();
        inv.add(&mut ItemStack::new(3, 1, 0), &Rules);
        assert!(inv.take_one_held().is_some());
        assert!(inv.held().is_none());
    }
}
