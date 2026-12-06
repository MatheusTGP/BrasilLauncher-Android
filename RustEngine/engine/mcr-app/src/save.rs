//! O jogo salvo: `level.dat` (semente, hora, jogador, inventário, ponto de nascimento) em texto simples, na pasta do mundo.
//! Os chunks vão para `world/chunks/` (veja `mcr_v1_0::persist`).
use std::{fs, path::PathBuf};

use mcr_core::{inventory::ItemStack, version::PlayerState};

pub struct Save {
    pub seed: i64,
    pub time: i64,
    pub cloud_ticks: f32,
    pub player: PlayerState,
    pub yaw: f32,
    pub pitch: f32,
    pub selected: usize,
    pub slots: [Option<ItemStack>; 36],
    pub armor: [Option<ItemStack>; 4],
    pub spawn: [f64; 3],
    /// Experiência total.
    pub xp: i32,
}

impl Save {
    /// A pasta dos dados: `MCRUST_DIR` ou `mcrust-data`.
    pub fn base() -> PathBuf {
        std::env::var("MCRUST_DIR").ok().filter(|v| !v.is_empty()).map(PathBuf::from).unwrap_or_else(|| PathBuf::from("mcrust-data"))
    }

    /// `MCRUST_NO_SAVE` desliga o salvamento.
    pub fn no_save() -> bool {
        std::env::var("MCRUST_NO_SAVE").is_ok_and(|v| !v.is_empty() && v != "0")
    }

    /// A pasta do mundo antigo (antes de haver lista de mundos).
    pub fn dir() -> Option<PathBuf> {
        (!Self::no_save()).then(|| Self::base().join("world"))
    }

    fn stack_text(s: &Option<ItemStack>) -> String {
        s.map_or("-".into(), |s| format!("{}:{}:{}", s.id, s.count, s.damage))
    }

    fn parse_stack(t: &str) -> Option<ItemStack> {
        let p: Vec<i32> = t.split(':').filter_map(|v| v.parse().ok()).collect();
        (p.len() == 3 && p[1] > 0).then(|| ItemStack::new(p[0] as u16, p[1], p[2]))
    }

    pub fn write(&self, dir: &PathBuf) {
        let _ = fs::create_dir_all(dir);
        let p = &self.player;
        let mut t = String::new();
        let mut line = |k: &str, v: String| {
            t.push_str(k);
            t.push(' ');
            t.push_str(&v);
            t.push('\n');
        };
        line("seed", self.seed.to_string());
        line("time", self.time.to_string());
        line("clouds", self.cloud_ticks.to_string());
        line("feet", format!("{} {} {}", p.feet[0], p.feet[1], p.feet[2]));
        line("look", format!("{} {}", self.yaw, self.pitch));
        line("health", p.health.to_string());
        line("food", format!("{} {} {}", p.food, p.saturation, p.exhaustion));
        line("air", p.air.to_string());
        line("selected", self.selected.to_string());
        line("spawn", format!("{} {} {}", self.spawn[0], self.spawn[1], self.spawn[2]));
        line("slots", self.slots.iter().map(Self::stack_text).collect::<Vec<_>>().join(" "));
        line("xp", self.xp.to_string());
        line("armor", self.armor.iter().map(Self::stack_text).collect::<Vec<_>>().join(" "));
        // grava num temporário e troca, para uma queda no meio não perder o jogo
        let tmp = dir.join("level.tmp");
        if fs::write(&tmp, t).is_ok() {
            let _ = fs::rename(&tmp, dir.join("level.dat"));
        }
    }

    pub fn load(dir: &PathBuf) -> Option<Self> {
        let text = fs::read_to_string(dir.join("level.dat")).ok()?;
        let mut s = Save {
            seed: 0,
            time: 0,
            cloud_ticks: 0.0,
            player: PlayerState { health: 20, food: 20, saturation: 5.0, exhaustion: 0.0, air: 300, ..Default::default() },
            yaw: 0.0,
            pitch: -0.3,
            selected: 0,
            slots: [None; 36],
            armor: [None; 4],
            spawn: [8.5, 100.0, 8.5],
            xp: 0,
        };
        let mut has_feet = false;
        for l in text.lines() {
            let Some((k, v)) = l.split_once(' ') else { continue };
            let nums: Vec<f64> = v.split_whitespace().filter_map(|x| x.parse().ok()).collect();
            match k {
                "seed" => s.seed = v.trim().parse().ok()?,
                "time" => s.time = v.trim().parse().unwrap_or(0),
                "clouds" => s.cloud_ticks = v.trim().parse().unwrap_or(0.0),
                "feet" if nums.len() == 3 => {
                    s.player.feet = [nums[0], nums[1], nums[2]];
                    has_feet = true;
                }
                "look" if nums.len() == 2 => {
                    s.yaw = nums[0] as f32;
                    s.pitch = nums[1] as f32;
                }
                "health" => s.player.health = v.trim().parse().unwrap_or(20),
                "food" if nums.len() == 3 => {
                    s.player.food = nums[0] as i32;
                    s.player.saturation = nums[1] as f32;
                    s.player.exhaustion = nums[2] as f32;
                }
                "air" => s.player.air = v.trim().parse().unwrap_or(300),
                "selected" => s.selected = v.trim().parse::<usize>().unwrap_or(0).min(8),
                "spawn" if nums.len() == 3 => s.spawn = [nums[0], nums[1], nums[2]],
                "slots" => {
                    for (i, t) in v.split_whitespace().take(36).enumerate() {
                        s.slots[i] = Self::parse_stack(t);
                    }
                }
                "xp" => s.xp = v.trim().parse().unwrap_or(0),
                "armor" => {
                    for (i, t) in v.split_whitespace().take(4).enumerate() {
                        s.armor[i] = Self::parse_stack(t);
                    }
                }
                _ => {}
            }
        }
        has_feet.then_some(s)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn level_dat_round_trips() {
        let dir = std::env::temp_dir().join(format!("mcr-level-test-{}", std::process::id()));
        let mut s = Save {
            seed: -4172144997902289642,
            time: 123456,
            cloud_ticks: 77.5,
            player: PlayerState { feet: [12.5, 70.0, -3.25], health: 14, food: 17, saturation: 2.5, exhaustion: 1.25, air: 250 },
            yaw: 1.5,
            pitch: -0.2,
            selected: 3,
            slots: [None; 36],
            armor: [None; 4],
            spawn: [8.5, 66.0, 8.5],
            xp: 42,
        };
        s.slots[0] = Some(ItemStack::new(257, 1, 12));
        s.slots[10] = Some(ItemStack::new(3, 64, 0));
        s.armor[3] = Some(ItemStack::new(310, 1, 4));
        s.write(&dir);
        let l = Save::load(&dir).expect("lê");
        assert_eq!((l.seed, l.time, l.selected), (s.seed, s.time, 3));
        assert_eq!(l.xp, 42);
        assert_eq!(l.player.feet, s.player.feet);
        assert_eq!((l.player.health, l.player.food, l.player.air), (14, 17, 250));
        assert_eq!(l.slots[0], s.slots[0]);
        assert_eq!(l.slots[10], s.slots[10]);
        assert_eq!(l.armor[3], s.armor[3]);
        assert_eq!(l.spawn, s.spawn);
        let _ = fs::remove_dir_all(&dir);
    }
}
