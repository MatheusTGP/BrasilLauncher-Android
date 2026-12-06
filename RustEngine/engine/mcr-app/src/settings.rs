//! Opções do jogo (`ki` do 1.0): as mesmas opções, os mesmos nomes no arquivo `options.txt` (`chave:valor`), e as teclas.
use std::{fs, path::PathBuf};

use winit::keyboard::KeyCode;

/// Os 13 comandos do 1.0, na ordem da tela de controles (`ki.A`).
pub const KEY_NAMES: [&str; 13] = [
    "Attack/Destroy",
    "Use Item/Place Block",
    "Walk Forwards",
    "Strafe Left",
    "Walk Backwards",
    "Strafe Right",
    "Jump",
    "Sneak",
    "Drop Item",
    "Open Inventory",
    "Chat",
    "List Players",
    "Pick Block",
];

/// Índices em [`Settings::keys`].
pub mod key {
    pub const ATTACK: usize = 0;
    pub const USE: usize = 1;
    pub const FORWARD: usize = 2;
    pub const LEFT: usize = 3;
    pub const BACK: usize = 4;
    pub const RIGHT: usize = 5;
    pub const JUMP: usize = 6;
    pub const SNEAK: usize = 7;
    pub const DROP: usize = 8;
    pub const INVENTORY: usize = 9;
    pub const CHAT: usize = 10;
    pub const PLAYER_LIST: usize = 11;
    pub const PICK: usize = 12;
}

#[derive(Clone, Debug)]
pub struct Settings {
    /// `music`, `sound`: volumes 0..1
    pub music: f32,
    pub sound: f32,
    /// `mouseSensitivity`: 0..1 (0,5 = 100%)
    pub sensitivity: f32,
    /// `fov`: 0..1 → 70° a 110°
    pub fov: f32,
    /// `gamma`: o brilho, 0..1
    pub gamma: f32,
    pub invert_y: bool,
    /// `viewDistance`: 0 longe (256 blocos), 1 normal (128), 2 curta (64), 3 minúscula (32)
    pub view_distance: i32,
    /// `guiScale`: 0 automático, 1 pequeno, 2 normal, 3 grande
    pub gui_scale: i32,
    /// `particles`: 0 todas, 1 reduzidas, 2 mínimas
    pub particles: i32,
    /// `bobView`
    pub bob_view: bool,
    pub anaglyph: bool,
    pub advanced_gl: bool,
    /// `fpsLimit`: 0 máximo, 1 equilibrado (120), 2 economia (40)
    pub fps_limit: i32,
    /// `difficulty`: 0 pacífico … 3 difícil
    pub difficulty: i32,
    /// `fancyGraphics`
    pub fancy: bool,
    /// `ao`: luz suave
    pub smooth_lighting: bool,
    pub clouds: bool,
    /// Teclas dos comandos de teclado; `None` onde o comando é do mouse.
    pub keys: [Option<KeyCode>; 13],
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            music: 1.0,
            sound: 1.0,
            sensitivity: 0.5,
            fov: 0.0,
            gamma: 0.0,
            invert_y: false,
            view_distance: 1,
            gui_scale: 0,
            particles: 0,
            bob_view: true,
            anaglyph: false,
            advanced_gl: false,
            fps_limit: 1,
            difficulty: 2,
            fancy: true,
            smooth_lighting: true,
            clouds: true,
            keys: [
                None, // ataque: botão esquerdo
                None, // usar: botão direito
                Some(KeyCode::KeyW),
                Some(KeyCode::KeyA),
                Some(KeyCode::KeyS),
                Some(KeyCode::KeyD),
                Some(KeyCode::Space),
                Some(KeyCode::ShiftLeft),
                Some(KeyCode::KeyQ),
                Some(KeyCode::KeyE),
                Some(KeyCode::KeyT),
                Some(KeyCode::Tab),
                None, // pegar bloco: botão do meio
            ],
        }
    }
}

/// Os nomes das teclas no arquivo: o `Debug` do `KeyCode` ("KeyW", "Space"...).
fn key_name(k: KeyCode) -> String {
    format!("{k:?}")
}

/// Teclas que o jogo deixa escolher (letras, números, setas, espaço, shift, controle, tab, F1–F12...).
fn key_from_name(name: &str) -> Option<KeyCode> {
    use KeyCode::*;
    const ALL: &[KeyCode] = &[
        KeyA, KeyB, KeyC, KeyD, KeyE, KeyF, KeyG, KeyH, KeyI, KeyJ, KeyK, KeyL, KeyM, KeyN, KeyO, KeyP, KeyQ, KeyR, KeyS, KeyT, KeyU, KeyV, KeyW, KeyX, KeyY, KeyZ, Digit0, Digit1,
        Digit2, Digit3, Digit4, Digit5, Digit6, Digit7, Digit8, Digit9, Space, Tab, ShiftLeft, ShiftRight, ControlLeft, ControlRight, AltLeft, AltRight, ArrowUp, ArrowDown, ArrowLeft,
        ArrowRight, Enter, Backspace, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12, Comma, Period, Slash, Semicolon, Quote, Backquote, BracketLeft, BracketRight, Backslash,
        Minus, Equal, CapsLock, Insert, Delete, Home, End, PageUp, PageDown,
    ];
    ALL.iter().copied().find(|k| key_name(*k) == name)
}

/// Nome curto de uma tecla na tela de controles (`Keyboard.getKeyName` do LWJGL: "W", "SPACE", "LSHIFT"...).
pub fn key_label(k: KeyCode) -> String {
    use KeyCode::*;
    let s = match k {
        Space => "SPACE".to_string(),
        ShiftLeft => "LSHIFT".to_string(),
        ShiftRight => "RSHIFT".to_string(),
        ControlLeft => "LCONTROL".to_string(),
        ControlRight => "RCONTROL".to_string(),
        AltLeft => "LMENU".to_string(),
        AltRight => "RMENU".to_string(),
        ArrowUp => "UP".to_string(),
        ArrowDown => "DOWN".to_string(),
        ArrowLeft => "LEFT".to_string(),
        ArrowRight => "RIGHT".to_string(),
        Enter => "RETURN".to_string(),
        Backspace => "BACK".to_string(),
        Tab => "TAB".to_string(),
        other => {
            let n = key_name(other);
            n.strip_prefix("Key").or_else(|| n.strip_prefix("Digit")).map(str::to_string).unwrap_or(n.to_uppercase())
        }
    };
    s
}

impl Settings {
    /// Onde fica o `options.txt`: `MCRUST_DIR` (no Android, a pasta do app) ou `./mcrust-data`.
    fn path() -> PathBuf {
        let dir = std::env::var("MCRUST_DIR").ok().filter(|v| !v.is_empty()).map(PathBuf::from).unwrap_or_else(|| PathBuf::from("mcrust-data"));
        dir.join("options.txt")
    }

    /// `ki.a()`: lê o arquivo; o que faltar fica no padrão.
    pub fn load() -> Self {
        let mut s = Self::default();
        let Ok(text) = fs::read_to_string(Self::path()) else { return s };
        for line in text.lines() {
            let Some((k, v)) = line.split_once(':') else { continue };
            let f = || v.trim().parse::<f32>().ok().map(|x| x.clamp(0.0, 1.0));
            let i = || v.trim().parse::<i32>().ok();
            let b = || v.trim() == "true";
            match k {
                "music" => s.music = f().unwrap_or(s.music),
                "sound" => s.sound = f().unwrap_or(s.sound),
                "mouseSensitivity" => s.sensitivity = f().unwrap_or(s.sensitivity),
                "fov" => s.fov = f().unwrap_or(s.fov),
                "gamma" => s.gamma = f().unwrap_or(s.gamma),
                "invertYMouse" => s.invert_y = b(),
                "viewDistance" => s.view_distance = i().unwrap_or(1).clamp(0, 3),
                "guiScale" => s.gui_scale = i().unwrap_or(0).clamp(0, 3),
                "particles" => s.particles = i().unwrap_or(0).clamp(0, 2),
                "bobView" => s.bob_view = b(),
                "anaglyph3d" => s.anaglyph = b(),
                "advancedOpengl" => s.advanced_gl = b(),
                "fpsLimit" => s.fps_limit = i().unwrap_or(1).clamp(0, 2),
                "difficulty" => s.difficulty = i().unwrap_or(2).clamp(0, 3),
                "fancyGraphics" => s.fancy = b(),
                "ao" => s.smooth_lighting = b(),
                "clouds" => s.clouds = b(),
                _ => {
                    if let Some(name) = k.strip_prefix("key_") {
                        if let Some(i) = KEY_NAMES.iter().position(|n| n.replace(['/', ' '], "_") == name) {
                            if matches!(i, key::ATTACK | key::USE | key::PICK) {
                                continue;
                            }
                            if let Some(code) = key_from_name(v.trim()) {
                                s.keys[i] = Some(code);
                            }
                        }
                    }
                }
            }
        }
        s
    }

    /// `ki.b()`: grava o arquivo.
    pub fn save(&self) {
        let path = Self::path();
        if let Some(dir) = path.parent() {
            let _ = fs::create_dir_all(dir);
        }
        let mut out = String::new();
        let mut line = |k: &str, v: String| {
            out.push_str(k);
            out.push(':');
            out.push_str(&v);
            out.push('\n');
        };
        line("music", self.music.to_string());
        line("sound", self.sound.to_string());
        line("invertYMouse", self.invert_y.to_string());
        line("mouseSensitivity", self.sensitivity.to_string());
        line("fov", self.fov.to_string());
        line("gamma", self.gamma.to_string());
        line("viewDistance", self.view_distance.to_string());
        line("guiScale", self.gui_scale.to_string());
        line("particles", self.particles.to_string());
        line("bobView", self.bob_view.to_string());
        line("anaglyph3d", self.anaglyph.to_string());
        line("advancedOpengl", self.advanced_gl.to_string());
        line("fpsLimit", self.fps_limit.to_string());
        line("difficulty", self.difficulty.to_string());
        line("fancyGraphics", self.fancy.to_string());
        line("ao", self.smooth_lighting.to_string());
        line("clouds", self.clouds.to_string());
        for (i, k) in self.keys.iter().enumerate() {
            if let Some(k) = k {
                line(&format!("key_{}", KEY_NAMES[i].replace(['/', ' '], "_")), key_name(*k));
            }
        }
        let _ = fs::write(path, out);
    }

    /// A tecla do comando (ou `None` se é do mouse).
    pub fn key(&self, which: usize) -> Option<KeyCode> {
        self.keys[which]
    }

    /// Raio de chunks da distância de visão (`viewDistance`): 256, 128, 64 ou 32 blocos.
    pub fn render_radius(&self) -> i32 {
        [16, 8, 4, 2][self.view_distance.clamp(0, 3) as usize]
    }

    /// Fim da névoa em blocos (`256 >> viewDistance`).
    pub fn fog_end(&self) -> f32 {
        (256 >> self.view_distance.clamp(0, 3)) as f32
    }

    /// Campo de visão vertical em graus (`70 + fov * 40`).
    pub fn fov_degrees(&self) -> f32 {
        70.0 + self.fov * 40.0
    }

    /// Quanto o mouse gira por pixel, em graus (`f = s*0,6+0,2; f*f*f*8` e 0,15° por unidade).
    pub fn mouse_degrees_per_pixel(&self) -> f32 {
        let f = self.sensitivity * 0.6 + 0.2;
        f * f * f * 8.0 * 0.15
    }

    /// Tempo mínimo de um quadro para o limite de FPS (`Display.sync`: 200, 120 ou 40).
    pub fn frame_time(&self) -> f32 {
        match self.fps_limit {
            0 => 1.0 / 200.0,
            1 => 1.0 / 120.0,
            _ => 1.0 / 40.0,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn defaults_match_the_original_and_sensitivity_is_the_original_curve() {
        let s = Settings::default();
        assert_eq!(s.sensitivity, 0.5);
        assert!((s.mouse_degrees_per_pixel() - 0.15).abs() < 1e-6); // 100%: 0,15° por pixel
        assert_eq!(s.fov_degrees(), 70.0);
        assert_eq!(s.render_radius(), 8);
        assert_eq!(s.fog_end(), 128.0);
    }

    #[test]
    fn key_names_round_trip() {
        for k in [KeyCode::KeyW, KeyCode::Space, KeyCode::ShiftLeft, KeyCode::F3, KeyCode::Digit5] {
            assert_eq!(key_from_name(&key_name(k)), Some(k));
        }
        assert_eq!(key_label(KeyCode::KeyW), "W");
        assert_eq!(key_label(KeyCode::Space), "SPACE");
    }
}
