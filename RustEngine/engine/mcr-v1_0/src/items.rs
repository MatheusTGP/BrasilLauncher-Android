//! Itens do 1.0: regras de pilha, ícones e o que cada bloco solta ao quebrar. As tabelas (`item_data.rs`) saem do jogo original;
//! só os blocos de sorteio variável (`item_data::DROP_ID == -2`) têm código à mão, portado das classes originais.
use mcr_core::{
    inventory::{ItemRules, ItemStack},
    jrandom::JavaRandom,
    version::{ItemIcon, Sheet},
};

use crate::{
    block_data::{HARDNESS, HAND_HARVEST, RENDER_TYPE},
    meta_data::{DROP_DAMAGE, PLACE_META, TEX_META},
    interact::ToolVs,
    item_data::{DROP_COUNT, DROP_ID, ITEM_EXISTS, ITEM_HAS_SUBTYPES, ITEM_ICON, ITEM_ICON_BY_DAMAGE, ITEM_MAX_STACK, ITEM_BREAK_DAMAGE, ITEM_MAX_DAMAGE, TOOL_HARVEST, TOOL_STRENGTH},
};

pub struct Items;

/// A posição do item nas tabelas geradas: os discos de música (ids 2256 a 2267) ficam nas posições 500 a 511.
pub fn slot(id: u16) -> usize {
    if id >= 2256 { id as usize - 1756 } else { id as usize }
}

impl ItemRules for Items {
    /// `acy.e()`
    fn max_stack(&self, id: u16) -> i32 {
        match ITEM_MAX_STACK.get(slot(id)) {
            Some(&n) if n > 0 => n as i32,
            _ => 64,
        }
    }

    /// `acy.f()`
    fn has_subtypes(&self, id: u16) -> bool {
        ITEM_HAS_SUBTYPES.get(slot(id)).copied().unwrap_or(false)
    }
}

/// `acr.a(int)`: tipos de desenho de bloco que o inventário mostra como cubo.
fn draws_as_cube(render_type: u8) -> bool {
    matches!(render_type, 0 | 10 | 11 | 13 | 16 | 21 | 22 | 27)
}

/// `iw.a(abe, zh, int id, int damage, int icon, x, y)`: cubo para blocos de desenho cúbico; senão um quadrado 16×16 da folha.
pub fn icon(id: u16, damage: i32) -> ItemIcon {
    let meta = (damage & 15) as u8;
    let i = slot(id);
    if i >= ITEM_EXISTS.len() || !ITEM_EXISTS[i] {
        return ItemIcon::None;
    }
    if i < 256 && draws_as_cube(RENDER_TYPE[i]) {
        return ItemIcon::Cube { block: id, meta };
    }
    let mut index = ITEM_ICON[i];
    // blocos planos (muda, flores...): a textura muda com o dano (`yy.a(face, meta)`)
    if i < 256 {
        if let Some((_, t)) = TEX_META.iter().find(|(b, _)| *b as u16 == id) {
            index = t[2][meta as usize] as u16;
        }
    }
    if let Some((_, by_damage)) = ITEM_ICON_BY_DAMAGE.iter().find(|(item, _)| *item == id) {
        index = by_damage[(damage.clamp(0, 15)) as usize];
    }
    ItemIcon::Flat { sheet: if i < 256 { Sheet::Terrain } else { Sheet::Items }, index }
}

/// `yy.a(ry, x, y, z, meta, chance, fortune)` para a mão nua e sorte 0: primeiro a quantidade (`yy.a(Random)`), depois, para cada
/// unidade, um `nextFloat` (a chance é 1) e o id (`yy.a(meta, Random, fortune)`). As unidades iguais viram uma pilha só, já que
/// o app ainda não tem itens soltos no chão (o jogo original solta uma entidade por unidade).
///
/// Blocos que a mão não colhe (pedra, minérios...) não soltam nada (`yy.a(ry, ...)` nem é chamado: `ahv`/`dm.b`).
pub fn break_drop(block: u8, meta: u8, held: Option<&ItemStack>, rng: &mut JavaRandom) -> Option<ItemStack> {
    let b = block as usize;
    if !(HAND_HARVEST[b] || tool_vs(held, block).harvests) {
        return None;
    }
    drop_units(block, meta, rng, false)
}

/// `yy.b(ry, x, y, z, meta, 0)` sem a conferência de ferramenta (o mundo quebrando o bloco: água, falta de apoio). Com
/// `spawn`, gasta também os 3 `nextFloat` da posição de cada item solto (`yy.a(ry, x, y, z, dk)`), como o `ry.w` do original.
pub fn drop_units(block: u8, meta: u8, rng: &mut JavaRandom, spawn: bool) -> Option<ItemStack> {
    let b = block as usize;
    // quantidade (yy.a(Random) e as redefinições)
    let quantity = match block {
        18 => i32::from(rng.next_int_bound(20) == 0),                        // folhas: 1/20
        21 => 4 + rng.next_int_bound(5),                                      // lápis-lazúli
        73 | 74 => 4 + rng.next_int_bound(2),                                 // minério de redstone
        89 => 2 + rng.next_int_bound(3),                                      // glowstone
        99 | 100 => (rng.next_int_bound(10) - 7).max(0),                      // cogumelo gigante
        103 => 3 + rng.next_int_bound(5),                                     // melancia
        // cascalho e grama alta: `yy.a(Random)` padrão (1); a tabela só guarda a quantidade dos blocos de id fixo
        _ if DROP_ID[b] == -2 => 1,
        _ => i32::from(DROP_COUNT[b]),
    };
    let mut stack: Option<ItemStack> = None;
    for _ in 0..quantity {
        if rng.next_float() > 1.0 {
            continue;
        }
        // id (yy.a(meta, Random, fortune)) e dano (yy.a(meta)); sem metadado no mundo do app, meta = 0
        // dano do item solto: `yy.a(meta)` (lã e madeira soltam a própria cor/tipo)
        let by_meta = DROP_DAMAGE.iter().find(|(b, _)| *b == block).map_or(0, |(_, t)| t[(meta & 15) as usize] as i32);
        let (id, damage): (i32, i32) = match block {
            13 => (if rng.next_int_bound(10) == 0 { 318 } else { 13 }, 0),   // cascalho: 1/10 pederneira
            18 => (6, 0),                                                      // folhas: muda
            21 => (351, 4),                                                    // lápis: corante azul
            31 => (if rng.next_int_bound(8) == 0 { 295 } else { -1 }, 0),     // grama alta: 1/8 sementes
            73 | 74 => (331, 0),
            89 => (348, 0),
            99 => (39, 0),
            100 => (40, 0),
            103 => (360, 0),
            _ => (i32::from(DROP_ID[b]), by_meta),
        };
        if id <= 0 {
            continue;
        }
        if spawn {
            for _ in 0..3 {
                rng.next_float();
            }
        }
        match stack.as_mut() {
            Some(s) if s.id as i32 == id => s.count += 1,
            _ => stack = Some(ItemStack::new(id as u16, 1, damage)),
        }
    }
    stack
}

/// O metadado ao colocar o item de dano `damage` (`acy.b(int)` do ItemBlock): madeira, lã, folhas, degraus...
pub fn place_meta(item: &ItemStack, face: u8, yaw_deg: f32) -> u8 {
    let by_item = PLACE_META.iter().find(|(b, _)| *b as u16 == item.id).map_or(0, |(_, t)| t[(item.damage & 15) as usize]);
    // `yy.d(ry, x, y, z, face)` / `onBlockPlacedBy`: orientação pela face clicada ou por para onde o jogador olha
    let facing = ((yaw_deg * 4.0f32 / 360.0f32 + 0.5f32).floor() as i32 & 3) as u8;
    match item.id {
        // tochas (comum, redstone apagada e acesa): 5 em pé, 1..4 na parede
        50 | 75 | 76 | 69 | 77 => match face {
            2 => 4,
            3 => 3,
            4 => 2,
            5 => 1,
            _ => 5,
        },
        // placa (`ahf`): em pé gira em 16 passos pelo olhar; na parede vale a face clicada
        63 | 68 | 323 => {
            if face == 1 {
                (((yaw_deg + 180.0) * 16.0 / 360.0 + 0.5).floor() as i32 & 15) as u8
            } else {
                face
            }
        }
        // escada de mão: a parede é o bloco clicado
        65 => match face {
            2..=5 => face,
            _ => 2,
        },
        // degraus
        53 | 67 | 108 | 109 | 114 => [2, 1, 3, 0][facing as usize],
        // fornalha, dispenser, abóbora: a frente olha para o jogador
        23 | 61 | 62 | 86 | 91 | 33 | 29 => [2, 5, 3, 4][facing as usize],
        // repetidor: a seta aponta para longe do jogador
        93 | 94 => (facing + 2) % 4,
        _ => by_item,
    }
}

/// `uw` (ItemBlock): o item de id < 256 coloca o bloco de mesmo id.
pub fn placed_block(item: &ItemStack) -> Option<u16> {
    // baldes de água e de lava (`yy.F`/`yy.H` correndo, fonte): o item coloca o líquido
    match item.id {
        326 => return Some(8),
        327 => return Some(10),
        // pedra e aço (`ex`): acende o fogo no bloco ao lado
        259 => return Some(51),
        331 => return Some(55),
        323 => return Some(63),
        356 => return Some(93),
        _ => {}
    }
    (item.id < 256 && ITEM_EXISTS[item.id as usize]).then_some(item.id)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dirt_drops_itself_and_stone_by_hand_drops_nothing() {
        let mut r = JavaRandom::new(1);
        assert_eq!(break_drop(3, 0, None, &mut r), Some(ItemStack::new(3, 1, 0)));
        assert_eq!(break_drop(1, 0, None, &mut r), None); // pedra: a mão não colhe
        assert_eq!(break_drop(2, 0, None, &mut r), Some(ItemStack::new(3, 1, 0))); // grama solta terra
    }

    #[test]
    fn gravel_gives_flint_about_a_tenth_of_the_time() {
        let mut r = JavaRandom::new(7);
        let flint = (0..2000).filter(|_| break_drop(13, 0, None, &mut r).map(|s| s.id) == Some(318)).count();
        assert!((140..260).contains(&flint), "flint = {flint}");
    }

    #[test]
    fn pickaxe_harvests_stone_and_wears_out() {
        let pick = ItemStack::new(257, 1, 0); // picareta de ferro
        let mut r = JavaRandom::new(1);
        assert_eq!(break_drop(1, 0, None, &mut r), None);
        assert_eq!(break_drop(1, 0, Some(&pick), &mut r), Some(ItemStack::new(4, 1, 0))); // pedra solta pedregulho
        assert!(tool_vs(Some(&pick), 1).strength > 1.0);
        let mut worn = pick;
        assert!(!wear_tool(&mut worn, 1));
        assert_eq!(worn.damage, 1);
        worn.damage = ITEM_MAX_DAMAGE[257] as i32;
        assert!(wear_tool(&mut worn, 1)); // passou da durabilidade: quebrou
    }

    #[test]
    fn blocks_are_cubes_and_materials_are_flat() {
        assert_eq!(icon(1, 0), ItemIcon::Cube { block: 1, meta: 0 });
        assert!(matches!(icon(280, 0), ItemIcon::Flat { sheet: Sheet::Items, .. }));
        assert!(matches!(icon(6, 0), ItemIcon::Flat { sheet: Sheet::Terrain, .. })); // muda: desenho cruzado
        assert_ne!(icon(351, 0), icon(351, 4));
    }
}

/// `acy.a(dk, yy)` (força) e `acy.a(yy)` (colhe) da ferramenta na mão contra o bloco; sem ferramenta, a mão nua.
pub fn tool_vs(held: Option<&ItemStack>, block: u8) -> ToolVs {
    let Some(item) = held else { return crate::interact::BARE_HAND };
    let strength = TOOL_STRENGTH
        .iter()
        .find(|(id, _)| *id == item.id)
        .and_then(|(_, list)| list.iter().find(|(b, _)| *b == block))
        .map_or(1.0, |(_, s)| *s);
    let harvests = TOOL_HARVEST.iter().find(|(id, _)| *id == item.id).is_some_and(|(_, list)| list.contains(&block));
    ToolVs { strength, harvests }
}

/// `dm` depois de quebrar: a ferramenta se desgasta (`acy.a(dk, id, x, y, z, nq)` → `dk.a(n, nq)`), só se o bloco tem dureza.
/// Devolve `true` se a ferramenta quebrou (a pilha some).
pub fn wear_tool(stack: &mut ItemStack, block: u8) -> bool {
    let id = stack.id as usize;
    let max = ITEM_MAX_DAMAGE.get(id).copied().unwrap_or(0) as i32;
    let mut wear = ITEM_BREAK_DAMAGE.get(id).copied().unwrap_or(0) as i32;
    if max <= 0 || wear == 0 || HARDNESS[block as usize] <= 0.0 {
        return false;
    }
    // tesoura (`abo`): só desgasta nos blocos que ela colhe; a oráculo mediu o desgaste com folhas
    if stack.id == 359 && !matches!(block, 18 | 30 | 31 | 106) {
        wear = 0;
    }
    stack.damage += wear;
    if stack.damage > max {
        stack.count -= 1;
        return true;
    }
    false
}

/// `ia`/`ow` (enxada): numa face de cima de grama ou terra com ar em cima, vira terra arada e a enxada desgasta 1.
/// `ail` (semente): na face de cima da terra arada, planta o trigo (`yy.az`, estágio 0) e gasta uma semente.
pub fn item_use(item: &ItemStack, target: u16, face: u8, above: u16) -> Option<mcr_core::version::ItemUse> {
    use mcr_core::version::ItemUse;
    if face != 1 {
        return None;
    }
    match item.id {
        290..=294 if above == 0 && matches!(target, 2 | 3) => Some(ItemUse { dy: 0, block: 60, meta: 0, consume: false, wear: true }),
        295 if target == 60 && above == 0 => Some(ItemUse { dy: 1, block: 59, meta: 0, consume: true, wear: false }),
        _ => None,
    }
}
