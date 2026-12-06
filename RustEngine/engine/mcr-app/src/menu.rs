//! Menus do 1.0: pausa (`nd`), opções (`ex`), vídeo (`cc`) e controles (`ee`). Cada tela vira uma lista de botões e controles deslizantes
//! com a mesma disposição e os mesmos textos do original; [`press`] e [`drag`] aplicam o clique nas [`Settings`].
use crate::settings::{key_label, Settings, KEY_NAMES};
use crate::worlds::{self, WorldInfo};

/// Qual tela está aberta.
#[derive(Clone, Debug, PartialEq)]
pub enum Menu {
    /// O menu principal (`eh`): o jogo ainda não começou.
    Title,
    Pause,
    Options,
    Video,
    /// Controles; `listening` é o comando esperando uma tecla.
    Controls { listening: Option<usize> },
    /// Escolher mundo (`xz`): a lista, o item marcado e a primeira linha visível.
    SelectWorld { worlds: Vec<WorldInfo>, selected: Option<usize>, scroll: usize },
    /// Criar mundo (`xh`): nome, semente, modo (0 sobrevivência, 1 criativo, 2 hardcore), estruturas e a tela de mais opções.
    CreateWorld { name: String, seed: String, mode: u8, features: bool, more: bool },
    /// Confirmar a exclusão (`go`).
    DeleteWorld { folder: String, name: String },
    /// Renomear (`or`).
    RenameWorld { folder: String, name: String },
    /// Escrever numa placa (`ui`/GuiEditSign): a posição, as quatro linhas e a linha em edição.
    EditSign { pos: [i32; 3], lines: [String; 4], line: usize },
}

impl Menu {
    /// O formulário de mundo novo com os valores padrão (`xh.<init>`).
    pub fn new_world() -> Self {
        Menu::CreateWorld { name: "New World".into(), seed: String::new(), mode: worlds::MODE_SURVIVAL, features: true, more: false }
    }

    /// A tela tem um campo de texto recebendo as teclas.
    pub fn has_text_field(&self) -> bool {
        matches!(self, Menu::CreateWorld { .. } | Menu::RenameWorld { .. } | Menu::EditSign { .. })
    }
}

/// O que o widget é.
#[derive(Clone, Debug, PartialEq)]
pub enum Kind {
    Button,
    /// Campo de texto (`dv`): `label` é o texto digitado.
    Field { focused: bool },
    /// Texto solto na tela (`drawString`).
    Text { color: u32, center: bool },
}

/// Um botão (ou controle deslizante, se `slider` tem valor) em coordenadas da interface.
#[derive(Clone, Debug)]
pub struct Widget {
    pub id: u32,
    pub x: i32,
    pub y: i32,
    pub w: i32,
    pub h: i32,
    pub label: String,
    pub slider: Option<f32>,
    pub enabled: bool,
    pub kind: Kind,
}

impl Widget {
    fn button(id: u32, x: i32, y: i32, w: i32, label: impl Into<String>) -> Self {
        Self { id, x, y, w, h: 20, label: label.into(), slider: None, enabled: true, kind: Kind::Button }
    }

    fn text(x: i32, y: i32, label: impl Into<String>, center: bool) -> Self {
        Self { id: 9999, x, y, w: 0, h: 0, label: label.into(), slider: None, enabled: false, kind: Kind::Text { color: 0xA0A0A0, center } }
    }

    fn field(id: u32, x: i32, y: i32, w: i32, text: &str, focused: bool) -> Self {
        Self { id, x, y, w, h: 20, label: text.to_string(), slider: None, enabled: true, kind: Kind::Field { focused } }
    }

    pub fn contains(&self, mx: i32, my: i32) -> bool {
        !matches!(self.kind, Kind::Text { .. }) && self.enabled && mx >= self.x && my >= self.y && mx < self.x + self.w && my < self.y + self.h
    }
}

/// O que um clique pede ao app.
#[derive(Debug, PartialEq)]
pub enum Action {
    None,
    /// Voltar ao jogo.
    Resume,
    /// "Singleplayer": abre a lista de mundos.
    OpenSelect,
    PlayWorld(String),
    CreateWorld { name: String, seed: String, mode: u8, features: bool },
    DeleteWorld(String),
    RenameWorld(String, String),
    /// Grava o texto da placa e volta ao jogo.
    SaveSign { pos: [i32; 3], lines: [String; 4] },
    /// "Save and quit to title": grava e volta ao menu principal.
    ToTitle,
    Quit,
    /// As opções mudaram (grava e aplica).
    Changed,
}

const DISTANCE: [&str; 4] = ["Far", "Normal", "Short", "Tiny"];
const DIFFICULTY: [&str; 4] = ["Peaceful", "Easy", "Normal", "Hard"];
const GUI: [&str; 4] = ["Auto", "Small", "Normal", "Large"];
const PARTICLES: [&str; 3] = ["All", "Decreased", "Minimal"];
const PERFORMANCE: [&str; 3] = ["Max FPS", "Balanced", "Power saver"];

fn on_off(v: bool) -> &'static str {
    if v { "ON" } else { "OFF" }
}

/// `ki.c(lp)`: o texto de uma opção.
fn text(id: Opt, s: &Settings) -> String {
    let pct = |name: &str, v: f32| if v == 0.0 { format!("{name}: OFF") } else { format!("{name}: {}%", (v * 100.0) as i32) };
    match id {
        Opt::Music => pct("Music", s.music),
        Opt::Sound => pct("Sound", s.sound),
        Opt::Invert => format!("Invert Mouse: {}", on_off(s.invert_y)),
        Opt::Sensitivity => {
            let v = s.sensitivity;
            if v == 0.0 {
                "Sensitivity: *yawn*".into()
            } else if v == 1.0 {
                "Sensitivity: HYPERSPEED!!!".into()
            } else {
                format!("Sensitivity: {}%", (v * 200.0) as i32)
            }
        }
        Opt::Fov => {
            let v = s.fov;
            if v == 0.0 {
                "FOV: Normal".into()
            } else if v == 1.0 {
                "FOV: Quake Pro".into()
            } else {
                format!("FOV: {}", (70.0 + v * 40.0) as i32)
            }
        }
        Opt::Difficulty => format!("Difficulty: {}", DIFFICULTY[s.difficulty as usize & 3]),
        Opt::Graphics => format!("Graphics: {}", if s.fancy { "Fancy" } else { "Fast" }),
        Opt::Distance => format!("Render Distance: {}", DISTANCE[s.view_distance as usize & 3]),
        Opt::Smooth => format!("Smooth Lighting: {}", on_off(s.smooth_lighting)),
        Opt::Performance => format!("Performance: {}", PERFORMANCE[s.fps_limit as usize % 3]),
        Opt::Anaglyph => format!("3D Anaglyph: {}", on_off(s.anaglyph)),
        Opt::Bobbing => format!("View Bobbing: {}", on_off(s.bob_view)),
        Opt::GuiScale => format!("GUI Scale: {}", GUI[s.gui_scale as usize & 3]),
        Opt::AdvancedGl => format!("Advanced OpenGL: {}", on_off(s.advanced_gl)),
        Opt::Gamma => {
            let v = s.gamma;
            if v == 0.0 {
                "Brightness: Moody".into()
            } else if v == 1.0 {
                "Brightness: Bright".into()
            } else {
                format!("Brightness: +{}%", (v * 100.0) as i32)
            }
        }
        Opt::Clouds => format!("Clouds: {}", on_off(s.clouds)),
        Opt::Particles => format!("Particles: {}", PARTICLES[s.particles as usize % 3]),
    }
}

/// As opções (`lp`) que as telas mostram.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Opt {
    Music,
    Sound,
    Invert,
    Sensitivity,
    Fov,
    Difficulty,
    Graphics,
    Distance,
    Smooth,
    Performance,
    Anaglyph,
    Bobbing,
    GuiScale,
    AdvancedGl,
    Gamma,
    Clouds,
    Particles,
}

impl Opt {
    fn is_slider(self) -> bool {
        matches!(self, Opt::Music | Opt::Sound | Opt::Sensitivity | Opt::Fov | Opt::Gamma)
    }

    fn value(self, s: &Settings) -> f32 {
        match self {
            Opt::Music => s.music,
            Opt::Sound => s.sound,
            Opt::Sensitivity => s.sensitivity,
            Opt::Fov => s.fov,
            Opt::Gamma => s.gamma,
            _ => 0.0,
        }
    }
}

const OPTIONS_LIST: [Opt; 6] = [Opt::Music, Opt::Sound, Opt::Invert, Opt::Sensitivity, Opt::Fov, Opt::Difficulty];
const VIDEO_LIST: [Opt; 11] = [Opt::Graphics, Opt::Distance, Opt::Smooth, Opt::Performance, Opt::Anaglyph, Opt::Bobbing, Opt::GuiScale, Opt::AdvancedGl, Opt::Gamma, Opt::Clouds, Opt::Particles];

fn option_grid(list: &[Opt], s: &Settings, w: i32, h: i32) -> Vec<Widget> {
    list.iter()
        .enumerate()
        .map(|(i, &o)| {
            let (x, y) = (w / 2 - 155 + (i as i32 % 2) * 160, h / 6 + 24 * (i as i32 >> 1));
            Widget { id: i as u32, x, y, w: 150, h: 20, label: text(o, s), slider: o.is_slider().then(|| o.value(s)), enabled: true, kind: Kind::Button }
        })
        .collect()
}

/// O título e os controles da tela para uma janela de `w`×`h` unidades de interface.
pub fn layout(menu: &Menu, s: &Settings, w: i32, h: i32) -> (&'static str, Vec<Widget>) {
    match menu {
        Menu::Title => {
            // `eh.a()`: os botões partem de `h / 4 + 48`; Opções e Sair dividem a última linha
            let y = h / 4 + 48;
            (
                "",
                vec![
                    Widget::button(1, w / 2 - 100, y, 200, "Singleplayer"),
                    Widget { enabled: false, ..Widget::button(2, w / 2 - 100, y + 24, 200, "Multiplayer") },
                    Widget { enabled: false, ..Widget::button(3, w / 2 - 100, y + 48, 200, "Mods and Texture Packs") },
                    Widget::button(0, w / 2 - 100, y + 72 + 12, 98, "Options..."),
                    Widget::button(4, w / 2 + 2, y + 72 + 12, 98, "Quit Game"),
                ],
            )
        }
        Menu::SelectWorld { selected, .. } => {
            let pick = selected.is_some();
            (
                "Select world",
                vec![
                    Widget { enabled: pick, ..Widget::button(1, w / 2 - 154, h - 52, 150, "Play Selected World") },
                    Widget { enabled: pick, ..Widget::button(6, w / 2 - 154, h - 28, 70, "Rename") },
                    Widget { enabled: pick, ..Widget::button(2, w / 2 - 74, h - 28, 70, "Delete") },
                    Widget::button(3, w / 2 + 4, h - 52, 150, "Create New World"),
                    Widget::button(0, w / 2 + 4, h - 28, 150, "Cancel"),
                ],
            )
        }
        Menu::CreateWorld { name, seed, mode, features, more } => {
            let mode_name = ["Survival", "Creative", "Hardcore"][*mode as usize % 3];
            let mut v = vec![
                Widget { enabled: !name.trim().is_empty(), ..Widget::button(0, w / 2 - 155, h - 28, 150, "Create New World") },
                Widget::button(1, w / 2 + 5, h - 28, 150, "Cancel"),
                Widget::button(3, w / 2 - 75, 172, 150, if *more { "Done" } else { "More World Options..." }),
            ];
            if !*more {
                v.push(Widget::button(2, w / 2 - 75, 100, 150, format!("Game Mode: {mode_name}")));
                v.push(Widget::field(300, w / 2 - 100, 60, 200, name, true));
                v.push(Widget::text(w / 2 - 100, 47, "World Name", false));
                v.push(Widget::text(w / 2 - 100, 85, format!("Will be saved in: {}", worlds::folder_name(name)), false));
                let (l1, l2) = match mode {
                    1 => ("Unlimited resources, free flying and ", "destroy blocks instantly"),
                    2 => ("Same as survival mode, locked at hardest ", "difficulty, and one life only"),
                    _ => ("Search for resources, crafting, gain", "levels, health and hunger"),
                };
                v.push(Widget::text(w / 2 - 100, 122, l1, false));
                v.push(Widget::text(w / 2 - 100, 134, l2, false));
            } else {
                v.push(Widget::button(4, w / 2 - 155, 100, 150, format!("Generate Structures: {}", on_off(*features))));
                v.push(Widget { enabled: false, ..Widget::button(5, w / 2 + 5, 100, 150, "World Type: Normal") });
                v.push(Widget::field(301, w / 2 - 100, 60, 200, seed, true));
                v.push(Widget::text(w / 2 - 100, 47, "Seed for the World Generator", false));
                v.push(Widget::text(w / 2 - 100, 85, "Leave blank for a random seed", false));
                v.push(Widget::text(w / 2 - 150, 122, "Villages, dungeons etc", false));
            }
            ("Create New World", v)
        }
        Menu::DeleteWorld { name, .. } => (
            "Are you sure you want to delete this world?",
            vec![
                Widget::text(w / 2, 70, format!("'{name}' will be lost forever! (A long time!)"), true),
                Widget::button(1, w / 2 - 155, h / 6 + 96, 150, "Delete"),
                Widget::button(0, w / 2 + 5, h / 6 + 96, 150, "Cancel"),
            ],
        ),
        Menu::EditSign { lines, line, .. } => {
            let mut v = vec![Widget::text(w / 2, 40, "Edit sign message:", true)];
            for (i, l) in lines.iter().enumerate() {
                v.push(Widget::field(310 + i as u32, w / 2 - 100, 60 + i as i32 * 24, 200, l, i == *line));
            }
            v.push(Widget::button(0, w / 2 - 100, h / 4 + 120, 200, "Done"));
            ("Edit sign message", v)
        }
        Menu::RenameWorld { name, .. } => (
            "Rename World",
            vec![
                Widget::text(w / 2 - 100, 47, "World Name", false),
                Widget::field(300, w / 2 - 100, 60, 200, name, true),
                Widget { enabled: !name.trim().is_empty(), ..Widget::button(1, w / 2 - 100, h / 4 + 96 + 12, 200, "Rename") },
                Widget::button(0, w / 2 - 100, h / 4 + 120 + 12, 200, "Cancel"),
            ],
        ),
        Menu::Pause => {
            let o = -16;
            (
                "Game menu",
                vec![
                    Widget::button(4, w / 2 - 100, h / 4 + 24 + o, 200, "Back to game"),
                    Widget { enabled: false, ..Widget::button(5, w / 2 - 100, h / 4 + 48 + o, 98, "Achievements") },
                    Widget { enabled: false, ..Widget::button(6, w / 2 + 2, h / 4 + 48 + o, 98, "Statistics") },
                    Widget::button(0, w / 2 - 100, h / 4 + 96 + o, 200, "Options..."),
                    Widget::button(1, w / 2 - 100, h / 4 + 120 + o, 200, "Save and quit to title"),
                ],
            )
        }
        Menu::Options => {
            let mut v = option_grid(&OPTIONS_LIST, s, w, h);
            v.push(Widget::button(101, w / 2 - 100, h / 6 + 96 + 12, 200, "Video Settings..."));
            v.push(Widget::button(100, w / 2 - 100, h / 6 + 120 + 12, 200, "Controls..."));
            v.push(Widget::button(200, w / 2 - 100, h / 6 + 168, 200, "Done"));
            ("Options", v)
        }
        Menu::Video => {
            let mut v = option_grid(&VIDEO_LIST, s, w, h);
            v.push(Widget::button(200, w / 2 - 100, h / 6 + 168, 200, "Done"));
            ("Video Settings", v)
        }
        Menu::Controls { listening } => {
            let mut v = Vec::new();
            for i in 0..13usize {
                let label = match (listening, i, s.keys[i]) {
                    (Some(l), _, _) if *l == i => "> ??? <".to_string(),
                    (_, 0, _) => "Button 1".to_string(),
                    (_, 1, _) => "Button 2".to_string(),
                    (_, 12, _) => "Button 3".to_string(),
                    (_, _, Some(k)) => key_label(k),
                    _ => "NONE".to_string(),
                };
                let mouse = matches!(i, 0 | 1 | 12);
                v.push(Widget { enabled: !mouse, ..Widget::button(i as u32, w / 2 - 155 + (i as i32 % 2) * 160, h / 6 + 24 * (i as i32 >> 1), 70, label) });
            }
            v.push(Widget::button(200, w / 2 - 100, h / 6 + 168, 200, "Done"));
            ("Controls", v)
        }
    }
}

/// O nome do comando ao lado do botão de tecla (só na tela de controles).
pub fn control_label(i: usize) -> &'static str {
    KEY_NAMES[i]
}

fn opt_of(menu: &Menu, id: u32) -> Option<Opt> {
    match menu {
        Menu::Options => OPTIONS_LIST.get(id as usize).copied(),
        Menu::Video => VIDEO_LIST.get(id as usize).copied(),
        _ => None,
    }
}

/// `ki.a(lp, int)`: alterna ou avança a opção.
fn cycle(o: Opt, s: &mut Settings) {
    match o {
        Opt::Invert => s.invert_y = !s.invert_y,
        Opt::Difficulty => s.difficulty = (s.difficulty + 1) & 3,
        Opt::Graphics => s.fancy = !s.fancy,
        Opt::Distance => s.view_distance = (s.view_distance + 1) & 3,
        Opt::Smooth => s.smooth_lighting = !s.smooth_lighting,
        Opt::Performance => s.fps_limit = (s.fps_limit + 1) % 3,
        Opt::Anaglyph => s.anaglyph = !s.anaglyph,
        Opt::Bobbing => s.bob_view = !s.bob_view,
        Opt::GuiScale => s.gui_scale = (s.gui_scale + 1) & 3,
        Opt::AdvancedGl => s.advanced_gl = !s.advanced_gl,
        Opt::Clouds => s.clouds = !s.clouds,
        Opt::Particles => s.particles = (s.particles + 1) % 3,
        _ => {}
    }
}

/// O clique num botão. Devolve o que o app deve fazer; `menu` muda quando a tela abre outra.
pub fn press(menu: &mut Menu, s: &mut Settings, id: u32) -> Action {
    match menu.clone() {
        Menu::Title => match id {
            1 => Action::OpenSelect,
            0 => {
                *menu = Menu::Options;
                Action::None
            }
            4 => Action::Quit,
            _ => Action::None,
        },
        Menu::Pause => match id {
            4 => Action::Resume,
            0 => {
                *menu = Menu::Options;
                Action::None
            }
            1 => Action::ToTitle,
            _ => Action::None,
        },
        Menu::SelectWorld { worlds, selected, .. } => {
            let pick = selected.and_then(|i| worlds.get(i)).cloned();
            match (id, pick) {
                (1, Some(w)) => Action::PlayWorld(w.folder),
                (6, Some(w)) => {
                    *menu = Menu::RenameWorld { folder: w.folder, name: w.name };
                    Action::None
                }
                (2, Some(w)) => {
                    *menu = Menu::DeleteWorld { folder: w.folder, name: w.name };
                    Action::None
                }
                (3, _) => {
                    *menu = Menu::new_world();
                    Action::None
                }
                (0, _) => {
                    *menu = Menu::Title;
                    Action::None
                }
                _ => Action::None,
            }
        }
        Menu::CreateWorld { name, seed, mode, features, more } => match id {
            0 if !name.trim().is_empty() => Action::CreateWorld { name, seed, mode, features },
            1 => Action::OpenSelect,
            2 => {
                // `xh.a(ct)`: sobrevivência -> hardcore -> criativo -> sobrevivência
                let next = match mode {
                    worlds::MODE_SURVIVAL => worlds::MODE_HARDCORE,
                    worlds::MODE_HARDCORE => worlds::MODE_CREATIVE,
                    _ => worlds::MODE_SURVIVAL,
                };
                *menu = Menu::CreateWorld { name, seed, mode: next, features, more };
                Action::None
            }
            3 => {
                *menu = Menu::CreateWorld { name, seed, mode, features, more: !more };
                Action::None
            }
            4 => {
                *menu = Menu::CreateWorld { name, seed, mode, features: !features, more };
                Action::None
            }
            _ => Action::None,
        },
        Menu::DeleteWorld { folder, .. } => match id {
            1 => Action::DeleteWorld(folder),
            0 => Action::OpenSelect,
            _ => Action::None,
        },
        Menu::EditSign { pos, lines, line } => match id {
            0 => Action::SaveSign { pos, lines },
            310..=313 => {
                *menu = Menu::EditSign { pos, lines, line: (id - 310) as usize };
                Action::None
            }
            _ => {
                let _ = line;
                Action::None
            }
        },
        Menu::RenameWorld { folder, name } => match id {
            1 if !name.trim().is_empty() => Action::RenameWorld(folder, name),
            0 => Action::OpenSelect,
            _ => Action::None,
        },
        Menu::Options | Menu::Video => {
            if id == 200 {
                // "Done" de Vídeo volta às opções; "Done" de Opções volta à pausa
                *menu = if *menu == Menu::Video { Menu::Options } else { Menu::Pause };
                return Action::Changed;
            }
            if *menu == Menu::Options && id == 101 {
                *menu = Menu::Video;
                return Action::None;
            }
            if *menu == Menu::Options && id == 100 {
                *menu = Menu::Controls { listening: None };
                return Action::None;
            }
            if let Some(o) = opt_of(menu, id) {
                if !o.is_slider() {
                    cycle(o, s);
                    return Action::Changed;
                }
            }
            Action::None
        }
        Menu::Controls { .. } => {
            if id == 200 {
                *menu = Menu::Options;
                return Action::Changed;
            }
            if (id as usize) < 13 && !matches!(id, 0 | 1 | 12) {
                *menu = Menu::Controls { listening: Some(id as usize) };
            }
            Action::None
        }
    }
}

/// Arrastar um controle deslizante: `fraction` é a posição do mouse na faixa (0 a 1).
pub fn drag(menu: &Menu, s: &mut Settings, id: u32, fraction: f32) -> bool {
    let Some(o) = opt_of(menu, id) else { return false };
    if !o.is_slider() {
        return false;
    }
    let v = fraction.clamp(0.0, 1.0);
    match o {
        Opt::Music => s.music = v,
        Opt::Sound => s.sound = v,
        Opt::Sensitivity => s.sensitivity = v,
        Opt::Fov => s.fov = v,
        Opt::Gamma => s.gamma = v,
        _ => {}
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn options_screen_has_the_original_layout() {
        let (title, w) = layout(&Menu::Options, &Settings::default(), 427, 240);
        assert_eq!(title, "Options");
        assert_eq!(w.len(), 9); // 6 opções + vídeo + controles + pronto
        assert_eq!(w[0].label, "Music: 100%");
        assert_eq!((w[0].x, w[0].y), (427 / 2 - 155, 240 / 6));
        assert!(w[0].slider.is_some() && w[2].slider.is_none());
        assert_eq!(w[5].label, "Difficulty: Normal");
    }

    #[test]
    fn clicking_cycles_options_and_done_goes_back() {
        let mut s = Settings::default();
        let mut m = Menu::Options;
        assert_eq!(press(&mut m, &mut s, 5), Action::Changed);
        assert_eq!(s.difficulty, 3);
        press(&mut m, &mut s, 101);
        assert_eq!(m, Menu::Video);
        press(&mut m, &mut s, 1); // distância
        assert_eq!(s.view_distance, 2);
        press(&mut m, &mut s, 200);
        assert_eq!(m, Menu::Options);
        press(&mut m, &mut s, 200);
        assert_eq!(m, Menu::Pause);
        assert_eq!(press(&mut m, &mut s, 4), Action::Resume);
    }

    #[test]
    fn sliders_drag_and_show_the_original_texts() {
        let mut s = Settings::default();
        assert!(drag(&Menu::Options, &mut s, 3, 1.0));
        assert_eq!(text(Opt::Sensitivity, &s), "Sensitivity: HYPERSPEED!!!");
        assert!(drag(&Menu::Options, &mut s, 0, 0.0));
        assert_eq!(text(Opt::Music, &s), "Music: OFF");
        assert!(drag(&Menu::Video, &mut s, 8, 0.5));
        assert_eq!(text(Opt::Gamma, &s), "Brightness: +50%");
    }
}

/// Uma tecla de texto para o campo da tela aberta (`dv.a(char, int)`): só os caracteres imprimíveis de 32 a 126, até 32 no nome e na semente.
pub fn type_char(menu: &mut Menu, ch: char) {
    if !(' '..='~').contains(&ch) {
        return;
    }
    let limit = if matches!(menu, Menu::EditSign { .. }) { 15 } else { 32 };
    let field = match menu {
        Menu::CreateWorld { name, seed, more, .. } => Some(if *more { seed } else { name }),
        Menu::RenameWorld { name, .. } => Some(name),
        Menu::EditSign { lines, line, .. } => Some(&mut lines[*line]),
        _ => None,
    };
    if let Some(f) = field {
        if f.chars().count() < limit {
            f.push(ch);
        }
    }
}

pub fn backspace(menu: &mut Menu) {
    let field = match menu {
        Menu::CreateWorld { name, seed, more, .. } => Some(if *more { seed } else { name }),
        Menu::RenameWorld { name, .. } => Some(name),
        Menu::EditSign { lines, line, .. } => Some(&mut lines[*line]),
        _ => None,
    };
    if let Some(f) = field {
        f.pop();
    }
}

/// Enter nas telas de formulário aperta o botão principal (`xh.a`: o retorno de carro chama o primeiro botão).
pub fn enter(menu: &mut Menu, s: &mut Settings) -> Action {
    match menu {
        Menu::CreateWorld { .. } => press(menu, s, 0),
        Menu::RenameWorld { .. } => press(menu, s, 1),
        Menu::EditSign { line, .. } => {
            *line = (*line + 1) & 3;
            Action::None
        }
        _ => Action::None,
    }
}
