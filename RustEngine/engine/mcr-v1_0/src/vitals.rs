//! Vida, fome, ar e dano do jogador: porte de `eq` (FoodStats), do tratamento de dano de `nq.a(pm,int)`/`vi.a(pm,int)`/`vi.b(pm,int)`,
//! do dano de queda (`nq.c(float)`), do afogamento (`nq.w()`) e do esgotamento de `vi`. Armadura, efeitos e fogo ainda não entram.

/// `pm`: as fontes de dano que o jogador sofre por enquanto.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Damage {
    /// `pm.h` queda
    Fall,
    /// `pm.e` afogamento
    Drown,
    /// `pm.c` lava
    Lava,
    /// `pm.f` fome
    Starve,
    /// `pm.i` fora do mundo
    OutOfWorld,
    /// `pm.j` genérico
    Generic,
}

impl Damage {
    /// `pm.e()`: esgotamento que sofrer o dano soma (as fontes marcadas com `h()` zeram).
    fn exhaustion(self) -> f32 {
        match self {
            Damage::Lava => 0.3,
            _ => 0.0,
        }
    }

    /// `pm.f()`: atravessa o modo criativo (só o vazio).
    fn bypasses_creative(self) -> bool {
        matches!(self, Damage::OutOfWorld)
    }
}

/// `eq`: nível de comida, saturação, esgotamento e o relógio de cura/fome.
#[derive(Clone, Debug)]
pub struct FoodStats {
    /// `a`
    pub level: i32,
    /// `b`
    pub saturation: f32,
    /// `c`
    pub exhaustion: f32,
    /// `d`
    timer: i32,
}

impl Default for FoodStats {
    fn default() -> Self {
        Self { level: 20, saturation: 5.0, exhaustion: 0.0, timer: 0 }
    }
}

impl FoodStats {
    /// `eq.a(int, float)`: comer.
    pub fn eat(&mut self, heal: i32, saturation_modifier: f32) {
        self.level = (heal + self.level).min(20);
        self.saturation = (self.saturation + heal as f32 * saturation_modifier * 2.0f32).min(self.level as f32);
    }

    /// `eq.a(float)`
    pub fn add_exhaustion(&mut self, e: f32) {
        self.exhaustion = (self.exhaustion + e).min(40.0f32);
    }

    /// `eq.c()`: pode comer (não está cheio).
    pub fn is_hungry(&self) -> bool {
        self.level < 20
    }

    /// `eq.a(vi)`: um tique. Devolve `Some(+1)` para curar, `Some(-1)` para dano de fome, `None` se nada acontece.
    fn tick(&mut self, health: i32, max_health: i32, difficulty: i32) -> Option<i32> {
        if self.exhaustion > 4.0 {
            self.exhaustion -= 4.0;
            if self.saturation > 0.0 {
                self.saturation = (self.saturation - 1.0).max(0.0);
            } else if difficulty > 0 {
                self.level = (self.level - 1).max(0);
            }
        }
        if self.level >= 18 && health > 0 && health < max_health {
            self.timer += 1;
            if self.timer >= 80 {
                self.timer = 0;
                return Some(1);
            }
        } else if self.level <= 0 {
            self.timer += 1;
            if self.timer >= 80 {
                self.timer = 0;
                if health > 10 || difficulty >= 3 || (health > 1 && difficulty >= 2) {
                    return Some(-1);
                }
            }
        } else {
            self.timer = 0;
        }
        None
    }
}

/// O estado vital do jogador (`nq`/`vi`).
#[derive(Clone, Debug)]
/// Sons pendentes (dano, queda), que o app toca e esvazia.
pub struct Vitals {
    /// `aM`
    pub health: i32,
    pub max_health: i32,
    /// `ac`: tempo de invulnerabilidade depois de um golpe
    hurt_resistant: i32,
    /// `bp`: o maior dano recebido nessa janela
    last_damage: i32,
    /// `Z`: ar (300 cheio; abaixo de -20 afoga)
    pub air: i32,
    pub food: FoodStats,
    /// dificuldade do mundo (`ry.v`): 0 pacífico … 3 difícil. Um mundo novo do jogo começa em 2 (normal).
    pub difficulty: i32,
    pub creative: bool,
    pub events: Vec<mcr_core::version::PlayerEvent>,
    /// Pontos de armadura (`vi.ao`, 0 a 20), o resto da divisão por 25 (`nq.aO`) e o desgaste a aplicar nas peças.
    pub armor: i32,
    /// `ia.aj`: tiques que o jogador ainda queima (160 no fogo, 300 na lava).
    pub burn: i32,
    pub hurt_time: i32,
    pub hurt_yaw: f32,
    armor_remainder: i32,
    pub armor_wear: i32,
}

impl Vitals {
    pub fn new(creative: bool) -> Self {
        Self { health: 20, max_health: 20, hurt_resistant: 0, last_damage: 0, air: 300, food: FoodStats::default(), difficulty: 2, creative, events: Vec::new(), armor: 0, burn: 0, hurt_time: 0, hurt_yaw: 0.0, armor_remainder: 0, armor_wear: 0 }
    }

    pub fn is_dead(&self) -> bool {
        self.health <= 0
    }

    /// `nq.a_(int)`: cura.
    pub fn heal(&mut self, n: i32) {
        if self.health > 0 {
            self.health = (self.health + n).min(self.max_health);
            self.hurt_resistant = 10; // `aq / 2`
        }
    }

    /// `vi.a(pm, int)` + `nq.a(pm, int)` + `vi.b(pm, int)`: aplica o dano com a janela de invulnerabilidade de 10 tiques.
    pub fn damage(&mut self, source: Damage, amount: i32) -> bool {
        if self.creative && !source.bypasses_creative() {
            return false;
        }
        if self.health <= 0 || amount == 0 {
            return false;
        }
        // (o dano de queda, afogamento etc. não escala com a dificuldade: só o de mobs, que ainda não existem)
        let mut hit = amount;
        if self.hurt_resistant > 10 {
            // ainda dentro da janela: só passa o excedente do golpe anterior
            if amount <= self.last_damage {
                return false;
            }
            hit = amount - self.last_damage;
            self.last_damage = amount;
        } else {
            self.last_damage = amount;
            self.hurt_resistant = 20;
        }
        // `nq.c(pm, int)`: a armadura corta o golpe (menos o de queda, afogamento, fome e do vazio): `(dano × (25 − pontos) + resto) / 25`
        if self.armor > 0 && matches!(source, Damage::Generic | Damage::Lava) {
            let x = hit * (25 - self.armor) + self.armor_remainder;
            self.armor_remainder = x % 25;
            self.armor_wear += (hit / 4).max(1);
            hit = x / 25;
        }
        self.food.add_exhaustion(source.exhaustion());
        self.hurt_time = 10;
        self.health -= hit;
        if source == Damage::Fall {
            self.events.push(if amount > 4 { mcr_core::version::PlayerEvent::FallBig } else { mcr_core::version::PlayerEvent::FallSmall });
        }
        self.events.push(mcr_core::version::PlayerEvent::Hurt);
        true
    }

    /// `nq.c(float)`: o pouso. Cai 3 blocos sem dano; depois, 1 de dano por bloco.
    pub fn land(&mut self, fall_distance: f32) {
        let n = (fall_distance - 3.0f32).ceil() as i32;
        if n > 0 {
            self.damage(Damage::Fall, n);
        }
    }

    /// `vi.g(float)`: esgotamento (não conta no modo criativo).
    pub fn exhaust(&mut self, e: f32) {
        if !self.creative {
            self.food.add_exhaustion(e);
        }
    }

    /// Um tique de jogo: ar, invulnerabilidade, fome e cura. `head_in_water` e `in_lava` vêm do mundo.
    pub fn tick(&mut self, head_in_water: bool, in_lava: bool, y: f64) {
        if self.health <= 0 {
            return;
        }
        // nq.w(): afogamento
        if head_in_water && !self.creative {
            self.air -= 1;
            if self.air == -20 {
                self.air = 0;
                self.damage(Damage::Drown, 2);
            }
        } else {
            self.air = 300;
        }
        if in_lava {
            self.damage(Damage::Lava, 4);
        }
        if y < -64.0 {
            self.damage(Damage::OutOfWorld, 4);
        }
        if self.hurt_resistant > 0 {
            self.hurt_resistant -= 1;
        }
        // vi.f(): FoodStats.a(vi)
        if !self.creative {
            match self.food.tick(self.health, self.max_health, self.difficulty) {
                Some(1) => self.heal(1),
                Some(_) => {
                    self.damage(Damage::Starve, 1);
                }
                None => {}
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn falling_three_blocks_is_free_and_each_extra_block_costs_one() {
        for (fall, hp) in [(3.0f32, 20), (3.2, 19), (5.0, 18), (10.5, 12), (25.0, 0)] {
            let mut v = Vitals::new(false);
            v.land(fall);
            assert_eq!(v.health.max(0), hp, "queda {fall}");
        }
    }

    #[test]
    fn invulnerability_window_only_lets_a_bigger_hit_through_by_the_difference() {
        let mut v = Vitals::new(false);
        assert!(v.damage(Damage::Generic, 4));
        assert_eq!(v.health, 16);
        assert!(!v.damage(Damage::Generic, 3)); // menor que o anterior, dentro da janela
        assert!(v.damage(Damage::Generic, 6)); // sobram 2
        assert_eq!(v.health, 14);
        for _ in 0..11 {
            v.tick(false, false, 70.0);
        }
        assert!(v.damage(Damage::Generic, 3)); // janela acabou
        assert_eq!(v.health, 11);
    }

    #[test]
    fn drowning_starts_after_320_ticks_and_hurts_two_hearts() {
        let mut v = Vitals::new(false);
        for _ in 0..320 {
            v.tick(true, false, 70.0);
        }
        assert_eq!(v.health, 18);
        v.tick(false, false, 70.0);
        assert_eq!(v.air, 300);
    }

    #[test]
    fn exhaustion_burns_saturation_then_food_and_regeneration_needs_18_food() {
        let mut v = Vitals::new(false);
        v.health = 10;
        v.food.saturation = 0.0;
        v.food.exhaustion = 4.5;
        v.tick(false, false, 70.0);
        assert_eq!(v.food.level, 19);
        for _ in 0..80 {
            v.tick(false, false, 70.0);
        }
        assert_eq!(v.health, 11); // curou 1 depois de 80 tiques
        v.food.level = 17;
        v.health = 10;
        for _ in 0..200 {
            v.tick(false, false, 70.0);
        }
        assert_eq!(v.health, 10); // com fome 17 não cura
    }

    #[test]
    fn eating_fills_food_and_saturation() {
        let mut f = FoodStats { level: 10, saturation: 0.0, exhaustion: 0.0, timer: 0 };
        f.eat(8, 0.8); // porco cozido
        assert_eq!(f.level, 18);
        assert!((f.saturation - 12.8f32.min(18.0)).abs() < 1e-4);
    }

    #[test]
    fn creative_takes_no_damage_except_the_void() {
        let mut v = Vitals::new(true);
        v.land(30.0);
        assert_eq!(v.health, 20);
        assert!(v.damage(Damage::OutOfWorld, 4));
    }
}
