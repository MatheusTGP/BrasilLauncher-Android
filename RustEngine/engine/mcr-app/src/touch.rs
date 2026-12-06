//! Os controles de toque: o layout "Bedrock Touch" do BrasilLauncher (`assets/touch_bedrock.json`, o mesmo arquivo dos controles do
//! launcher): setas de andar com diagonais, atacar, usar, pular, agachar, correr, E, Q e os botões de cima. Cada botão manda as teclas
//! (códigos do GLFW) que o JSON diz, então valem os atalhos do próprio jogo.
use winit::keyboard::KeyCode;

const LAYOUT: &str = include_str!("../assets/touch_bedrock.json");

#[derive(Clone, Debug)]
pub struct Btn {
    pub name: String,
    /// Posição e tamanho em pixels da janela.
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    /// Códigos GLFW: letras e teclas, -3 botão esquerdo (atacar), -4 direito (usar), -9 menu do launcher.
    pub keys: Vec<i32>,
    pub opacity: f32,
    pub in_game: bool,
    pub in_menu: bool,
    pub toggle: bool,
    pub swipe: bool,
    pub skin: String,
}

impl Btn {
    pub fn contains(&self, p: (f32, f32)) -> bool {
        p.0 >= self.x && p.0 < self.x + self.w && p.1 >= self.y && p.1 < self.y + self.h
    }
}

/// Avalia as expressões do JSON (`0.6548 * ${screen_height} - ${height}`): números, `${...}`, `*`, `+` e `-`.
fn eval(expr: &str, sw: f32, sh: f32, w: f32, h: f32) -> f32 {
    let text = expr.replace("${screen_width}", &sw.to_string()).replace("${screen_height}", &sh.to_string()).replace("${width}", &w.to_string()).replace("${height}", &h.to_string());
    let (mut total, mut sign, mut mul) = (0.0f32, 1.0f32, false);
    let mut term: Option<f32> = None;
    for token in text.split_whitespace() {
        match token {
            "+" | "-" => {
                if let Some(t) = term.take() {
                    total += sign * t;
                }
                sign = if token == "+" { 1.0 } else { -1.0 };
                mul = false;
            }
            "*" => mul = true,
            n => {
                if let Ok(v) = n.parse::<f32>() {
                    term = Some(if mul { term.unwrap_or(1.0) * v } else { v });
                    mul = false;
                }
            }
        }
    }
    if let Some(t) = term {
        total += sign * t;
    }
    total
}
/// O layout para uma janela de `width`×`height` pixels; `dp` é a densidade (os tamanhos do JSON são em dp).
pub fn layout(width: f32, height: f32, dp: f32) -> Vec<Btn> {
    let Ok(json) = serde_json::from_str::<serde_json::Value>(LAYOUT) else { return Vec::new() };
    let Some(list) = json.get("mControlDataList").and_then(|v| v.as_array()) else { return Vec::new() };
    list.iter()
        .filter_map(|c| {
            let name = c.get("name")?.as_str()?.to_string();
            let w = c.get("width")?.as_f64()? as f32 * dp;
            let h = c.get("height")?.as_f64()? as f32 * dp;
            let x = eval(c.get("dynamicX")?.as_str()?, width, height, w, h);
            let y = eval(c.get("dynamicY")?.as_str()?, width, height, w, h);
            let mut keys: Vec<i32> = c.get("keycodes")?.as_array()?.iter().filter_map(|k| k.as_i64()).map(|k| k as i32).filter(|k| *k != 0).collect();
            // o botão "Q" do arquivo traz o código do E; ele é o de largar o item
            if name == "Q" {
                keys = vec![81];
            }
            Some(Btn {
                name,
                x,
                y,
                w,
                h,
                keys,
                opacity: c.get("opacity").and_then(|v| v.as_f64()).unwrap_or(1.0) as f32,
                in_game: c.get("displayInGame").and_then(|v| v.as_bool()).unwrap_or(true),
                in_menu: c.get("displayInMenu").and_then(|v| v.as_bool()).unwrap_or(false),
                toggle: c.get("isToggle").and_then(|v| v.as_bool()).unwrap_or(false),
                swipe: c.get("isSwipeable").and_then(|v| v.as_bool()).unwrap_or(false),
                skin: c.get("keySkin").and_then(|v| v.as_str()).unwrap_or("").to_string(),
            })
        })
        .collect()
}

/// Código do GLFW para a tecla do winit.
pub fn glfw_key(code: i32) -> Option<KeyCode> {
    Some(match code {
        32 => KeyCode::Space,
        65 => KeyCode::KeyA,
        68 => KeyCode::KeyD,
        69 => KeyCode::KeyE,
        81 => KeyCode::KeyQ,
        83 => KeyCode::KeyS,
        84 => KeyCode::KeyT,
        87 => KeyCode::KeyW,
        256 => KeyCode::Escape,
        258 => KeyCode::Tab,
        292 => KeyCode::F3,
        294 => KeyCode::F5,
        340 => KeyCode::ShiftLeft,
        341 => KeyCode::ControlLeft,
        _ => return None,
    })
}

/// Quais botões aparecem agora: no jogo os de `displayInGame`; com o inventário aberto só o Esc e o E (para sair); nos menus nenhum.
pub fn visible(b: &Btn, in_game: bool, in_screen: bool) -> bool {
    if in_screen {
        return b.name == "ESC" || b.name == "E";
    }
    in_game && b.in_game
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn expressions_follow_the_layout_file() {
        assert!((eval("0.405 * ${screen_width}", 1000.0, 500.0, 40.0, 40.0) - 405.0).abs() < 0.01);
        assert!((eval("0.5 * ${screen_height} - ${height}", 1000.0, 500.0, 40.0, 60.0) - 190.0).abs() < 0.01);
        assert!((eval("0.9 * ${screen_width} - ${width}", 1000.0, 500.0, 70.0, 40.0) - 830.0).abs() < 0.01);
    }

    #[test]
    fn the_bedrock_layout_has_the_main_buttons() {
        let l = layout(2400.0, 1080.0, 2.75);
        for n in ["PRI", "SEC", "E", "ESC", "▲", "◀", "▶", "▼"] {
            assert!(l.iter().any(|b| b.name == n), "falta {n}");
        }
        let attack = l.iter().find(|b| b.name == "PRI").unwrap();
        assert_eq!(attack.keys, vec![-3]);
        assert!(attack.x > 1500.0 && attack.y > 500.0);
        let inv = l.iter().find(|b| b.name == "E").unwrap();
        assert!(!inv.in_menu);
        assert!(visible(inv, true, false) && visible(inv, false, true));
        assert!(l.iter().find(|b| b.name == "Q").unwrap().keys == vec![81]);
    }
}
