//! Aplicativo do motor: janela, entrada (toque e teclado), câmera e o carregamento de chunks. Escolhe a versão do jogo pelo
//! nome (`MCRUST_VERSION`, padrão "1.0"); todo o resto é independente da versão.
mod app;
mod boat;
mod camera;
mod cart;
mod fishing;
mod fx;
mod hand;
mod audio;
mod menu;
mod orbs;
mod thrown;
mod mobdraw;
mod particles;
mod precip;
mod save;
mod splash;
mod settings;
mod title;
mod touch;
mod workers;
mod worlds;
mod skybox;
mod ui;

use mcr_core::version::GameVersion;

/// Versões do jogo disponíveis. Para acrescentar uma (1.7.10, 1.12.2...), crie o crate `mcr-vX` e registre aqui.
pub fn make_version(id: &str) -> Option<Box<dyn GameVersion>> {
    match id {
        "1.0" => Some(Box::new(mcr_v1_0::V1_0)),
        _ => None,
    }
}

pub fn available_versions() -> &'static [&'static str] {
    &["1.0"]
}

/// Configuração lida do ambiente. No Android a Activity Java define as variáveis antes de carregar a biblioteca.
pub struct Config {
    pub version: String,
    pub jar: Option<String>,
    pub seed: i64,
    pub radius: Option<i32>,
}

impl Config {
    pub fn from_env() -> Self {
        let var = |k: &str| std::env::var(k).ok().filter(|v| !v.is_empty());
        Self {
            version: var("MCRUST_VERSION").unwrap_or_else(|| "1.0".into()),
            jar: var("MCRUST_JAR"),
            seed: var("MCRUST_SEED").and_then(|s| s.parse().ok()).unwrap_or(12345),
            radius: var("MCRUST_RADIUS").and_then(|s| s.parse().ok()),
        }
    }
}

pub fn run_desktop() {
    use winit::event_loop::{ControlFlow, EventLoop};
    let event_loop = EventLoop::new().expect("event loop");
    event_loop.set_control_flow(ControlFlow::Poll);
    let mut app = app::App::new(Config::from_env());
    event_loop.run_app(&mut app).expect("loop");
}

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
fn android_main(android: winit::platform::android::activity::AndroidApp) {
    use winit::{
        event_loop::{ControlFlow, EventLoop},
        platform::android::EventLoopBuilderExtAndroid,
    };
    android_logger::init_once(android_logger::Config::default().with_max_level(log::LevelFilter::Info).with_tag("mcrust"));
    let event_loop = EventLoop::builder().with_android_app(android).build().expect("event loop");
    event_loop.set_control_flow(ControlFlow::Poll);
    let mut app = app::App::new(Config::from_env());
    event_loop.run_app(&mut app).expect("loop");
}
