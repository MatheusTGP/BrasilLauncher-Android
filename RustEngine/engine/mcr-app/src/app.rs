use std::{
    collections::{HashMap, HashSet},
    sync::Arc,
    time::Instant,
};

use glam::Vec3;
use mcr_core::{
    assets::{Atlas, Jar},
    block::BlockRegistry,
    chunk::CHUNK_W,
    inventory::{Inventory, ItemStack},
    jrandom::JavaRandom,
    version::{Container, ContainerKind, DroppedItems, GameVersion, Mobs, PlayerBody, PlayerInput},
    world::World,
};
use mcr_render::Renderer;
use winit::{
    application::ApplicationHandler,
    event::{ElementState, MouseButton, TouchPhase, WindowEvent},
    event_loop::ActiveEventLoop,
    keyboard::{KeyCode, PhysicalKey},
    window::{Window, WindowId},
};

use crate::{
    mobdraw,
    workers::{GenPool, MeshPool},
    worlds,
    camera::{Bob, Camera},
    save::Save,
    menu::{self, Action, Menu},
    settings::{key, Settings},
    ui::{self, HudState, UiAssets},
    Config,
};

/// Quantos chunks geramos / malhamos por quadro (a geração roda na thread principal por enquanto).
const GENERATE_PER_FRAME: usize = 3;
const MESH_PER_FRAME: usize = 3;

struct Touch {
    start: (f32, f32),
    last: (f32, f32),
    /// quando o dedo tocou, e se ele já andou (arrastou) mais que o limite de um toque
    since: Instant,
    moved: bool,
    kind: TouchKind,
}

/// O que o dedo está fazendo: olhando (arrastando), apertando um botão do layout, ou numa interface (menu, tela, barra).
#[derive(Clone, Copy, PartialEq)]
enum TouchKind {
    Look,
    Button(usize),
    Ui,
}
/// Barra do modo criativo (`MCRUST_CREATIVE=1`): ids do 1.0 (pedra, terra, pedregulho, tábuas, areia, tronco, vidro, tijolo, TNT).
const CREATIVE_HOTBAR: [u16; 9] = [1, 3, 4, 5, 12, 17, 20, 45, 46];

/// Duração de um tique do jogo (20 por segundo).
const TICK: f32 = 0.05;

pub struct App {
    config: Config,
    version: Box<dyn GameVersion>,
    registry: BlockRegistry,
    atlas: Atlas,
    world: World,
    camera: Camera,
    placed: bool,
    meshed: HashSet<(i32, i32)>,
    /// Corpo do jogador (física da versão); `walking` liga o modo de andar, senão a câmera voa livre (tecla F).
    player: Option<Box<dyn PlayerBody>>,
    walking: bool,
    tick_acc: f32,
    /// Posição dos olhos no tique anterior e no atual: a câmera desliza entre as duas (o jogo original faz o mesmo com `partialTicks`).
    eye_prev: Vec3,
    eye_cur: Vec3,
    /// Mouse capturado (clique na janela para capturar, Esc para soltar): então o mouse olha, esquerdo quebra e direito coloca.
    grabbed: bool,
    mouse_dig: bool,
    dig_was_down: bool,
    place_pending: bool,
    /// botão direito segurado (comer)
    mouse_use: bool,
    /// tiques comendo (32 completam a comida)
    eating: u32,
    /// morreu (mostra a tela de fim de jogo até renascer)
    dead: bool,
    spawn: [f64; 3],
    /// `vi.bU`: a cama onde está deitado; `vi.a`: o contador do sono (ver `HudState::sleep`).
    bed: Option<[i32; 3]>,
    sleep_timer: i32,
    /// Hora do mundo em tiques (24.000 por dia).
    world_time: i64,
    stars: crate::skybox::Stars,
    /// Relógio das nuvens, em tiques (`afv.v`): elas andam 0,03 bloco por tique.
    cloud_ticks: f32,
    tick_speed: u32,
    /// Inventário do jogador (a barra é a primeira fileira). No modo criativo os blocos não acabam e nada cai.
    inventory: Inventory,
    creative: bool,
    drop_rng: JavaRandom,
    /// Itens soltos no chão (blocos quebrados): caem, esperam 10 tiques e o jogador os recolhe ao chegar perto.
    dropped: Box<dyn DroppedItems>,
    /// Os mobs do mundo e os modelos deles.
    mobs: Box<dyn Mobs>,
    /// Experiência total e tiques com o arco puxado.
    xp: i32,
    orbs: crate::orbs::Orbs,
    boats: crate::boat::Boats,
    carts: crate::cart::Carts,
    splashes: crate::splash::Splashes,
    /// As placas perto do jogador (posição, bloco, giro, texto), renovadas de vez em quando.
    signs: Vec<([i32; 3], u16, u8, [String; 4])>,
    sign_clock: i32,
    thrown: crate::thrown::Thrown,
    fishing: crate::fishing::Fishing,
    bow_ticks: i32,
    /// Quando o jogador morreu (para a câmera tombar).
    dead_at: Option<Instant>,
    /// O tempo (chuva, tempestade), o clima de cada chunk (0 sem chuva, 1 chuva, 2 neve) e os raios no ar (vértices, tiques de vida).
    weather: mcr_core::version::Weather,
    climate: HashMap<(i32, i32), Vec<u8>>,
    bolts: Vec<(Vec<mcr_core::mesh::Vertex>, i32)>,
    mob_models: Vec<mcr_core::version::MobModel>,
    /// As opções do jogo (`options.txt`) e o menu aberto, se houver; com um menu aberto o jogo fica pausado.
    settings: Settings,
    menu: Option<Menu>,
    /// O controle deslizante sendo arrastado.
    slider: Option<u32>,
    /// Balanço da câmera ao andar (`ia.R`, `nq.aC`).
    bob: Bob,
    hand: crate::hand::Hand,
    flames: crate::fx::Flames,
    liquids: Vec<crate::fx::LiquidFx>,
    /// O mundo aberto: a pasta dele em `saves/` e o modo hardcore (`yw.d`).
    world_folder: Option<String>,
    hardcore: bool,
    particles: crate::particles::Particles,
    /// O bloco que está sendo quebrado e os tiques seguidos nele (`dm.h`): o som sai a cada 4.
    dig_target: Option<[i32; 3]>,
    dig_ticks: i32,
    /// Criativo: tiques até poder quebrar o próximo bloco segurando o botão (`blockHitDelay` = 5).
    creative_dig_cd: i32,
    /// O menu principal enquanto o jogo não começou (ou depois de "Save and quit to title").
    title: Option<crate::title::Title>,
    menu_clock: Instant,
    title_shown: bool,
    /// Oscilação das tochas no mapa de luz (`adt.e`).
    flicker: f32,
    flicker_v: f32,
    frame_start: Instant,
    /// a interface de toque (botões na tela): sempre no Android; no desktop só depois do primeiro toque
    touch_ui: bool,
    /// Os botões do layout de toque para o tamanho e a densidade atuais, e o estado do botão de correr (alterna).
    touch_cache: ((u32, u32), f32, Vec<crate::touch::Btn>),
    sprint_on: bool,
    /// O teclado na tela (IME) está pedido, para os campos de texto dos menus.
    ime_on: bool,
    /// As threads de geração e de malha, e a versão de cada chunk (sobe quando ele muda, para descartar malhas velhas).
    gens: Option<GenPool>,
    meshes: Option<MeshPool>,
    mesh_ver: HashMap<(i32, i32), u64>,
    /// Tempos acumulados (ms) desde o último relatório: gerar, malhar, atualizar (tudo), desenhar.
    prof: [f32; 4],
    /// `MCRUST_TOUCH=1`: o mouse faz o papel do dedo (para ver o layout de toque no desktop).
    touch_emulate: bool,
    /// Os gráficos aplicados ao registro de blocos (para refazer as malhas quando muda).
    fancy_applied: bool,
    smooth_applied: bool,
    /// Pasta do mundo salvo (sem ela nada é salvo), o jogo lido dela e o último salvamento.
    save_dir: Option<std::path::PathBuf>,
    seed: i64,
    restore: Option<Save>,
    last_save: Instant,
    quit: bool,
    audio: crate::audio::Audio,
    /// Distância andada para os passos (`ia.P`) e a próxima em que toca um passo (`ia.b`).
    step_dist: f32,
    next_step: i32,
    /// Tela de inventário aberta (tecla E ou botão direito numa mesa de trabalho); com ela aberta o jogo não recebe entrada.
    screen: Option<Box<dyn Container>>,
    /// Texturas da interface do jar; sem elas não há HUD.
    ui_assets: Option<UiAssets>,
    hit: Option<mcr_core::version::BlockHit>,
    title_clock: Instant,

    window: Option<Arc<Window>>,
    renderer: Option<Renderer>,

    keys: HashSet<KeyCode>,
    touches: HashMap<u64, Touch>,
    mouse_down: bool,
    cursor: (f32, f32),

    last: Instant,
    fps_clock: Instant,
    frames: u32,
}

impl App {
    /// Captura (ou solta) o mouse: capturado, o movimento olha e os botões quebram e colocam.
    fn set_grab(&mut self, grab: bool) {
        use winit::window::CursorGrabMode;
        if let Some(w) = &self.window {
            if grab {
                if w.set_cursor_grab(CursorGrabMode::Locked).or_else(|_| w.set_cursor_grab(CursorGrabMode::Confined)).is_ok() {
                    w.set_cursor_visible(false);
                    self.grabbed = true;
                }
            } else {
                let _ = w.set_cursor_grab(CursorGrabMode::None);
                w.set_cursor_visible(true);
                self.grabbed = false;
                self.mouse_dig = false;
            }
        }
    }

    /// `vi.a(dk, false)`: joga um item para onde o jogador olha.
    fn throw_stack(&mut self, stack: ItemStack) {
        let Some(p) = self.player.as_ref() else { return };
        let eye = p.eye();
        let yaw = 180.0 - self.camera.yaw.to_degrees();
        let pitch = -self.camera.pitch.to_degrees();
        self.dropped.throw(eye, yaw, pitch, stack, &mut self.drop_rng);
    }

    /// Botão "Respawn": volta ao ponto de nascimento com vida, fome e ar cheios.
    fn respawn(&mut self) {
        self.bed = None;
        self.sleep_timer = 0;
        self.xp = 0;
        if self.hardcore {
            // hardcore: "Delete world" (`deathScreen.deleteWorld`): o mundo some e volta ao menu principal
            if let Some(folder) = self.world_folder.take() {
                worlds::delete(&folder);
            }
            self.save_dir = None;
            self.dead = false;
            self.go_to_title();
            return;
        }
        let spawn = self.spawn;
        if let Some(p) = self.player.as_mut() {
            p.respawn(spawn);
            let eye = p.eye();
            self.camera.pos = Vec3::new(eye[0] as f32, eye[1] as f32, eye[2] as f32);
            self.eye_prev = self.camera.pos;
            self.eye_cur = self.camera.pos;
        }
        self.dead = false;
        self.eating = 0;
        self.set_grab(true);
    }

    /// Abre um menu: o jogo pausa e o mouse é solto.
    fn open_menu(&mut self, menu: Menu) {
        self.menu = Some(menu);
        self.set_grab(false);
        self.mouse_dig = false;
        self.place_pending = false;
        self.mouse_use = false;
    }

    /// Fecha o menu e volta ao jogo (grava as opções).
    fn close_menu(&mut self) {
        self.menu = None;
        self.slider = None;
        self.apply_settings(true);
        self.set_grab(true);
    }

    /// Aplica as opções ao jogo: escala da interface, dificuldade e gráficos (e grava `options.txt` se `save`).
    fn apply_settings(&mut self, save: bool) {
        if save {
            self.settings.save();
        }
        self.audio.set_music_volume(self.settings.music);
        ui::set_gui_scale_option(self.settings.gui_scale);
        let difficulty = self.difficulty();
        if let Some(p) = self.player.as_mut() {
            p.set_difficulty(difficulty);
        }
        if self.settings.smooth_lighting != self.smooth_applied {
            self.smooth_applied = self.settings.smooth_lighting;
            self.reset_meshes(); // a luz suave muda as malhas
        }
        if self.settings.fancy != self.fancy_applied {
            let mut registry = self.version.registry();
            self.version.apply_graphics(&mut registry, self.settings.fancy);
            self.registry = registry;
            self.fancy_applied = self.settings.fancy;
            self.reset_meshes(); // todas as malhas são refeitas com as folhas novas
        }
    }

    /// Trata o resultado de um clique de menu.
    /// Abre o menu principal (`eh`) com uma frase nova.
    fn go_to_title(&mut self) {
        if let Some(assets) = &self.ui_assets {
            let seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| d.as_nanos() as i64);
            self.title = Some(crate::title::Title::new(&assets.splashes, seed, crate::title::today()));
            self.menu = Some(Menu::Title);
            // MCRUST_MENU=select|create|more: abre direto uma tela (para conferir o visual sem clicar)
            match std::env::var("MCRUST_MENU").as_deref() {
                Ok("select") => self.open_select(),
                Ok("create") => self.menu = Some(Menu::new_world()),
                Ok("more") => self.menu = Some(Menu::CreateWorld { name: "My World".into(), seed: "castelo".into(), mode: 1, features: true, more: true }),
                _ => {}
            }
            self.screen = None;
            self.mouse_dig = false;
            self.mouse_use = false;
            self.place_pending = false;
            self.set_grab(false);
            if let Some(w) = &self.window {
                w.set_title(self.version.display_name());
            }
        }
    }

    /// Grava o jogo (level.dat) e todos os chunks alterados.
    fn save_game(&mut self) {
        self.last_save = Instant::now();
        let Some(dir) = self.save_dir.clone() else { return };
        let Some(p) = self.player.as_ref() else { return };
        let save = Save {
            seed: self.seed,
            time: self.world_time,
            cloud_ticks: self.cloud_ticks,
            player: p.state(),
            yaw: self.camera.yaw,
            pitch: self.camera.pitch,
            selected: self.inventory.selected,
            slots: self.inventory.slots,
            armor: self.inventory.armor,
            spawn: self.spawn,
            xp: self.xp,
        };
        save.write(&dir);
        let n = self.world.save();
        log::info!("jogo salvo ({n} chunks)");
    }

    fn menu_action(&mut self, action: Action) {
        match action {
            Action::OpenSelect => self.open_select(),
            Action::PlayWorld(folder) => {
                if let Some(info) = worlds::list(self.config.seed).into_iter().find(|w| w.folder == folder) {
                    self.play_world(info);
                }
            }
            Action::CreateWorld { name, seed, mode, features } => {
                let random = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| (d.as_nanos() as i64).wrapping_mul(0x5DEECE66D));
                let info = worlds::create(&name, worlds::seed_from_text(&seed, random), mode, features);
                self.play_world(info);
            }
            Action::DeleteWorld(folder) => {
                worlds::delete(&folder);
                self.open_select();
            }
            Action::RenameWorld(folder, name) => {
                worlds::rename(&folder, &name);
                self.open_select();
            }
            Action::ToTitle => {
                self.settings.save();
                self.save_game();
                self.go_to_title();
            }
            Action::SaveSign { pos, lines } => {
                self.world.set_sign(pos[0], pos[1], pos[2], lines);
                self.sign_clock = 0;
                self.close_menu();
            }
            Action::Resume => self.close_menu(),
            Action::Quit => {
                self.settings.save();
                self.save_game();
                self.quit = true;
            }
            Action::Changed => self.apply_settings(true),
            Action::None => {}
        }
    }

    fn open_screen(&mut self, kind: ContainerKind) {
        let screen = self.version.open_container(kind);
        self.show_screen(screen);
    }

    fn show_screen(&mut self, screen: Box<dyn Container>) {
        self.screen = Some(screen);
        self.set_grab(false);
        self.mouse_dig = false;
        self.place_pending = false;
    }

    /// Fecha a tela: o item da mão e a grade de criação são jogados ao mundo.
    fn close_screen(&mut self) {
        if let Some(mut screen) = self.screen.take() {
            for stack in screen.close() {
                self.throw_stack(stack);
            }
            self.set_grab(true);
        }
    }

    pub fn new(config: Config) -> Self {
        let version = crate::make_version(&config.version).unwrap_or_else(|| {
            log::error!("versão '{}' desconhecida (disponíveis: {:?}); usando 1.0", config.version, crate::available_versions());
            crate::make_version("1.0").expect("1.0")
        });
        let mut jar = config.jar.as_deref().and_then(|p| match Jar::open(p) {
            Ok(j) => Some(j),
            Err(e) => {
                log::warn!("jar não aberto ({e}); usando atlas de cores");
                None
            }
        });
        let atlas = version.build_atlas(jar.as_mut());
        let mob_models = version.mob_models();
        let mut mob_names: Vec<&str> = Vec::new();
        mob_names.push("environment/rain.png");
        mob_names.push("environment/snow.png");
        for m in &mob_models {
            mob_names.push(m.texture);
            if let Some((n, _)) = &m.overlay {
                mob_names.push(n);
            }
        }
        let version_mobs = version.new_mobs(config.seed);
        mob_names.push("gui/allitems.png");
        mob_names.push("mob/wolf_tame.png");
        mob_names.push("mob/wolf_angry.png");
        mob_names.push("item/xporb.png");
        mob_names.push("particles.png");
        let ui_assets = jar.as_mut().and_then(|j| UiAssets::load(j, &mob_names));
        if ui_assets.is_none() {
            log::warn!("texturas da interface (gui.png, icons.png, font/default.png, items.png) não encontradas: sem HUD");
        }
        let creative = std::env::var("MCRUST_CREATIVE").is_ok_and(|v| !v.is_empty() && v != "0");
        let mut inventory = Inventory::default();
        if creative {
            for (slot, block) in CREATIVE_HOTBAR.iter().enumerate() {
                inventory.slots[slot] = Some(ItemStack::new(*block, 64, 0));
            }
        }
        // MCRUST_GIVE="257:1,4:64": itens iniciais (id:quantidade[:dano]), para testar sem precisar juntar tudo
        if let Ok(list) = std::env::var("MCRUST_GIVE") {
            for spec in list.split(',') {
                let n: Vec<i32> = spec.split(':').filter_map(|v| v.trim().parse().ok()).collect();
                if let [id, count, rest @ ..] = n.as_slice() {
                    let mut stack = ItemStack::new(*id as u16, *count, rest.first().copied().unwrap_or(0));
                    inventory.add(&mut stack, version.items());
                }
            }
        }
        // o mundo de verdade é aberto depois (`open_world`): escolhido na tela inicial ou o último jogado
        let save_dir: Option<std::path::PathBuf> = None;
        let restore: Option<Save> = None;
        let seed = config.seed;
        if let Some(s) = &restore {
            inventory.slots = s.slots;
            inventory.armor = s.armor;
            inventory.selected = s.selected;
        }
        let drop_rng = JavaRandom::new(seed ^ 0x5DEECE66D);
        let dropped = version.new_dropped_items();
        let settings = Settings::load();
        ui::set_gui_scale_option(settings.gui_scale);
        let restore_for_camera: Option<Save> = None;
        let mut registry = version.registry();
        version.apply_graphics(&mut registry, settings.fancy);
        let fancy_applied = settings.fancy;
        let settings_smooth = settings.smooth_lighting;
        let mut world = World::new(version.world_height(), version.generator(seed));
        world.set_save_dir(save_dir.as_ref().map(|d| d.join("chunks")));
        log::info!("{} · seed {}{}", version.display_name(), seed, if restore.is_some() { " (mundo salvo)" } else { "" });
        let now = Instant::now();
        Self {
            config,
            version,
            registry,
            atlas,
            world,
            camera: {
                // MCRUST_PITCH=0.6 (radianos): olha para cima desde o início, para conferir o céu sem usar o mouse
                let mut c = Camera::new(Vec3::new(8.0, 100.0, 8.0));
                if let Some(s) = &restore_for_camera {
                    c.pos = Vec3::new(s.player.feet[0] as f32, s.player.feet[1] as f32 + 1.62, s.player.feet[2] as f32);
                    c.yaw = s.yaw;
                    c.pitch = s.pitch;
                }
                if let Some(p) = std::env::var("MCRUST_PITCH").ok().and_then(|v| v.parse::<f32>().ok()) {
                    c.pitch = p;
                }
                c
            },
            placed: false,
            meshed: HashSet::new(),
            player: None,
            walking: std::env::var("MCRUST_FLY").is_err(),
            tick_acc: 0.0,
            eye_prev: Vec3::ZERO,
            eye_cur: Vec3::ZERO,
            grabbed: false,
            mouse_dig: false,
            dig_was_down: false,
            place_pending: false,
            mouse_use: false,
            eating: 0,
            dead: false,
            spawn: restore.as_ref().map_or([8.5, 100.0, 8.5], |s| s.spawn),
            bed: None,
            sleep_timer: 0,
            world_time: std::env::var("MCRUST_TIME").ok().and_then(|v| v.parse().ok()).unwrap_or_else(|| restore.as_ref().map_or(0, |s| s.time)),
            stars: crate::skybox::Stars::new(),
            cloud_ticks: restore.as_ref().map_or(0.0, |s| s.cloud_ticks),
            tick_speed: std::env::var("MCRUST_TICK_SPEED").ok().and_then(|v| v.parse().ok()).unwrap_or(1).max(1),
            inventory,
            creative,
            drop_rng,
            dropped,
            mobs: version_mobs,
            xp: 0,
            orbs: Default::default(),
            boats: Default::default(),
            carts: Default::default(),
            splashes: Default::default(),
            signs: Vec::new(),
            sign_clock: 0,
            thrown: Default::default(),
            fishing: Default::default(),
            bow_ticks: 0,
            dead_at: None,
            weather: Default::default(),
            climate: HashMap::new(),
            bolts: Vec::new(),
            mob_models,
            settings,
            menu: None,
            slider: None,
            bob: Bob::default(),
            hand: crate::hand::Hand::default(),
            flames: crate::fx::Flames::default(),
            liquids: [crate::fx::LiquidKind::WaterStill, crate::fx::LiquidKind::WaterFlow, crate::fx::LiquidKind::LavaStill, crate::fx::LiquidKind::LavaFlow].into_iter().map(crate::fx::LiquidFx::new).collect(),
            world_folder: None,
            hardcore: false,
            particles: crate::particles::Particles::default(),
            dig_target: None,
            dig_ticks: 0,
            creative_dig_cd: 0,
            title: None,
            menu_clock: now,
            title_shown: false,
            flicker: 0.0,
            flicker_v: 0.0,
            frame_start: now,
            touch_ui: cfg!(target_os = "android") || std::env::var("MCRUST_TOUCH").is_ok_and(|v| !v.is_empty() && v != "0"),
            touch_cache: ((0, 0), 0.0, Vec::new()),
            sprint_on: false,
            ime_on: false,
            gens: None,
            meshes: None,
            mesh_ver: HashMap::new(),
            prof: [0.0; 4],
            touch_emulate: std::env::var("MCRUST_TOUCH").is_ok_and(|v| !v.is_empty() && v != "0"),
            fancy_applied,
            smooth_applied: settings_smooth,
            seed,
            save_dir,
            restore,
            last_save: now,
            quit: false,
            audio: crate::audio::Audio::new(),
            step_dist: 0.0,
            next_step: 1,
            screen: None,
            ui_assets,
            hit: None,
            title_clock: now,
            window: None,
            renderer: None,
            keys: HashSet::new(),
            touches: HashMap::new(),
            mouse_down: false,
            cursor: (0.0, 0.0),
            last: now,
            fps_clock: now,
            frames: 0,
        }
    }

    fn update(&mut self, dt: f32) {
        // --- movimento ---
        let (w, h) = self.renderer.as_ref().map(|r| r.size()).unwrap_or((1, 1));
        let mut forward = 0.0f32;
        let mut strafe = 0.0f32;
        let mut up = 0.0f32;
        let key = |k| self.keys.contains(&k);
        let bound = |which: usize| self.settings.key(which).is_some_and(|k| self.keys.contains(&k));
        let paused = self.menu.is_some();
        let blocked = self.screen.is_some() || self.dead || paused;
        if !blocked {
            if bound(key::FORWARD) { forward += 1.0 }
            if bound(key::BACK) { forward -= 1.0 }
            if bound(key::RIGHT) { strafe += 1.0 }
            if bound(key::LEFT) { strafe -= 1.0 }
            if bound(key::JUMP) { up += 1.0 }
            if bound(key::SNEAK) { up -= 1.0 }
        }
        let _ = (w, h);
        if self.walking && self.player.is_some() {
            // Modo andar: a física do jogo (20 tiques por segundo); `strafe` positivo do jogo é para a esquerda.
            let input = PlayerInput {
                forward: forward.clamp(-1.0, 1.0),
                strafe: (-strafe).clamp(-1.0, 1.0),
                jump: !blocked && bound(key::JUMP),
                sneak: !blocked && bound(key::SNEAK),
                sprint: key(KeyCode::ControlLeft),
                yaw_deg: 180.0 - self.camera.yaw.to_degrees(),
            };
            // só anda quando os chunks em volta existem, senão o jogador atravessaria o chão ainda não gerado
            let (pcx, pcz) = (self.camera.pos.x.floor() as i32 >> 4, self.camera.pos.z.floor() as i32 >> 4);
            let ready = (-1..=1).all(|dx| (-1..=1).all(|dz| self.world.has(pcx + dx, pcz + dz)));
            if ready {
                if !paused {
                    self.tick_acc += dt;
                } else {
                    self.tick_acc = 0.0;
                }
                // quebrar: botão do mouse ou dedo parado por mais de 0,25 s; colocar: clique direito ou toque curto
                let dig_down = !blocked && self.mouse_dig;
                let look = self.camera.forward();
                let look = [look.x as f64, look.y as f64, look.z as f64];
                let mut edits: Vec<([i32; 3], u16, u8)> = Vec::new();
                let mut explosions: Vec<([f64; 3], f32)> = Vec::new();
                let armor_pts = Self::armor_points(&self.inventory);
                let mut open_screen: Option<Box<dyn Container>> = None;
                let mut sign_editor: Option<[i32; 3]> = None;
                let mut died = false;
                if let Some(p) = self.player.as_mut() {
                    p.set_held(self.inventory.held().copied());
                    // o que o jogador está apontando agora (para o contorno e para o clique)
                    self.hit = p.pick(&self.world, look);
                    if self.place_pending {
                        self.place_pending = false;
                        // só itens que são blocos colocam algo; no modo sobrevivência a colocação gasta uma unidade da pilha
                        // jukebox (`aaj`): disco na mão toca (meta = id do disco − 2255); com disco dentro, o clique o devolve
                        if let Some(h) = self.hit {
                            if self.world.block(h.x, h.y, h.z) == 84 {
                                let meta = self.world.meta(h.x, h.y, h.z);
                                let held = self.inventory.held().copied();
                                if meta > 0 {
                                    edits.push(([h.x, h.y, h.z], 84, 0));
                                    self.audio.play_record(None, 1.0);
                                    self.dropped.spawn([h.x, h.y + 1, h.z], ItemStack::new(2255 + meta as u16, 1, 0), &mut self.drop_rng);
                                    self.hand.swing();
                                    self.mouse_use = false;
                                    self.hit = None;
                                } else if let Some(disc) = held.filter(|s| (2256..=2266).contains(&s.id)) {
                                    edits.push(([h.x, h.y, h.z], 84, (disc.id - 2255) as u8));
                                    const NAMES: [&str; 11] = ["13", "cat", "blocks", "chirp", "far", "mall", "mellohi", "stal", "strad", "ward", "11"];
                                    let vol = self.settings.music.max(self.settings.sound).max(0.01);
                                    self.audio.play_record(Some(NAMES[(disc.id - 2256) as usize]), vol);
                                    if !self.creative {
                                        self.inventory.take_one_held();
                                    }
                                    self.hand.swing();
                                    self.mouse_use = false;
                                    self.hit = None;
                                }
                            }
                        }
                        // carrinho: colocar num trilho, sentar, alimentar o de fornalha
                        {
                            let eye = p.eye();
                            if self.boats.riding.is_none() && self.carts.riding.is_none() {
                                if let Some((id, d)) = self.carts.pick(eye, look, 3.0) {
                                    let block_d = self.hit.map_or(f64::MAX, |h| ((h.x as f64 + 0.5 - eye[0]).powi(2) + (h.y as f64 + 0.5 - eye[1]).powi(2) + (h.z as f64 + 0.5 - eye[2]).powi(2)).sqrt() - 0.5);
                                    if d < block_d {
                                        let coal = self.inventory.held().is_some_and(|s| s.id == 263);
                                        let (_, ate) = self.carts.interact(id, eye, coal);
                                        if ate && !self.creative {
                                            self.inventory.take_one_held();
                                        }
                                        self.mouse_use = false;
                                        self.hit = None;
                                    }
                                }
                            }
                            if let (Some(h), Some(held)) = (self.hit, self.inventory.held().copied()) {
                                if matches!(held.id, crate::cart::CART_ITEM | crate::cart::FURNACE_CART_ITEM) && self.carts.place(&self.world, [h.x, h.y, h.z], held.id) {
                                    self.hand.swing();
                                    self.mouse_use = false;
                                    self.hit = None;
                                    if !self.creative {
                                        self.inventory.take_one_held();
                                    }
                                }
                            }
                        }
                        // barco: sentar no que está na mira, ou colocar um na água
                        {
                            let eye = p.eye();
                            let yaw = 180.0 - self.camera.yaw.to_degrees();
                            if self.boats.riding.is_none() {
                                if let Some((id, d)) = self.boats.pick(eye, look, 3.0) {
                                    let block_d = self.hit.map_or(f64::MAX, |h| ((h.x as f64 + 0.5 - eye[0]).powi(2) + (h.y as f64 + 0.5 - eye[1]).powi(2) + (h.z as f64 + 0.5 - eye[2]).powi(2)).sqrt() - 0.5);
                                    if d < block_d {
                                        self.boats.riding = Some(id);
                                        self.mouse_use = false;
                                        self.hit = None;
                                    }
                                }
                            }
                            if let Some(held) = self.inventory.held().copied() {
                                if held.id == crate::boat::BOAT_ITEM && self.boats.riding.is_none() && self.boats.place(&self.world, eye, look, yaw) {
                                    self.hand.swing();
                                    self.mouse_use = false;
                                    self.hit = None;
                                    if !self.creative {
                                        self.inventory.take_one_held();
                                    }
                                }
                            }
                        }
                        // vara de pesca (`hd.c`): lança o anzol, ou puxa a linha se ele já está fora
                        if let Some(held) = self.inventory.held().copied() {
                            if held.id == crate::fishing::ROD {
                                let eye = p.eye();
                                if self.fishing.cast_out() {
                                    let r = self.fishing.reel(eye);
                                    if let Some((at, v)) = r.fish {
                                        self.dropped.launch(at, v, ItemStack::new(crate::fishing::RAW_FISH, 1, 0), &mut self.drop_rng);
                                    }
                                    if r.wear > 0 && !self.creative {
                                        let sel = self.inventory.selected;
                                        if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                            if self.version.damage_tool(stack, r.wear) {
                                                self.inventory.slots[sel] = None;
                                            }
                                        }
                                    }
                                } else {
                                    self.audio.play("random.bow", 0.5, 0.4 / (self.drop_rng.next_float() * 0.4 + 0.8), None, self.settings.sound);
                                    let yaw = (-look[0]).atan2(look[2]).to_degrees() as f32;
                                    let pitch = (-look[1]).asin().to_degrees() as f32;
                                    self.fishing.cast(eye, yaw, pitch, &mut self.drop_rng);
                                }
                                self.hand.swing();
                                self.mouse_use = false;
                                self.hit = None;
                            }
                        }
                        // bola de neve e ovo: lançar (`aau`), gasta um e não coloca nada
                        if let Some(held) = self.inventory.held().copied() {
                            if matches!(held.id, crate::thrown::SNOWBALL | crate::thrown::EGG) {
                                let eye = p.eye();
                                self.thrown.throw(held.id, eye, look, &mut self.drop_rng);
                                self.audio.play("random.bow", 0.5, 0.4 / (self.drop_rng.next_float() * 0.4 + 0.8), None, self.settings.sound);
                                self.hand.swing();
                                self.mouse_use = false;
                                self.hit = None;
                                if !self.creative {
                                    self.inventory.take_one_held();
                                }
                            }
                        }
                        // clique direito num mob: tesoura na ovelha, balde vazio na vaca, osso, carne ou mão no lobo
                        let held_now = self.inventory.held().copied();
                        if !held_now.is_some_and(|h| matches!(h.id, crate::fishing::ROD | crate::thrown::SNOWBALL | crate::thrown::EGG | crate::boat::BOAT_ITEM | crate::cart::CART_ITEM | crate::cart::FURNACE_CART_ITEM | 261)) {
                            {
                                let eye = p.eye();
                                if let Some(u) = self.mobs.interact(eye, look, 3.0, held_now, &mut self.drop_rng) {
                                    self.hand.swing();
                                    self.mouse_use = false;
                                    self.hit = None;
                                    if u.consume && !self.creative {
                                        self.inventory.take_one_held();
                                    } else if let (false, Some(held)) = (self.creative, held_now) {
                                        let sel = self.inventory.selected;
                                        if let Some(new) = u.replace_held {
                                            if held.count <= 1 {
                                                self.inventory.slots[sel] = Some(new);
                                            } else {
                                                self.inventory.take_one_held();
                                                self.dropped.spawn([eye[0].floor() as i32, eye[1].floor() as i32, eye[2].floor() as i32], new, &mut self.drop_rng);
                                            }
                                        } else if u.wear {
                                            if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                                if self.version.damage_tool(stack, 1) {
                                                    self.inventory.slots[sel] = None;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // pó de osso (corante 15): faz crescer mudas, plantações e grama
                        if let (Some(h), Some(held)) = (self.hit, self.inventory.held().copied()) {
                            if held.id == 351 && held.damage == 15 {
                                let (ok, dirty) = self.world.bone_meal(h.x, h.y, h.z);
                                for key in dirty {
                                    self.meshed.remove(&key);
                                    *self.mesh_ver.entry(key).or_insert(0) += 1;
                                }
                                if ok {
                                    self.hand.swing();
                                    if !self.creative {
                                        self.inventory.take_one_held();
                                    }
                                    self.mouse_use = false;
                                }
                            }
                        }
                        // enxada e sementes: usar o item no bloco
                        let used = self.hit.zip(self.inventory.held().copied()).and_then(|(h, held)| {
                            let target = self.world.block(h.x, h.y, h.z);
                            let above = self.world.block(h.x, h.y + 1, h.z);
                            self.version.item_use(&held, target, h.face, above).map(|u| (h, u))
                        });
                        if let Some((h, u)) = used {
                            edits.push(([h.x, h.y + u.dy, h.z], u.block, u.meta));
                            self.hand.swing();
                            if !self.creative {
                                let sel = self.inventory.selected;
                                if u.consume {
                                    self.inventory.take_one_held();
                                } else if u.wear {
                                    if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                        if self.version.damage_tool(stack, 1) {
                                            self.inventory.slots[sel] = None;
                                        }
                                    }
                                }
                            }
                            self.mouse_use = false;
                        } else {
                        // botão direito numa mesa de trabalho (sem agachar) abre a tela em vez de colocar
                        let target = self.hit.map(|h| self.world.block(h.x, h.y, h.z));
                        let opens = target.and_then(|b| self.version.container_for_block(b)).filter(|_| !bound(key::SNEAK));
                        // portas, alçapões, bolo, cama e bloco musical respondem ao clique direito (sem agachar)
                        let daytime = self.version.sky(self.world_time, 0.0).sky_subtract < 4;
                        let hungry = p.status().food < 20;
                        // pedra e aço na dinamite: acende (o bloco some e vira uma dinamite acesa)
                        let ignite = self.hit.filter(|_| target == Some(46) && self.inventory.held().is_some_and(|s| s.id == 259));
                        if let Some(h) = ignite {
                            self.hand.swing();
                            for key in self.world.set_block_meta(h.x, h.y, h.z, 0, 0) {
                                self.meshed.remove(&key);
                                *self.mesh_ver.entry(key).or_insert(0) += 1;
                            }
                            self.mobs.spawn_kind(9, [h.x as f64 + 0.5, h.y as f64, h.z as f64 + 0.5], &mut self.drop_rng);
                            self.audio.play("fire.ignite", 1.0, 1.0, None, self.settings.sound);
                            if !self.creative {
                                let sel = self.inventory.selected;
                                if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                    if self.version.damage_tool(stack, 1) {
                                        self.inventory.slots[sel] = None;
                                    }
                                }
                            }
                        } else {
                        let usable = if bound(key::SNEAK) { None } else { self.hit.and_then(|h| self.version.use_block(&self.world, h.x, h.y, h.z, daytime, hungry)) };
                        if let (Some(u), Some(h)) = (usable, self.hit) {
                            self.hand.swing();
                            for (pos, id, meta) in u.edits {
                                for key in self.world.set_block_meta(pos[0], pos[1], pos[2], id, meta) {
                                    self.meshed.remove(&key);
                                    *self.mesh_ver.entry(key).or_insert(0) += 1;
                                }
                            }
                            if let Some((name, pitch)) = u.sound {
                                self.audio.play(name, 1.0, pitch, Some([h.x as f64 + 0.5, h.y as f64 + 0.5, h.z as f64 + 0.5]), self.settings.sound);
                            }
                            if let Some((heal, sat)) = u.eat {
                                p.eat(heal, sat);
                            }
                            if u.sleep && self.bed.is_none() {
                                // `vi.b(x, y, z)`: deita na cama (o contador começa do zero); a cama vira o ponto de nascimento ao acordar de manhã
                                self.bed = Some([h.x, h.y, h.z]);
                                self.sleep_timer = 0;
                                p.teleport([h.x as f64 + 0.5, h.y as f64 + 0.5625, h.z as f64 + 0.5]);
                            }
                        } else if opens.is_some() {
                            if let (Some(kind), Some(h)) = (opens, self.hit) {
                                // baú e fornalha têm o conteúdo no mundo; a mesa de trabalho é só a grade
                                open_screen = if matches!(kind, ContainerKind::Chest | ContainerKind::Furnace) { self.world.open_tile(h.x, h.y, h.z) } else { Some(self.version.open_container(kind)) };
                            }
                        } else if let (Some(h), Some(held)) = (self.hit, self.inventory.held().copied()) {
                            if let Some(mut block) = self.version.placed_block(&held) {
                                // placa na parede (68) quando o clique não foi no topo; no teto não cabe
                                if block == 63 && h.face != 1 {
                                    block = 68;
                                }
                                if let Some(pos) = p.place_position(&self.world, h, block).filter(|_| !(block == 68 && h.face == 0)) {
                                    if matches!(block, 63 | 68) {
                                        sign_editor = Some(pos);
                                    }
                                    edits.push((pos, block, self.version.place_meta(&held, h.face, 180.0 - self.camera.yaw.to_degrees())));
                                    self.hand.swing();
                                    if !self.creative {
                                        if held.id == 259 {
                                            // pedra e aço: não se gasta, desgasta
                                            let sel = self.inventory.selected;
                                            if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                                if self.version.damage_tool(stack, 1) {
                                                    self.inventory.slots[sel] = None;
                                                }
                                            }
                                            self.audio.play("fire.ignite", 1.0, self.drop_rng.next_float() * 0.4 + 0.8, Some([pos[0] as f64 + 0.5, pos[1] as f64 + 0.5, pos[2] as f64 + 0.5]), self.settings.sound);
                                        } else if matches!(held.id, 326 | 327) {
                                            // o balde esvazia (`ail.a`): vira o balde vazio
                                            let sel = self.inventory.selected;
                                            self.inventory.slots[sel] = Some(ItemStack::new(325, 1, 0));
                                        } else {
                                            self.inventory.take_one_held();
                                        }
                                    }
                                }
                            }
                        }
                        }
                        }
                    }
                    if dig_down && !self.dig_was_down {
                        self.hand.swing();
                        // um golpe em um mob na frente tem prioridade sobre quebrar o bloco (alcance 3, ou 5 no criativo)
                        let eye = p.eye();
                        let held = self.inventory.held().copied();
                        let block_d = self.hit.map_or(f64::MAX, |h| ((h.x as f64 + 0.5 - eye[0]).powi(2) + (h.y as f64 + 0.5 - eye[1]).powi(2) + (h.z as f64 + 0.5 - eye[2]).powi(2)).sqrt() - 0.5);
                        let reach = if self.creative { 5.0f64 } else { 3.0 }.min(block_d);
                        let damage = self.version.attack_damage(held.as_ref());
                        let boat_hit = self.boats.pick(eye, look, reach);
                        let cart_hit = self.carts.pick(eye, look, reach);
                        if let Some((id, _)) = cart_hit.filter(|c| boat_hit.is_none_or(|b| c.1 < b.1)) {
                            if let Some(ev) = self.carts.hit(id, damage) {
                                for (at, item, n) in ev.drops {
                                    for _ in 0..n {
                                        self.dropped.spawn([at[0].floor() as i32, at[1].floor() as i32, at[2].floor() as i32], ItemStack::new(item, 1, 0), &mut self.drop_rng);
                                    }
                                }
                            }
                        } else if let Some((id, _)) = boat_hit {
                            if let Some(ev) = self.boats.hit(id, damage) {
                                for (at, item, n) in ev.drops {
                                    for _ in 0..n {
                                        self.dropped.spawn([at[0].floor() as i32, at[1].floor() as i32, at[2].floor() as i32], ItemStack::new(item, 1, 0), &mut self.drop_rng);
                                    }
                                }
                            }
                        } else if self.mobs.attack(eye, look, reach, damage, &mut self.drop_rng).is_some() {
                            if !self.creative {
                                let sel = self.inventory.selected;
                                if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                    if (256..=294).contains(&stack.id) && self.version.damage_tool(stack, 1) {
                                        self.inventory.slots[sel] = None;
                                    }
                                }
                            }
                        } else if self.creative {
                            // criativo (`ahp`): o bloco some na hora, sem ferramenta nem dureza, e segurando quebra um a cada 5 tiques
                            if let Some(h) = self.hit {
                                edits.push(([h.x, h.y, h.z], 0, 0));
                                self.creative_dig_cd = 5;
                            }
                        } else {
                            if let Some(c) = p.dig_press(&self.world, self.hit) {
                            edits.push((c, 0, 0));
                        }
                        }
                    }
                    if !dig_down {
                        p.dig_release();
                    }
                    while self.tick_acc >= TICK {
                        let before = p.eye();
                        self.eye_prev = Vec3::new(before[0] as f32, before[1] as f32, before[2] as f32);
                        let mut tick_input = input;
                        // `vi.a()`: deitado, não anda; o contador sobe até 100 e, com todos dormindo 100 tiques, vira manhã (`ry.C()`)
                        if let Some(bed) = self.bed {
                            tick_input.forward = 0.0;
                            tick_input.strafe = 0.0;
                            tick_input.jump = false;
                            tick_input.sprint = false;
                            tick_input.sneak = false;
                            self.sleep_timer = (self.sleep_timer + 1).min(100);
                            let morning = self.sleep_timer >= 100;
                            if morning {
                                // `ry.C()` + `ry.I()`: o dia seguinte, sem chuva nem trovão; a cama vira o ponto de nascimento
                                self.world_time = (self.world_time / 24000 + 1) * 24000;
                                self.world.set_weather(false, false);
                                self.spawn = [bed[0] as f64 + 0.5, bed[1] as f64 + 1.0, bed[2] as f64 + 0.5];
                            }
                            if morning || input.sneak || self.world.block(bed[0], bed[1], bed[2]) != 26 {
                                // `vi.a(bool, bool, bool)`: levanta ao lado da cama (acordar antes da hora zera o contador)
                                if !morning {
                                    self.sleep_timer = 0;
                                }
                                self.bed = None;
                                let world = &self.world;
                                let free = |x: i32, y: i32, z: i32| world.block(x, y, z) == 0 && world.block(x, y + 1, z) == 0 && world.block(x, y - 1, z) != 0;
                                let mut at = [bed[0] as f64 + 0.5, bed[1] as f64 + 1.1, bed[2] as f64 + 0.5];
                                'find: for dx in -1..=1 {
                                    for dz in -1..=1 {
                                        if free(bed[0] + dx, bed[1], bed[2] + dz) {
                                            at = [(bed[0] + dx) as f64 + 0.5, bed[1] as f64 + 0.1, (bed[2] + dz) as f64 + 0.5];
                                            break 'find;
                                        }
                                    }
                                }
                                p.teleport(at);
                            } else {
                                p.teleport([bed[0] as f64 + 0.5, bed[1] as f64 + 0.5625, bed[2] as f64 + 0.5]);
                            }
                        } else if self.sleep_timer > 0 {
                            self.sleep_timer += 1;
                            if self.sleep_timer >= 110 {
                                self.sleep_timer = 0;
                            }
                        }
                        if self.boats.riding.is_some() || self.carts.riding.is_some() {
                            // sentado no barco: agachar desce (`vi.a(ia)`), e o jogador não anda sozinho
                            if input.sneak {
                                self.boats.riding = None;
                                self.carts.riding = None;
                            }
                            tick_input.sneak = false;
                            tick_input.jump = false;
                        }
                        p.tick(&self.world, &tick_input);
                        {
                            let v = p.velocity();
                            let ev = self.boats.tick(&self.world, self.version.as_ref(), if self.boats.riding.is_some() { v } else { [0.0; 3] }, &mut self.drop_rng);
                            for (at, sv) in ev.splashes {
                                self.splashes.spawn(at, sv, &mut self.drop_rng);
                            }
                            self.splashes.tick(&self.world, self.version.as_ref(), &mut self.drop_rng);
                            for (at, id, n) in ev.drops {
                                for _ in 0..n {
                                    self.dropped.spawn([at[0].floor() as i32, at[1].floor() as i32, at[2].floor() as i32], ItemStack::new(id, 1, 0), &mut self.drop_rng);
                                }
                            }
                            for c in ev.lilies {
                                edits.push((c, 0, 0));
                            }
                            let b = p.bounds();
                            let feet = [(b[0] + b[3]) / 2.0, b[1], (b[2] + b[5]) / 2.0];
                            let version = self.version.as_ref();
                            let cev = self.carts.tick(&self.world, version, Some(feet), &|id| version.opaque_cube(id));
                            if cev.push_player != [0.0; 3] {
                                p.push(cev.push_player);
                            }
                            for (at, id, n) in cev.drops {
                                for _ in 0..n {
                                    self.dropped.spawn([at[0].floor() as i32, at[1].floor() as i32, at[2].floor() as i32], ItemStack::new(id, 1, 0), &mut self.drop_rng);
                                }
                            }
                            if let Some(eye) = self.boats.rider_eye().or_else(|| self.carts.rider_eye()) {
                                p.teleport(eye);
                            }
                        }
                        {
                            if dig_down && self.hit.is_some() {
                                self.hand.swing();
                            }
                            // `dm.b`: enquanto quebra, a cada 4 tiques toca o som de passo do bloco (volume (v + 1) / 8, tom × 0,5)
                            match (dig_down && !self.creative, self.hit) {
                                (true, Some(hit)) => {
                                    let cell = [hit.x, hit.y, hit.z];
                                    if self.dig_target != Some(cell) {
                                        self.dig_target = Some(cell);
                                        self.dig_ticks = 0;
                                    }
                                    let id = self.world.block(hit.x, hit.y, hit.z);
                                    if id != 0 {
                                        let meta = self.world.meta(hit.x, hit.y, hit.z);
                                        self.particles.block_hit(cell, hit.face, id, meta, self.version.selection_box(id), &self.registry);
                                    }
                                    if self.dig_ticks % 4 == 0 && id != 0 {
                                        let s = self.version.block_sound(id);
                                        self.audio.play(s.step, (s.volume + 1.0) / 8.0, s.pitch * 0.5, Some([hit.x as f64 + 0.5, hit.y as f64 + 0.5, hit.z as f64 + 0.5]), self.settings.sound);
                                    }
                                    self.dig_ticks += 1;
                                }
                                _ => {
                                    self.dig_target = None;
                                    self.dig_ticks = 0;
                                }
                            }
                            let yaw = 180.0 - self.camera.yaw.to_degrees();
                            self.hand.tick(self.inventory.held().copied(), self.inventory.selected, yaw, -self.camera.pitch.to_degrees());
                        }
                        let after = p.eye();
                        self.eye_cur = Vec3::new(after[0] as f32, after[1] as f32, after[2] as f32);
                        if let Some(bed) = self.bed {
                            // deitado, os olhos ficam na altura do colchão (`vi.L = 0.2`)
                            self.eye_cur = Vec3::new(bed[0] as f32 + 0.5, bed[1] as f32 + 0.75, bed[2] as f32 + 0.5);
                            self.eye_prev = self.eye_cur;
                        }
                        self.bob.tick((after[0] - before[0]) as f32, (after[1] - before[1]) as f32, (after[2] - before[2]) as f32, p.on_ground(), !p.status().dead);
                        // passos: a cada 1 de distância andada (x 0,6), com o som do bloco debaixo (`ia.b`, `ia.a(x,y,z,id)`)
                        {
                            let sneaking = !blocked && bound(key::SNEAK);
                            let flat = (((after[0] - before[0]).powi(2) + (after[2] - before[2]).powi(2)) as f32).sqrt();
                            self.step_dist += flat * 0.6;
                            let bb = p.bounds();
                            let (fx, fz) = (((bb[0] + bb[3]) / 2.0).floor() as i32, ((bb[2] + bb[5]) / 2.0).floor() as i32);
                            let below = self.world.block(fx, (bb[1] - 0.2).floor() as i32, fz);
                            if !(sneaking && p.on_ground()) && self.step_dist > self.next_step as f32 && below > 0 {
                                self.next_step = self.step_dist as i32 + 1;
                                if !matches!(below, 8..=11) {
                                    let s = self.version.block_sound(below);
                                    self.audio.play(s.step, s.volume * 0.15, s.pitch, Some(p.eye()), self.settings.sound);
                                }
                            }
                        }
                        for ev in p.take_events() {
                            let r = |rng: &mut JavaRandom| rng.next_float() - rng.next_float();
                            match ev {
                                mcr_core::version::PlayerEvent::Hurt => self.audio.play("damage.hurtflesh", 1.0, r(&mut self.drop_rng) * 0.2 + 1.0, None, self.settings.sound),
                                mcr_core::version::PlayerEvent::FallSmall => self.audio.play("damage.fallsmall", 1.0, 1.0, None, self.settings.sound),
                                mcr_core::version::PlayerEvent::FallBig => self.audio.play("damage.fallbig", 1.0, 1.0, None, self.settings.sound),
                                mcr_core::version::PlayerEvent::Splash(v) => self.audio.play("random.splash", v, 1.0 + r(&mut self.drop_rng) * 0.4, None, self.settings.sound),
                            }
                        }
                        self.audio.tick_music(self.settings.music);
                        // `adt.d()`: a luz das tochas oscila um pouco (passeio aleatório amortecido)
                        self.flicker_v = (self.flicker_v + (self.drop_rng.next_double() - self.drop_rng.next_double()) as f32 * self.drop_rng.next_float() * self.drop_rng.next_float()) * 0.9;
                        self.flicker += (self.flicker_v - self.flicker) * 1.0;
                        self.dropped.tick(&self.world, &mut self.drop_rng);
                        self.particles.tick(&self.world, self.version.as_ref());
                        // as placas perto do jogador (texto e giro), renovadas uma vez por segundo
                        self.sign_clock -= 1;
                        if self.sign_clock <= 0 {
                            self.sign_clock = 20;
                            let (scx, scz) = ((self.camera.pos.x.floor() as i32) >> 4, (self.camera.pos.z.floor() as i32) >> 4);
                            self.signs = self.world.signs_near(scx, scz, 1).into_iter().map(|(p, l)| (p, self.world.block(p[0], p[1], p[2]), self.world.meta(p[0], p[1], p[2]), l)).collect();
                        }
                        {
                            let eye = p.eye();
                            let holding = self.inventory.held().is_some_and(|s| s.id == crate::fishing::ROD) && !self.dead;
                            let raining = self.weather.rain_next > 0.2;
                            let world = &self.world;
                            let ev = self.fishing.tick(world, self.version.as_ref(), eye, holding, &|x, y, z| raining && world.light(x, y, z).0 >= 15 && (y..y + 64).all(|yy| world.block(x, yy, z) == 0), &mut self.drop_rng);
                            for (name, vol, pitch, at) in ev.sounds {
                                self.audio.play(name, vol, pitch, Some(at), self.settings.sound);
                            }
                            for (at, v) in ev.splashes {
                                self.splashes.spawn(at, v, &mut self.drop_rng);
                            }
                            self.hand.rod_cast = self.fishing.cast_out();
                            if std::env::var("MCRUST_FISH").is_ok() && self.world_time % 20 == 0 {
                                if holding && !self.fishing.cast_out() {
                                    let l = self.camera.forward();
                                    self.fishing.cast(eye, (-l.x).atan2(l.z).to_degrees(), (-l.y).asin().to_degrees(), &mut self.drop_rng);
                                }
                                eprintln!("anzol: holding={holding} olho={eye:?} {:?}", self.fishing.hook.as_ref().map(|h| h.debug()));
                            }
                        }
                        for (name, at) in self.thrown.tick(&self.world, self.version.as_ref(), self.mobs.as_mut(), &mut self.drop_rng) {
                            self.audio.play(name, 0.4, 1.0, Some(at), self.settings.sound);
                        }
                        {
                            let b = p.bounds();
                            let got = self.orbs.tick(&self.world, self.version.as_ref(), Some([(b[0] + b[3]) / 2.0, b[1], (b[2] + b[5]) / 2.0]));
                            if got > 0 {
                                self.xp += got;
                                self.audio.play("random.orb", 0.1, 0.5 * ((self.drop_rng.next_float() - self.drop_rng.next_float()) * 0.7 + 1.8), None, self.settings.sound);
                            }
                        }
                        // texturas animadas (`aep`: o fogo), 20 vezes por segundo
                        self.flames.tick(&mut self.drop_rng);
                        if let Some(r) = self.renderer.as_ref() {
                            let px = self.atlas.image.width / 16;
                            for (i, tile) in [31u32, 47].into_iter().enumerate() {
                                let rgba = self.flames.pixels(i, px);
                                r.update_atlas((tile % 16) * px, (tile / 16) * px, px, px, &rgba);
                            }
                            // água e lava: a mesma imagem 16×16 em cada tile da área (as correntes cobrem 2×2)
                            for l in self.liquids.iter_mut() {
                                l.tick(&mut self.drop_rng);
                                let (tile, n) = l.tile();
                                let mut big = vec![0u8; (px * px * 4) as usize];
                                for y in 0..px {
                                    for x in 0..px {
                                        let s = (((x * 16 / px) + (y * 16 / px) * 16) * 4) as usize;
                                        let d = ((y * px + x) * 4) as usize;
                                        big[d..d + 4].copy_from_slice(&l.rgba()[s..s + 4]);
                                    }
                                }
                                for dy in 0..n {
                                    for dx in 0..n {
                                        let t = tile + dx + dy * 16;
                                        r.update_atlas((t % 16) * px, (t / 16) * px, px, px, &big);
                                    }
                                }
                            }
                        }
                        // o arco: segurar o botão direito puxa; soltar atira (`ahb`): velocidade 3 × força, força = (t² + 2t) / 3 com t = tiques / 20
                        {
                            let bow = self.inventory.held().is_some_and(|s| s.id == 261);
                            let has_arrow = self.creative || self.inventory.slots.iter().flatten().any(|s| s.id == 262);
                            if bow && has_arrow && !blocked && self.mouse_use {
                                self.bow_ticks += 1;
                                self.hand.bow_pull = self.bow_ticks;
                            } else if self.bow_ticks > 0 {
                                let t = self.bow_ticks as f32 / 20.0;
                                self.bow_ticks = 0;
                                self.hand.bow_pull = 0;
                                let f = ((t * t + t * 2.0) / 3.0).min(1.0);
                                if bow && has_arrow && f >= 0.1 {
                                    let look = self.camera.forward();
                                    let eye = p.eye();
                                    let speed = 3.0 * f as f64;
                                    let from = [eye[0] + look.x as f64 * 0.4, eye[1] - 0.1 + look.y as f64 * 0.4, eye[2] + look.z as f64 * 0.4];
                                    let spread = |rng: &mut JavaRandom| rng.next_gaussian() * 0.0075;
                                    let vel = [look.x as f64 * speed + spread(&mut self.drop_rng), look.y as f64 * speed + spread(&mut self.drop_rng), look.z as f64 * speed + spread(&mut self.drop_rng)];
                                    self.mobs.shoot(from, vel, &mut self.drop_rng);
                                    self.audio.play("random.bow", 1.0, 1.0 / (self.drop_rng.next_float() * 0.4 + 1.2) + f * 0.5, None, self.settings.sound);
                                    if !self.creative {
                                        for slot in self.inventory.slots.iter_mut() {
                                            if let Some(s) = slot {
                                                if s.id == 262 {
                                                    s.count -= 1;
                                                    if s.count <= 0 {
                                                        *slot = None;
                                                    }
                                                    break;
                                                }
                                            }
                                        }
                                        let sel = self.inventory.selected;
                                        if let Some(stack) = self.inventory.slots[sel].as_mut() {
                                            if self.version.damage_tool(stack, 1) {
                                                self.inventory.slots[sel] = None;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if self.world_time == 10 {
                            if std::env::var("MCRUST_BOAT").is_ok() {
                                let b = p.bounds();
                                self.boats.spawn_at([(b[0] + b[3]) / 2.0, b[1] + 1.0, (b[2] + b[5]) / 2.0 - 3.0]);
                            }
                            // MCRUST_MOBS="0,1,2,...": faz nascer mobs em fila à frente do jogador (para ver os modelos)
                            if let Ok(list) = std::env::var("MCRUST_MOBS") {
                                let b = p.bounds();
                                let (fx, fy, fz) = ((b[0] + b[3]) / 2.0, b[1], (b[2] + b[5]) / 2.0);
                                for (i, k) in list.split(',').filter_map(|s| s.trim().parse::<u8>().ok()).enumerate() {
                                    self.mobs.spawn_kind(k, [fx - 6.0 + (i as f64) * 1.7, fy + 2.0, fz - 3.5], &mut self.drop_rng);
                                }
                            }
                        }
                        {
                            let b = p.bounds();
                            let feet = [(b[0] + b[3]) / 2.0, b[1], (b[2] + b[5]) / 2.0];
                            p.set_armor(armor_pts);
                            let alive = !p.status().dead;
                            let difficulty = if self.hardcore { 3 } else { self.settings.difficulty };
                            {
                                let l = self.camera.forward();
                                let pumpkin = self.inventory.armor[3].is_some_and(|s| s.id == 86);
                                self.mobs.set_player_view(p.eye(), [l.x as f64, l.y as f64, l.z as f64], pumpkin);
                            }
                            self.mobs.tick(&self.world, alive.then_some(feet), difficulty, self.world_time, &mut self.drop_rng);
                            for ev in self.mobs.take_events() {
                                match ev {
                                    mcr_core::version::MobEvent::Sound { name, pos, volume, pitch } => self.audio.play(name, volume, pitch, Some(pos), self.settings.sound),
                                    mcr_core::version::MobEvent::Drop { pos, stack } => self.dropped.spawn([pos[0].floor() as i32, pos[1].floor() as i32, pos[2].floor() as i32], stack, &mut self.drop_rng),
                                    mcr_core::version::MobEvent::HurtPlayer { amount, from } => p.hurt(amount, from),
                                    mcr_core::version::MobEvent::Explode { pos, power } => explosions.push((pos, power)),
                                    mcr_core::version::MobEvent::Xp { amount, pos } => self.orbs.spawn(pos, amount, &mut self.drop_rng),
                                    mcr_core::version::MobEvent::Puff { pos, vel, heart } => self.splashes.spawn_puff(pos, vel, heart, &mut self.drop_rng),
                                    mcr_core::version::MobEvent::Portal { pos, vel } => self.splashes.spawn_portal(pos, vel, &mut self.drop_rng),
                                    mcr_core::version::MobEvent::SetBlock { pos, id, meta } => {
                                        for key in self.world.set_block_meta(pos[0], pos[1], pos[2], id, meta) {
                                            self.meshed.remove(&key);
                                            *self.mesh_ver.entry(key).or_insert(0) += 1;
                                        }
                                    }
                                }
                            }
                            let wear = p.take_armor_wear();
                            if wear > 0 {
                                for slot in self.inventory.armor.iter_mut() {
                                    if let Some(s) = slot {
                                        if self.version.damage_tool(s, wear) {
                                            *slot = None;
                                        }
                                    }
                                }
                            }
                        }
                        self.world_time += 1;
                        {
                            // o tempo: copia o estado, recolhe os raios (clarão, trovão) e toca a chuva
                            self.weather = self.world.weather();
                            for (name, at, vol, pitch) in self.world.take_sounds() {
                                self.audio.play(name, vol, pitch, Some(at), self.settings.sound);
                            }
                            for q in self.world.take_primed() {
                                self.mobs.spawn_kind(9, [q[0] as f64 + 0.5, q[1] as f64, q[2] as f64 + 0.5], &mut self.drop_rng);
                                self.audio.play("random.fuse", 1.0, 1.0, Some([q[0] as f64 + 0.5, q[1] as f64, q[2] as f64 + 0.5]), self.settings.sound);
                            }
                            for b in self.world.take_bolts() {
                                let pos = [b[0] as f64 + 0.5, b[1] as f64, b[2] as f64 + 0.5];
                                self.audio.play("ambient.weather.thunder", 3.0, 0.8 + self.drop_rng.next_float() * 0.2, Some(pos), self.settings.sound);
                                self.audio.play("random.explode", 2.0, 0.5, Some(pos), self.settings.sound);
                                self.bolts.push((crate::precip::bolt([b[0] as f32, b[1] as f32, b[2] as f32], (self.world_time as u32).wrapping_add(b[0] as u32), self.atlas.uv.get(66).copied().unwrap_or([0.0; 4])), 8));
                            }
                            for bolt in &mut self.bolts {
                                bolt.1 -= 1;
                            }
                            self.bolts.retain(|b| b.1 > 0);
                            let rain = self.weather.rain_next;
                            if rain > 0.2 && self.world_time % 24 == 0 {
                                let eye = p.eye();
                                if self.world.light(eye[0].floor() as i32, eye[1].floor() as i32, eye[2].floor() as i32).0 >= 15 {
                                    self.audio.play("ambient.weather.rain", 0.3 * rain, 1.0, None, self.settings.sound);
                                }
                            }
                        }
                        {
                            let mut ents: Vec<[f64; 4]> = { let b = p.bounds(); vec![[(b[0] + b[3]) / 2.0, b[1], (b[2] + b[5]) / 2.0, 0.0]] };
                            ents.extend(self.mobs.views(&self.world).iter().map(|m| [m.pos[0], m.pos[1], m.pos[2], 0.0]));
                            ents.extend(self.carts.positions().iter().map(|c| [c[0], c[1] - 0.35, c[2], 2.0]));
                            ents.extend(self.dropped.views().iter().map(|d| [d.pos[0], d.pos[1], d.pos[2], 1.0]));
                            self.world.set_entities(ents);
                        }
                        // ticks do mundo: líquidos, blocos que caem, tochas sem apoio...
                        // MCRUST_TICK_SPEED=N: N ticks de mundo por tique de jogo (acelera mudas, plantações e folhas para testar)
                        for _ in 0..self.tick_speed {
                            for key in self.world.tick(self.world_time, ((self.camera.pos.x.floor() as i32) >> 4, (self.camera.pos.z.floor() as i32) >> 4)) {
                                { self.meshed.remove(&key); *self.mesh_ver.entry(key).or_insert(0) += 1; }
                            }
                        }
                        self.cloud_ticks += 1.0;
                        // comer: segurar o botão direito 32 tiques com comida na mão (`agu`: 32 tiques; só se tem fome, ou a maçã dourada)
                        let food = self.inventory.held().and_then(|h| self.version.food_value(h));
                        match food {
                            Some((heal, sat, always)) if !blocked && self.mouse_use && !self.creative && (always || p.status().food < 20) => {
                                self.eating += 1;
                                // `vi.a()`: a cada 4 tiques dos últimos 25 da mordida, "random.eat"
                                let left = 32 - self.eating as i32;
                                if left <= 25 && left % 4 == 0 {
                                    self.audio.play("random.eat", 0.5, self.drop_rng.next_float() * 0.1 + 0.9, None, self.settings.sound);
                                }
                                if self.eating >= 32 {
                                    self.eating = 0;
                                    p.eat(heal, sat);
                                    self.audio.play("random.burp", 0.5, self.drop_rng.next_float() * 0.1 + 0.9, None, self.settings.sound);
                                    self.inventory.take_one_held();
                                }
                            }
                            _ => self.eating = 0,
                        }
                        if p.status().dead && !self.dead {
                            // morreu: tudo que carregava cai ao chão (`x.k()`), e a tela de fim de jogo aparece
                            self.dead = true;
                            self.dead_at = Some(Instant::now());
                            died = true;
                            let eye = p.eye();
                            let mut all: Vec<ItemStack> = self.inventory.slots.iter_mut().filter_map(|s| s.take()).collect();
                            all.extend(self.inventory.armor.iter_mut().filter_map(|s| s.take()));
                            for stack in all {
                                self.dropped.scatter(eye, stack, &mut self.drop_rng);
                            }
                        }
                        if !self.creative {
                            let n = self.dropped.collect(p.bounds(), &mut self.inventory, self.version.items());
                            for _ in 0..n {
                                // `ih.a(vi)`: "random.pop" agudo
                                let pitch = ((self.drop_rng.next_float() - self.drop_rng.next_float()) * 0.7 + 1.0) * 2.0;
                                self.audio.play("random.pop", 0.2, pitch, None, self.settings.sound);
                            }
                        }
                        if dig_down && self.creative {
                            if self.creative_dig_cd > 0 {
                                self.creative_dig_cd -= 1;
                            } else if let Some(h) = p.pick(&self.world, look) {
                                edits.push(([h.x, h.y, h.z], 0, 0));
                                self.creative_dig_cd = 5;
                            }
                        } else if dig_down {
                            let hit = p.pick(&self.world, look);
                            if let Some(c) = p.dig_hold(&self.world, hit) {
                                edits.push((c, 0, 0));
                            }
                        }
                        self.tick_acc -= TICK;
                    }
                    // desliza entre o tique anterior e o atual conforme o tempo que já passou dentro do tique
                    let alpha = (self.tick_acc / TICK).clamp(0.0, 1.0);
                    self.camera.pos = self.eye_prev.lerp(self.eye_cur, alpha);
                }
                self.dig_was_down = dig_down;
                if let Some(screen) = open_screen {
                    self.show_screen(screen);
                }
                if let Some(pos) = sign_editor {
                    self.open_menu(Menu::EditSign { pos, lines: Default::default(), line: 0 });
                }
                for (pos, power) in explosions {
                    self.explode(pos, power);
                }
                if died {
                    self.set_grab(false);
                }
                for (pos, id, new_meta) in edits {
                    // sons de quebrar (`dm.b`: `yy.bX.a()`) e de colocar (`uw.a`: `yy.bX.d()`), volume (v + 1) / 2 e tom x 0,8
                    {
                        let at = Some([pos[0] as f64 + 0.5, pos[1] as f64 + 0.5, pos[2] as f64 + 0.5]);
                        let old_block = self.world.block(pos[0], pos[1], pos[2]);
                        if id == 0 && old_block != 0 {
                            let old_meta = self.world.meta(pos[0], pos[1], pos[2]);
                            if old_block == 84 && old_meta > 0 {
                                // o jukebox solta o disco ao quebrar (`aaj.f`)
                                self.audio.play_record(None, 1.0);
                                self.dropped.spawn(pos, ItemStack::new(2255 + old_meta as u16, 1, 0), &mut self.drop_rng);
                            }
                            self.particles.block_broken(pos, old_block, old_meta, &self.registry);
                            let s = self.version.block_sound(old_block);
                            self.audio.play(s.dig, (s.volume + 1.0) / 2.0, s.pitch * 0.8, at, self.settings.sound);
                        } else if id != 0 {
                            let s = self.version.block_sound(id);
                            self.audio.play(s.step, (s.volume + 1.0) / 2.0, s.pitch * 0.8, at, self.settings.sound);
                        }
                    }
                    if id == 0 {
                        if let Some(p) = self.player.as_mut() {
                            p.block_broken();
                        }
                    }
                    // minérios dão experiência (`yy.g(ry, x, y, z, meta)`): carvão 0-2, lápis 2-5, redstone 1-5, diamante 3-7
                    if id == 0 && !self.creative {
                        let ore = self.world.block(pos[0], pos[1], pos[2]);
                        let gain = match ore {
                            16 => self.drop_rng.next_int_bound(3),
                            21 => 2 + self.drop_rng.next_int_bound(4),
                            73 | 74 => 1 + self.drop_rng.next_int_bound(5),
                            56 => 3 + self.drop_rng.next_int_bound(5),
                            _ => 0,
                        };
                        if gain > 0 {
                            self.orbs.spawn([pos[0] as f64 + 0.5, pos[1] as f64 + 0.5, pos[2] as f64 + 0.5], gain, &mut self.drop_rng);
                        }
                    }
                    // quebrar (id 0): cada unidade do que o bloco solta vira um item no chão; a ferramenta se desgasta
                    if id == 0 && !self.creative {
                        let old = self.world.block(pos[0], pos[1], pos[2]);
                        let old_meta = self.world.meta(pos[0], pos[1], pos[2]);
                        let held = self.inventory.held().copied();
                        if let Some(drop) = self.version.break_drop(old, old_meta, held.as_ref(), &mut self.drop_rng) {
                            for _ in 0..drop.count {
                                self.dropped.spawn(pos, ItemStack::new(drop.id, 1, drop.damage), &mut self.drop_rng);
                            }
                        }
                        let sel = self.inventory.selected;
                        if let Some(stack) = self.inventory.slots[sel].as_mut() {
                            if self.version.wear_tool(stack, old) {
                                // a ferramenta quebrou: "random.break"
                                self.audio.play("random.break", 0.8, 0.8 + self.drop_rng.next_float() * 0.4, None, self.settings.sound);
                                if stack.count <= 0 {
                                    self.inventory.slots[sel] = None;
                                }
                            }
                        }
                    }
                    for key in self.world.set_block_meta(pos[0], pos[1], pos[2], id, new_meta) {
                        { self.meshed.remove(&key); *self.mesh_ver.entry(key).or_insert(0) += 1; }
                    }
                }
                // o que saiu de baús e fornalhas desfeitos cai em pilhas de 10 a 30, como no original
                for (x, y, z, stack) in self.world.take_spills() {
                    let mut left = stack.count;
                    while left > 0 {
                        let n = (self.drop_rng.next_int_bound(21) + 10).min(left);
                        left -= n;
                        self.dropped.spawn([x, y, z], ItemStack::new(stack.id, n, stack.damage), &mut self.drop_rng);
                    }
                }
                // o que o mundo quebrou sozinho (tochas sem apoio, plantas sem solo, o que a água levou) solta os itens
                for (x, y, z, id, meta) in self.world.take_drops() {
                    let held = None;
                    if let Some(drop) = self.version.break_drop(id, meta, held, &mut self.drop_rng) {
                        for _ in 0..drop.count {
                            self.dropped.spawn([x, y, z], ItemStack::new(drop.id, 1, drop.damage), &mut self.drop_rng);
                        }
                    }
                }
            }
        } else {
            let speed = if key(KeyCode::ControlLeft) { 40.0 } else { 14.0 };
            let delta = self.camera.forward() * forward + self.camera.right() * strafe + Vec3::Y * up;
            self.camera.pos += delta * speed * dt;
        }

        // --- chunks ao redor ---
        let (ccx, ccz) = ((self.camera.pos.x.floor() as i32).div_euclid(CHUNK_W as i32), (self.camera.pos.z.floor() as i32).div_euclid(CHUNK_W as i32));
        let r = self.config.radius.unwrap_or_else(|| self.settings.render_radius());
        let mut wanted: Vec<(i32, i32)> = Vec::new();
        for dz in -(r + 1)..=(r + 1) {
            for dx in -(r + 1)..=(r + 1) {
                if dx * dx + dz * dz <= (r + 1) * (r + 1) {
                    wanted.push((ccx + dx, ccz + dz));
                }
            }
        }
        wanted.sort_by_key(|&(x, z)| (x - ccx).pow(2) + (z - ccz).pow(2));
        // chunks novos vêm de uma thread de geração: aqui só se pede (os mais perto primeiro) e se recolhe o que ficou pronto
        let t_gen = Instant::now();
        {
            let gens = self.gens.get_or_insert_with(|| GenPool::new(self.world.generator_handle()));
            for (cx, cz, chunk, climate) in gens.take() {
                if let Some(c) = climate {
                    self.climate.insert((cx, cz), c);
                }
                self.world.insert_generated(cx, cz, chunk);
                self.mobs.populate_chunk(&self.world, cx, cz);
            }
            for &(cx, cz) in &wanted {
                if gens.pending() >= GENERATE_PER_FRAME * 2 {
                    break;
                }
                if !self.world.has(cx, cz) && !gens.is_pending(cx, cz) {
                    gens.request(cx, cz);
                }
            }
        }
        self.prof[0] += t_gen.elapsed().as_secs_f32() * 1000.0;
        if !self.placed {
            // com mundo salvo, o jogador volta onde estava; senão nasce perto de (8, 8) no chunk 0
            let start = self.restore.as_ref().map(|s| s.player.feet);
            let (scx, scz) = start.map_or((0, 0), |f| ((f[0].floor() as i32) >> 4, (f[2].floor() as i32) >> 4));
            if let Some(s) = self.restore.take().filter(|_| self.world.chunk(scx, scz).is_some()) {
                let mut body = self.version.new_player(s.player.feet);
                body.restore(&s.player);
                body.set_creative(self.creative);
                body.set_difficulty(self.difficulty());
                let eye = body.eye();
                self.camera.pos = Vec3::new(eye[0] as f32, eye[1] as f32, eye[2] as f32);
                self.eye_prev = self.camera.pos;
                self.eye_cur = self.camera.pos;
                self.player = Some(body);
                self.placed = true;
            } else if self.restore.is_none() && let Some(c) = self.world.chunk(0, 0) {
                let top = c.top(8, 8).max(self.version.sea_level());
                self.camera.pos = Vec3::new(8.5, top as f32 + 4.0, 8.5);
                // o jogador nasce 2 blocos acima do topo e cai até o chão
                // MCRUST_SPAWN_HEIGHT=N: nasce N blocos mais alto (para testar o dano de queda)
                let extra: f64 = std::env::var("MCRUST_SPAWN_HEIGHT").ok().and_then(|v| v.parse().ok()).unwrap_or(0.0);
                let mut body = self.version.new_player([8.5, top as f64 + 2.0 + extra, 8.5]);
                body.set_creative(self.creative);
                body.set_difficulty(self.difficulty());
                self.spawn = [8.5, top as f64 + 2.0, 8.5];
                let eye = body.eye();
                self.camera.pos = Vec3::new(eye[0] as f32, eye[1] as f32, eye[2] as f32);
                self.eye_prev = self.camera.pos;
                self.eye_cur = self.camera.pos;
                self.player = Some(body);
                self.placed = true;
            }
        }
        // malhas: pedidas às threads de malha (com uma cópia dos 3×3 chunks) e enviadas à GPU quando ficam prontas
        let t_mesh = Instant::now();
        if self.renderer.is_some() {
            if self.meshes.is_none() {
                self.meshes = Some(MeshPool::new(self.registry.clone(), self.atlas.clone(), self.settings.smooth_lighting));
            }
            let versions = &self.mesh_ver;
            let ready = self.meshes.as_mut().unwrap().take(MESH_PER_FRAME, &|k| versions.get(&k).copied().unwrap_or(0));
            if let Some(renderer) = self.renderer.as_mut() {
                for (key, mesh) in ready {
                    renderer.set_chunk(key, &mesh);
                    self.meshed.insert(key);
                }
            }
            let pool = self.meshes.as_mut().unwrap();
            let mut asked = 0;
            for &(cx, cz) in &wanted {
                if asked >= MESH_PER_FRAME || pool.inflight() >= 12 {
                    break;
                }
                let inside = (cx - ccx).pow(2) + (cz - ccz).pow(2) <= r * r;
                let version = self.mesh_ver.get(&(cx, cz)).copied().unwrap_or(0);
                if !inside || self.meshed.contains(&(cx, cz)) || pool.busy((cx, cz), version) || !self.world.has(cx, cz) || !self.world.neighbors_loaded(cx, cz) {
                    continue;
                }
                pool.request((cx, cz), version, &self.world);
                asked += 1;
            }
        }
        self.prof[1] += t_mesh.elapsed().as_secs_f32() * 1000.0;
        // descarrega o que ficou longe
        let far: Vec<(i32, i32)> = self.world.loaded().filter(|&(x, z)| (x - ccx).pow(2) + (z - ccz).pow(2) > (r + 3) * (r + 3)).collect();
        for (x, z) in far {
            self.world.unload(x, z);
            self.invalidate((x, z));
            if let Some(renderer) = self.renderer.as_mut() {
                renderer.remove_chunk((x, z));
            }
        }
    }

    fn frame(&mut self) {
        let now = Instant::now();
        if self.title.is_some() {
            self.title_frame(now);
            return;
        }
        self.frame_start = now;
        self.audio.set_listener([self.camera.pos.x as f64, self.camera.pos.y as f64, self.camera.pos.z as f64]);
        let dt = (now - self.last).as_secs_f32().min(0.1);
        self.last = now;
        let t_update = Instant::now();
        self.update(dt);
        self.prof[2] += t_update.elapsed().as_secs_f32() * 1000.0;
        let crack = self.crack_vertices();
        let touch_btns = self.visible_touch_buttons();
        let hurt_tilt = self.hurt_matrix();
        let touch_dp = self.dp();
        let touch_pressed: Vec<bool> = {
            let n = self.touch_cache.2.len();
            (0..n).map(|i| self.touches.values().any(|t| t.kind == TouchKind::Button(i)) || (self.sprint_on && self.touch_cache.2[i].toggle)).collect()
        };
        if let Some(renderer) = self.renderer.as_mut() {
            let (w, h) = renderer.size();
            let outline = self.hit.map(|h| {
                let b = self.version.selection_box(self.world.block(h.x, h.y, h.z));
                [h.x as f64 + b[0], h.y as f64 + b[1], h.z as f64 + b[2], h.x as f64 + b[3], h.y as f64 + b[4], h.z as f64 + b[5]]
            });
            // HUD do jogo (se o jar trouxe as texturas); senão a mira de linhas
            let mut quads = Vec::new();
            if let Some(assets) = &self.ui_assets {
                let status = self.player.as_ref().map(|p| p.status());
                let state = HudState { creative: self.creative, xp: Self::xp_level(self.xp), armor: Self::armor_points(&self.inventory), inventory: &self.inventory, health: status.map_or(20, |s| s.health), food: status.map_or(20, |s| s.food), air: status.map_or(300, |s| s.air), underwater: status.is_some_and(|s| s.underwater), sleep: self.sleep_timer };
                ui::build(assets, w, h, &state, self.version.as_ref(), &self.atlas, &self.registry, &mut quads);
            }
            if let (Some(assets), true) = (&self.ui_assets, self.dead) {
                ui::build_death(assets, w, h, self.cursor, self.hardcore, self.xp, &mut quads);
            }
            if let (Some(assets), Some(screen)) = (&self.ui_assets, &self.screen) {
                ui::build_screen(assets, w, h, screen.as_ref(), &self.inventory, self.cursor, self.version.as_ref(), &self.atlas, &self.registry, &mut quads);
            }
            if let (Some(assets), false) = (&self.ui_assets, touch_btns.is_empty()) {
                let refs: Vec<(usize, &crate::touch::Btn)> = touch_btns.iter().map(|(i, b)| (*i, b)).collect();
                ui::build_touch_layout(assets, &refs, &touch_pressed, touch_dp, &mut quads);
            }
            if let (Some(assets), Some(menu)) = (&self.ui_assets, &self.menu) {
                let (gw, gh) = ui::gui_size(w, h);
                let (title, widgets) = menu::layout(menu, &self.settings, gw, gh);
                ui::build_menu(assets, w, h, title, &widgets, matches!(menu, Menu::Controls { .. }), self.cursor, true, &mut quads);
            }
            let partial = (self.tick_acc / TICK).clamp(0.0, 1.0);
            let mut entities = ui::dropped_draws(&self.dropped.views(), partial, self.camera.right(), self.version.as_ref(), &self.atlas, &self.registry);
            if let Some(assets) = &self.ui_assets {
                let world = &self.world;
                let eye = [self.camera.pos.x, self.camera.pos.y, self.camera.pos.z];
                entities.extend(assets.sign_text(&self.signs, eye, &|x, y, z| world.light(x, y, z)));
            }
            if let Some(assets) = &self.ui_assets {
                let mut views = self.mobs.views(&self.world);
                views.extend(self.boats.views(&self.world));
                views.extend(self.carts.views(&self.world));
                // mobs além de 96 blocos não são desenhados (o buffer de entidades é finito)
                let cam = self.camera.pos;
                views.retain(|v| (v.pos[0] - cam.x as f64).powi(2) + (v.pos[2] - cam.z as f64).powi(2) < 96.0 * 96.0);
                if std::env::var("MCRUST_BOAT").is_ok() && self.world_time % 40 == 0 {
                    let n = views.iter().filter(|v| v.kind == 16).count();
                    let built = crate::mobdraw::build(&views, &self.mob_models, self.version.as_ref(), 0.0, &|n| assets.mob_tex(n), &self.registry, &self.atlas);
                    eprintln!("barcos: {n}; textura {:?}; desenhos {:?}", assets.mob_tex("item/boat.png"), built.iter().map(|e| (e.tex, e.vertices.len())).collect::<Vec<_>>());
                }
                entities.extend(crate::mobdraw::build(&views, &self.mob_models, self.version.as_ref(), partial, &|n| assets.mob_tex(n), &self.registry, &self.atlas));
            }
            {
                let right = self.camera.right();
                let up = right.cross(self.camera.forward()).normalize_or_zero();
                let world = &self.world;
                entities.extend(self.splashes.draw(partial, right, up, self.ui_assets.as_ref().and_then(|a| a.mob_tex("particles.png")), &|x, y, z| world.light(x, y, z)));
                {
                    let eye = self.camera.pos;
                    let tip = crate::fishing::rod_tip([eye.x as f64, eye.y as f64, eye.z as f64], 180.0 - self.camera.yaw.to_degrees(), -self.camera.pitch.to_degrees());
                    entities.extend(self.fishing.draw(partial, right, up, tip, self.ui_assets.as_ref().and_then(|a| a.mob_tex("particles.png")), &|x, y, z| world.light(x, y, z)));
                }
                entities.extend(self.thrown.draw(partial, right, up, self.version.as_ref(), crate::ui::ITEMS_TEX, &|x, y, z| world.light(x, y, z)));
                entities.extend(self.orbs.draw(partial, right, up, self.ui_assets.as_ref().and_then(|a| a.mob_tex("item/xporb.png")), &|x, y, z| world.light(x, y, z)));
                entities.extend(self.particles.draw(partial, right, up, &self.atlas, &|x, y, z| world.light(x, y, z)));
            }
            let rain = self.weather.rain + (self.weather.rain_next - self.weather.rain) * partial;
            let thunder = self.weather.thunder + (self.weather.thunder_next - self.weather.thunder) * partial;
            let mut sky = self.version.sky_weather(self.world_time, partial, rain, thunder);
            if self.weather.flash > 0 {
                // o clarão do raio: céu e névoa quase brancos
                for c in sky.sky_color.iter_mut().chain(sky.fog_color.iter_mut()) {
                    *c = *c * 0.3 + 0.7;
                }
            }
            if let Some(assets) = &self.ui_assets {
                let eye = self.camera.pos;
                let sky_l = self.world.light(eye.x.floor() as i32, eye.y.floor() as i32, eye.z.floor() as i32);
                entities.extend(crate::precip::build(&self.world, &self.registry, &self.climate, eye, partial, self.world_time, rain, self.settings.fancy, assets.mob_tex("environment/rain.png"), assets.mob_tex("environment/snow.png"), [sky_l.0 as f32, sky_l.1 as f32]));
            }
            for b in &self.bolts {
                entities.push(mcr_render::EntityDraw { tex: 0, vertices: b.0.clone() });
            }
            let mut sky_draws = crate::skybox::build(&sky, self.camera.pos, &self.stars, self.ui_assets.is_some());
            if self.settings.clouds && self.ui_assets.is_some() {
                sky_draws.push(crate::skybox::clouds(&sky, self.camera.pos, self.cloud_ticks + partial, self.settings.fancy));
            }
            let lightmap_vec = self.version.lightmap(self.world_time, self.settings.gamma, self.flicker);
            let mut lightmap = [[0.0f32; 4]; 256];
            for (dst, src) in lightmap.iter_mut().zip(lightmap_vec.iter()) {
                *dst = *src;
            }
            let fog_end = self.settings.fog_end();
            let scene = mcr_render::Scene { fog: sky.fog_color, fog_start: fog_end * 0.25, fog_end, lightmap: &lightmap, sky: &sky_draws, crack: &crack };
            let bob = if self.settings.bob_view && self.walking { self.bob.matrix(partial) } else { glam::Mat4::IDENTITY };
            let bob = hurt_tilt * bob;
            // a mão: projeção própria (70°, ou 60° debaixo d'água), balanço da câmera e a luz de onde o jogador está
            let hand_draws = if self.ui_assets.is_some() && !self.dead {
                let (lx, ly, lz) = (self.camera.pos.x.floor() as i32, self.camera.pos.y.floor() as i32, self.camera.pos.z.floor() as i32);
                let (sky_l, block_l) = self.world.light(lx, ly, lz);
                let yaw = 180.0 - self.camera.yaw.to_degrees();
                Some(self.hand.draw(partial, yaw, -self.camera.pitch.to_degrees(), [sky_l as f32, block_l as f32], self.version.as_ref(), &self.atlas, &self.registry))
            } else {
                None
            };
            let wet = self.player.as_ref().is_some_and(|p| p.status().underwater);
            let hand_vp = crate::camera::hand_projection(w as f32 / h as f32, if wet { 60.0 } else { 70.0 }) * bob;
            let hand = hand_draws.as_deref().map(|d| (hand_vp, d));
            let t_render = Instant::now();
            renderer.render(self.camera.view_proj(w as f32 / h as f32, self.settings.fov_degrees(), bob), &scene, &mcr_render::Overlay { outline, crosshair: self.ui_assets.is_none(), hide_world: false }, &entities, hand, &quads);
            self.prof[3] += t_render.elapsed().as_secs_f32() * 1000.0;
        }
        self.frames += 1;
        if now.duration_since(self.title_clock).as_secs_f32() > 0.25 {
            self.title_clock = now;
            if let Some(w) = &self.window {
                let name = self.inventory.held().and_then(|s| self.registry.get(s.id)).map(|b| b.name).unwrap_or("mão vazia");
                let dig = self.player.as_ref().map(|p| p.dig_progress()).unwrap_or(0.0);
                let grab = if self.grabbed { "" } else { " · clique para capturar o mouse" };
                let mode = if self.creative { "criativo" } else { "sobrevivência" };
                w.set_title(&format!("Minecraft 1.0 (Rust) · {mode} · [{}] {name}{}{grab}", self.inventory.selected + 1, if dig > 0.0 { format!(" · quebrando {:.0}%", dig * 100.0) } else { String::new() }));
            }
        }
        if now.duration_since(self.fps_clock).as_secs_f32() >= 2.0 {
            let n = self.frames.max(1) as f32;
            log::info!("{:.0} fps · {} chunks · pos {:.0},{:.0},{:.0} · por quadro: gerar {:.1} ms, malhar {:.1} ms, atualizar {:.1} ms, desenhar {:.1} ms", self.frames as f32 / now.duration_since(self.fps_clock).as_secs_f32(), self.meshed.len(), self.camera.pos.x, self.camera.pos.y, self.camera.pos.z, self.prof[0] / n, self.prof[1] / n, self.prof[2] / n, self.prof[3] / n);
            self.prof = [0.0; 4];
            self.frames = 0;
            self.fps_clock = now;
        }
        // limite de FPS das opções (Max FPS não limita além da sincronia vertical)
        if self.settings.fps_limit > 0 {
            let spent = self.frame_start.elapsed().as_secs_f32();
            let target = self.settings.frame_time();
            if spent < target {
                std::thread::sleep(std::time::Duration::from_secs_f32(target - spent));
            }
        }
    }
}

impl App {
    /// Um dedo na tela: nos menus e telas é um clique (toque longo nas telas = botão direito); no jogo, andar, olhar, quebrar e colocar,
    /// mais os botões de pausa, inventário, pulo e agachar e a barra de itens.
    fn touch(&mut self, t: winit::event::Touch) {
        self.touch_ui = true;
        self.pointer(t.id, t.phase, (t.location.x as f32, t.location.y as f32));
    }

    /// A densidade da tela (dp): os tamanhos do layout de toque são em dp. `MCRUST_TOUCH_DP` força um valor (para ver no desktop).
    fn dp(&self) -> f32 {
        std::env::var("MCRUST_TOUCH_DP").ok().and_then(|v| v.parse().ok()).unwrap_or_else(|| self.window.as_ref().map_or(1.0, |w| w.scale_factor() as f32)).max(1.0)
    }

    /// Os botões do layout para o tamanho atual da janela (guardados até o tamanho ou a densidade mudarem).
    fn touch_layout(&mut self) -> Vec<crate::touch::Btn> {
        let Some((w, h)) = self.renderer.as_ref().map(|r| r.size()) else { return Vec::new() };
        let dp = self.dp();
        if self.touch_cache.0 != (w, h) || self.touch_cache.1 != dp {
            self.touch_cache = ((w, h), dp, crate::touch::layout(w as f32, h as f32, dp));
        }
        self.touch_cache.2.clone()
    }

    /// Os botões que aparecem agora e que dá para tocar: no jogo os do layout; com o inventário aberto só o Esc e o E; nos menus nenhum.
    fn visible_touch_buttons(&mut self) -> Vec<(usize, crate::touch::Btn)> {
        if !self.touch_ui || self.menu.is_some() || self.dead || self.title.is_some() {
            return Vec::new();
        }
        let in_screen = self.screen.is_some();
        self.touch_layout().into_iter().enumerate().filter(|(_, b)| crate::touch::visible(b, true, in_screen)).collect()
    }

    /// O botão (do mais de cima para o mais de baixo) sob o ponto.
    fn touch_hit(&mut self, p: (f32, f32)) -> Option<usize> {
        self.visible_touch_buttons().into_iter().rev().find(|(_, b)| b.contains(p)).map(|(i, _)| i)
    }

    /// Apertou o botão `i`: manda as teclas do layout (GLFW): -3 ataca, -4 usa, -9 abre o menu, o resto vira tecla do jogo.
    fn touch_press(&mut self, i: usize) {
        let Some(b) = self.touch_layout().get(i).cloned() else { return };
        for &k in &b.keys {
            match k {
                -3 => self.mouse_dig = true,
                -4 => {
                    self.mouse_use = true;
                    self.place_pending = true;
                }
                -9 => self.open_menu(Menu::Pause),
                c => {
                    if let Some(code) = crate::touch::glfw_key(c) {
                        if b.toggle {
                            self.sprint_on = !self.sprint_on;
                            self.key_event(code, self.sprint_on, false, None);
                        } else {
                            self.key_event(code, true, false, None);
                        }
                    }
                }
            }
        }
    }

    fn touch_release(&mut self, i: usize) {
        let Some(b) = self.touch_layout().get(i).cloned() else { return };
        for &k in &b.keys {
            match k {
                -3 => self.mouse_dig = false,
                -4 => self.mouse_use = false,
                -9 => {}
                c => {
                    if let (Some(code), false) = (crate::touch::glfw_key(c), b.toggle) {
                        self.key_event(code, false, false, None);
                    }
                }
            }
        }
    }

    /// Um dedo (ou o mouse, com `MCRUST_TOUCH`): toca os botões, escolhe na barra, olha arrastando e clica nos menus e telas.
    fn pointer(&mut self, id: u64, phase: TouchPhase, p: (f32, f32)) {
        let Some((width, height)) = self.renderer.as_ref().map(|r| r.size()) else { return };
        let in_menu = self.menu.is_some() || self.dead || self.screen.is_some();
        match phase {
            TouchPhase::Started => {
                let kind = if let Some(i) = self.touch_hit(p) {
                    self.touch_press(i);
                    TouchKind::Button(i)
                } else if in_menu {
                    // menus: o toque é um clique esquerdo imediato; telas de inventário agem ao soltar
                    self.on_cursor(p);
                    if self.screen.is_none() {
                        self.mouse_button(true, MouseButton::Left);
                    }
                    TouchKind::Ui
                } else if let Some(slot) = ui::hotbar_slot_at(width, height, p) {
                    self.inventory.selected = slot.min(8);
                    TouchKind::Ui
                } else {
                    TouchKind::Look
                };
                self.touches.insert(id, Touch { start: p, last: p, since: Instant::now(), moved: false, kind });
            }
            TouchPhase::Moved => {
                if in_menu {
                    self.on_cursor(p);
                }
                let Some(kind) = self.touches.get(&id).map(|t| t.kind) else { return };
                match kind {
                    TouchKind::Button(i) => {
                        // as setas deixam o dedo escorregar de uma para a outra sem soltar
                        let swipe = self.touch_layout().get(i).is_some_and(|b| b.swipe);
                        if swipe && !self.touch_layout()[i].contains(p) {
                            if let Some(j) = self.touch_hit(p).filter(|j| self.touch_layout()[*j].swipe) {
                                self.touch_release(i);
                                self.touch_press(j);
                                if let Some(t) = self.touches.get_mut(&id) {
                                    t.kind = TouchKind::Button(j);
                                }
                            }
                        }
                    }
                    TouchKind::Look => {
                        if let Some(touch) = self.touches.get_mut(&id) {
                            let (dx, dy) = (p.0 - touch.last.0, p.1 - touch.last.1);
                            let invert = if self.settings.invert_y { -1.0 } else { 1.0 };
                            let k = self.settings.mouse_degrees_per_pixel().to_radians() * 2.0;
                            self.camera.look(-dx * k, -dy * k * invert);
                            let (sx, sy) = (p.0 - touch.start.0, p.1 - touch.start.1);
                            if sx * sx + sy * sy > 12.0 * 12.0 {
                                touch.moved = true;
                            }
                        }
                    }
                    TouchKind::Ui => {}
                }
                if let Some(t) = self.touches.get_mut(&id) {
                    t.last = p;
                }
            }
            TouchPhase::Ended | TouchPhase::Cancelled => {
                let Some(touch) = self.touches.remove(&id) else { return };
                match touch.kind {
                    TouchKind::Button(i) => self.touch_release(i),
                    TouchKind::Ui => {
                        if self.menu.is_some() || self.dead {
                            self.on_cursor(p);
                            self.mouse_button(false, MouseButton::Left);
                        } else if self.screen.is_some() && phase == TouchPhase::Ended {
                            // tela de inventário: toque = esquerdo, toque longo = direito
                            self.on_cursor(p);
                            let long = touch.since.elapsed().as_secs_f32() > 0.45;
                            self.mouse_button(true, if long { MouseButton::Right } else { MouseButton::Left });
                        }
                    }
                    TouchKind::Look => {}
                }
            }
        }
    }

    /// O cursor (ou o dedo) mudou de lugar: arrastar um controle deslizante dos menus.
    fn on_cursor(&mut self, pos: (f32, f32)) {
        self.cursor = pos;
        // arrastando um controle deslizante
        if let (Some(id), Some(menu), Some((w, h))) = (self.slider, self.menu.clone(), self.renderer.as_ref().map(|r| r.size())) {
            let (gw, gh) = ui::gui_size(w, h);
            let (_, widgets) = menu::layout(&menu, &self.settings, gw, gh);
            if let Some(wd) = widgets.iter().find(|x| x.id == id) {
                let f = ui::slider_fraction(w, h, wd, self.cursor);
                if menu::drag(&menu, &mut self.settings, id, f) {
                    self.apply_settings(false);
                }
            }
        }
    }

    /// Um botão do mouse (ou um toque, que vira clique nas telas): nos menus e telas é um clique; no jogo, quebrar, usar e capturar o mouse.
    fn mouse_button(&mut self, pressed: bool, button: MouseButton) {
        if self.dead {
            if pressed && button == MouseButton::Left {
                if let Some((w, h)) = self.renderer.as_ref().map(|r| r.size()) {
                    if ui::respawn_button_hit(w, h, self.cursor) {
                        self.respawn();
                    }
                }
            }
            return;
        }
        if self.menu.is_some() {
            // lista de mundos: clicar marca a linha; clicar de novo no marcado joga (`xz`: duplo clique)
            if pressed && button == MouseButton::Left {
                let size = self.renderer.as_ref().map(|r| r.size());
                let mut play = None;
                let mut handled = false;
                if let (Some(Menu::SelectWorld { worlds, selected, scroll }), Some((w, h))) = (self.menu.as_mut(), size) {
                    if let Some(row) = ui::world_row_at(w, h, self.cursor, worlds.len(), *scroll) {
                        handled = true;
                        if *selected == Some(row) {
                            play = worlds.get(row).cloned();
                        } else {
                            *selected = Some(row);
                        }
                    }
                }
                if let Some(info) = play {
                    self.play_world(info);
                }
                if handled {
                    return;
                }
            }
            if button == MouseButton::Left {
                if let (Some(menu), Some((w, h))) = (self.menu.clone(), self.renderer.as_ref().map(|r| r.size())) {
                    let (gw, gh) = ui::gui_size(w, h);
                    let (_, widgets) = menu::layout(&menu, &self.settings, gw, gh);
                    if pressed {
                        if let Some(i) = ui::widget_at(w, h, &widgets, self.cursor) {
                            let wd = widgets[i].clone();
                            if wd.slider.is_some() {
                                self.slider = Some(wd.id);
                                let f = ui::slider_fraction(w, h, &wd, self.cursor);
                                if menu::drag(&menu, &mut self.settings, wd.id, f) {
                                    self.apply_settings(false);
                                }
                            } else {
                                self.audio.play_ui("random.click", 1.0, 1.0, self.settings.sound);
                                let mut m = menu;
                                let action = menu::press(&mut m, &mut self.settings, wd.id);
                                if self.title.is_some() && m == Menu::Pause {
                                    m = Menu::Title; // "Done" das opções volta ao menu principal
                                }
                                if action != Action::Resume {
                                    self.menu = Some(m);
                                }
                                self.menu_action(action);
                            }
                        }
                    } else if self.slider.take().is_some() {
                        self.apply_settings(true);
                    }
                }
            }
            return;
        }
        if self.screen.is_some() {
            // tela aberta: o clique vai para o espaço sob o cursor (shift = mover rápido)
            if pressed {
                let btn = match button {
                    MouseButton::Left => Some(0u8),
                    MouseButton::Right => Some(1u8),
                    _ => None,
                };
                if let (Some(btn), Some((w, h))) = (btn, self.renderer.as_ref().map(|r| r.size())) {
                    let shift = self.keys.contains(&KeyCode::ShiftLeft) || self.keys.contains(&KeyCode::ShiftRight);
                    let mut thrown = None;
                    if let Some(screen) = self.screen.as_mut() {
                        let slot = ui::slot_at(w, h, screen.as_ref(), &self.inventory, self.cursor);
                        thrown = screen.click(slot, btn, shift, &mut self.inventory);
                    }
                    if let Some(stack) = thrown {
                        self.throw_stack(stack);
                    }
                }
            }
            return;
        }
        match button {
            MouseButton::Left => {
                if pressed && !self.grabbed {
                    self.set_grab(true);
                } else {
                    self.mouse_dig = pressed && self.grabbed;
                }
            }
            MouseButton::Right => {
                self.mouse_use = pressed && self.grabbed;
                if pressed && self.grabbed {
                    self.place_pending = true;
                }
            }
            _ => {}
        }
    }
}

impl ApplicationHandler for App {
    fn resumed(&mut self, el: &ActiveEventLoop) {
        if self.window.is_some() {
            return;
        }
        let window = match el.create_window(Window::default_attributes().with_title(self.version.display_name())) {
            Ok(w) => Arc::new(w),
            Err(e) => {
                log::error!("janela: {e}");
                el.exit();
                return;
            }
        };
        match Renderer::new(window.clone(), &self.atlas) {
            Ok(mut r) => {
                if let Some(assets) = &self.ui_assets {
                    r.set_ui_textures(&assets.textures());
                }
                self.renderer = Some(r);
                self.reset_meshes(); // as malhas da GPU são recriadas
            }
            Err(e) => {
                log::error!("renderizador: {e}");
                el.exit();
                return;
            }
        }
        window.request_redraw();
        self.window = Some(window);
        if !self.title_shown {
            self.title_shown = true;
            if self.ui_assets.is_some() && std::env::var("MCRUST_NO_TITLE").map_or(true, |v| v.is_empty() || v == "0") {
                self.go_to_title();
            } else {
                self.open_default_world();
            }
        }
    }

    fn suspended(&mut self, _el: &ActiveEventLoop) {
        self.save_game();
        // No Android a superfície some quando o app vai para o fundo.
        self.renderer = None;
        self.window = None;
    }

    fn window_event(&mut self, el: &ActiveEventLoop, _id: WindowId, event: WindowEvent) {
        match event {
            WindowEvent::CloseRequested => {
                self.save_game();
                el.exit();
            }
            WindowEvent::Resized(size) => {
                if let Some(r) = self.renderer.as_mut() {
                    r.resize(size.width, size.height);
                }
            }
            WindowEvent::RedrawRequested => self.frame(),
            WindowEvent::KeyboardInput { event, .. } => {
                use winit::keyboard::{Key, NamedKey};
                // o botão Voltar do Android é o Esc
                let back = matches!(event.logical_key, Key::Named(NamedKey::BrowserBack | NamedKey::GoBack)) || event.physical_key == PhysicalKey::Code(KeyCode::BrowserBack);
                let code = if back { Some(KeyCode::Escape) } else if let PhysicalKey::Code(c) = event.physical_key { Some(c) } else { None };
                if let Some(code) = code {
                    self.key_event(code, event.state == ElementState::Pressed, event.repeat, event.text.as_ref().map(|s| s.to_string()));
                }
            }
            WindowEvent::MouseInput { state, button, .. } => {
                if self.touch_emulate && button == MouseButton::Left {
                    let phase = if state == ElementState::Pressed { TouchPhase::Started } else { TouchPhase::Ended };
                    self.pointer(u64::MAX, phase, self.cursor);
                } else {
                    self.mouse_button(state == ElementState::Pressed, button);
                }
            }
            WindowEvent::MouseWheel { delta, .. } => {
                let step = match delta {
                    winit::event::MouseScrollDelta::LineDelta(_, y) => y,
                    winit::event::MouseScrollDelta::PixelDelta(p) => p.y as f32 / 40.0,
                };
                if step != 0.0 {
                    if let (Some(Menu::SelectWorld { worlds, scroll, .. }), Some((w, h))) = (self.menu.as_mut(), self.renderer.as_ref().map(|r| r.size())) {
                        let cap = ui::world_list_capacity(w, h);
                        let max = worlds.len().saturating_sub(cap);
                        *scroll = if step > 0.0 { scroll.saturating_sub(1) } else { (*scroll + 1).min(max) };
                        return;
                    }
                    if let Some(screen) = self.screen.as_mut() {
                        screen.scroll(step.signum() as i32);
                        return;
                    }
                    self.inventory.scroll(step.signum() as i32);
                }
            }
            WindowEvent::CursorMoved { position, .. } => {
                self.on_cursor((position.x as f32, position.y as f32));
                if self.touch_emulate && self.touches.contains_key(&u64::MAX) {
                    self.pointer(u64::MAX, TouchPhase::Moved, self.cursor);
                }
            }
            WindowEvent::Ime(winit::event::Ime::Commit(text)) => {
                if let Some(m) = self.menu.as_mut() {
                    for ch in text.chars() {
                        menu::type_char(m, ch);
                    }
                }
            }
            WindowEvent::Touch(t) => self.touch(t),
            _ => {}
        }
    }

    fn device_event(&mut self, _el: &ActiveEventLoop, _id: winit::event::DeviceId, event: winit::event::DeviceEvent) {
        if let winit::event::DeviceEvent::MouseMotion { delta } = event {
            if self.grabbed {
                let k = self.settings.mouse_degrees_per_pixel().to_radians();
                let invert = if self.settings.invert_y { -1.0 } else { 1.0 };
                self.camera.look(-(delta.0 as f32) * k, -(delta.1 as f32) * k * invert);
            }
        }
    }

    fn about_to_wait(&mut self, el: &ActiveEventLoop) {
        if self.quit {
            self.save_game();
            el.exit();
            return;
        }
        let want_ime = self.menu.as_ref().is_some_and(|m| m.has_text_field());
        if want_ime != self.ime_on {
            self.ime_on = want_ime;
            if let Some(w) = &self.window {
                w.set_ime_allowed(want_ime);
            }
        }
        if self.last_save.elapsed().as_secs() >= 120 {
            self.save_game();
        }
        if let Some(w) = &self.window {
            w.request_redraw();
        }
    }
}

impl App {
    /// O quadro do menu principal: o panorama girando (ou, nas telas de opções, o fundo de terra) e os botões.
    fn title_frame(&mut self, now: Instant) {
        let dt = (now - self.last).as_secs_f32().min(0.1);
        self.last = now;
        self.frame_start = now;
        if let Some(t) = self.title.as_mut() {
            t.advance(dt);
        }
        let millis = (now - self.menu_clock).as_millis() as u32;
        let (Some(renderer), Some(assets), Some(menu), Some(title)) = (self.renderer.as_mut(), self.ui_assets.as_ref(), self.menu.clone(), self.title.as_ref()) else { return };
        let (w, h) = renderer.size();
        let (gw, gh) = ui::gui_size(w, h);
        let (name, widgets) = menu::layout(&menu, &self.settings, gw, gh);
        let mut quads = Vec::new();
        let mut panorama = None;
        if menu == Menu::Title {
            panorama = Some(crate::title::panorama(title.ticks, title.partial(), gw, gh));
            ui::build_title(assets, w, h, title, millis, &widgets, self.cursor, &mut quads);
        } else {
            ui::build_menu(assets, w, h, name, &widgets, matches!(menu, Menu::Controls { .. }), self.cursor, false, &mut quads);
            if let Menu::SelectWorld { worlds, selected, scroll } = &menu {
                ui::build_world_list(assets, w, h, worlds, *selected, *scroll, &mut quads);
            }
        }
        let lightmap = [[1.0f32; 4]; 256];
        let scene = mcr_render::Scene { fog: [0.0; 3], fog_start: 1.0e6, fog_end: 2.0e6, lightmap: &lightmap, sky: &[], crack: &[] };
        let hand = panorama.as_ref().map(|(vp, d)| (*vp, d.as_slice()));
        renderer.render(glam::Mat4::IDENTITY, &scene, &mcr_render::Overlay { outline: None, crosshair: false, hide_world: true }, &[], hand, &quads);
        if self.settings.fps_limit > 0 {
            let spent = self.frame_start.elapsed().as_secs_f32();
            let target = self.settings.frame_time();
            if spent < target {
                std::thread::sleep(std::time::Duration::from_secs_f32(target - spent));
            }
        }
    }
}

impl App {
    /// `afv.a(...)`: a rachadura (`terrain.png` 240..249, um estágio a cada 10% de progresso) sobre as faces do bloco que está sendo quebrado.
    fn crack_vertices(&self) -> Vec<mcr_core::mesh::Vertex> {
        let progress = self.player.as_ref().map_or(0.0, |p| p.dig_progress());
        let (Some(h), true) = (self.hit, progress > 0.0) else { return Vec::new() };
        let stage = ((progress * 10.0) as usize).min(9);
        let uv = self.atlas.uv.get(240 + stage).copied().unwrap_or([0.0; 4]);
        let id = self.world.block(h.x, h.y, h.z);
        let b = self.version.selection_box(id);
        let e = 0.002;
        let (x0, y0, z0) = (h.x as f32 + b[0] as f32 - e, h.y as f32 + b[1] as f32 - e, h.z as f32 + b[2] as f32 - e);
        let (x1, y1, z1) = (h.x as f32 + b[3] as f32 + e, h.y as f32 + b[4] as f32 + e, h.z as f32 + b[5] as f32 + e);
        let faces: [[[f32; 3]; 4]; 6] = [
            [[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]],
            [[x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0]],
            [[x1, y1, z0], [x0, y1, z0], [x0, y0, z0], [x1, y0, z0]],
            [[x0, y1, z1], [x1, y1, z1], [x1, y0, z1], [x0, y0, z1]],
            [[x0, y1, z0], [x0, y1, z1], [x0, y0, z1], [x0, y0, z0]],
            [[x1, y1, z1], [x1, y1, z0], [x1, y0, z0], [x1, y0, z1]],
        ];
        let uvs = [[uv[0], uv[1]], [uv[2], uv[1]], [uv[2], uv[3]], [uv[0], uv[3]]];
        faces
            .iter()
            .flat_map(|f| f.iter().zip(uvs.iter()).map(|(p, t)| mcr_core::mesh::Vertex { pos: *p, uv: *t, color: [1.0; 3], light: [15.0, 15.0] }))
            .collect()
    }
}

impl App {
    /// A dificuldade em vigor: no hardcore fica trancada no difícil, sem mexer nas opções.
    fn difficulty(&self) -> i32 {
        if self.hardcore { 3 } else { self.settings.difficulty }
    }

    /// A lista de mundos (`xz`).
    fn open_select(&mut self) {
        self.menu = Some(Menu::SelectWorld { worlds: worlds::list(self.config.seed), selected: None, scroll: 0 });
    }

    /// Entra no mundo escolhido ou criado e fecha o menu principal.
    fn play_world(&mut self, info: worlds::WorldInfo) {
        self.open_world(&info);
        self.title = None;
        self.last = Instant::now();
        self.close_menu();
    }

    /// Sem tela inicial (sem texturas ou `MCRUST_NO_TITLE`): abre o último mundo jogado, ou cria "World".
    fn open_default_world(&mut self) {
        if Save::no_save() {
            return;
        }
        let info = worlds::list(self.config.seed).into_iter().next().unwrap_or_else(|| worlds::create("World", self.config.seed, worlds::MODE_SURVIVAL, true));
        self.open_world(&info);
    }

    /// `Minecraft.a(pasta, nome, configurações)`: troca o mundo inteiro: gerador com a semente dele, pasta de chunks, jogador, inventário,
    /// hora e tudo que dependia do mundo anterior.
    fn open_world(&mut self, info: &worlds::WorldInfo) {
        let dir = worlds::dir_of(&info.folder);
        let restore = Save::load(&dir);
        self.seed = info.seed;
        self.save_dir = Some(dir.clone());
        self.world_folder = Some(info.folder.clone());
        self.creative = info.mode == worlds::MODE_CREATIVE || std::env::var("MCRUST_CREATIVE").is_ok_and(|v| !v.is_empty() && v != "0");
        self.hardcore = info.mode == worlds::MODE_HARDCORE;
        let mut world = World::new(self.version.world_height(), self.version.generator(info.seed));
        world.set_save_dir(Some(dir.join("chunks")));
        world.set_structures(info.features);
        self.world = world;
        if let Some(r) = self.renderer.as_mut() {
            for key in self.meshed.drain() {
                r.remove_chunk(key);
            }
        } else {
            self.meshed.clear();
        }
        self.gens = None;
        self.meshes = None;
        self.mesh_ver.clear();
        let mut inventory = Inventory::default();
        if self.creative {
            for (slot, block) in CREATIVE_HOTBAR.iter().enumerate() {
                inventory.slots[slot] = Some(ItemStack::new(*block, 64, 0));
            }
        }
        if let Some(s) = &restore {
            inventory.slots = s.slots;
            inventory.armor = s.armor;
            inventory.selected = s.selected;
        }
        self.inventory = inventory;
        self.drop_rng = JavaRandom::new(info.seed ^ 0x5DEECE66D);
        self.dropped = self.version.new_dropped_items();
        self.mobs = self.version.new_mobs(info.seed);
        self.particles.clear();
        self.hand.reset();
        self.orbs.clear();
        self.boats.clear();
        self.carts.clear();
        self.splashes.clear();
        self.thrown.clear();
        self.fishing.clear();
        self.bed = None;
        self.sleep_timer = 0;
        self.player = None;
        self.placed = false;
        self.dead = false;
        self.eating = 0;
        self.screen = None;
        self.spawn = restore.as_ref().map_or([8.5, 100.0, 8.5], |s| s.spawn);
        self.world_time = restore.as_ref().map_or(0, |s| s.time);
        self.cloud_ticks = restore.as_ref().map_or(0.0, |s| s.cloud_ticks);
        self.camera = {
            let mut c = Camera::new(Vec3::new(8.0, 100.0, 8.0));
            if let Some(s) = &restore {
                c.pos = Vec3::new(s.player.feet[0] as f32, s.player.feet[1] as f32 + 1.62, s.player.feet[2] as f32);
                c.yaw = s.yaw;
                c.pitch = s.pitch;
            }
            c
        };
        self.xp = restore.as_ref().map_or(0, |s| s.xp);
        self.bow_ticks = 0;
        self.restore = restore;
        self.last_save = Instant::now();
        match std::env::var("MCRUST_WEATHER").as_deref() {
            Ok("rain") => self.world.set_weather(true, false),
            Ok("thunder") => self.world.set_weather(true, true),
            _ => {}
        }
        worlds::touch(&info.folder);
        log::info!("mundo '{}' · semente {} · {}", info.name, info.seed, ["sobrevivência", "criativo", "hardcore"][info.mode as usize % 3]);
    }
}

impl App {
    /// Uma tecla (do teclado, do botão Voltar do Android ou de um botão de toque): `pressed` ao apertar, `repeat` se é repetição, `text` o que ela digita.
    fn key_event(&mut self, code: KeyCode, pressed: bool, repeat: bool, text: Option<String>) {
        match if pressed { ElementState::Pressed } else { ElementState::Released } {
                        ElementState::Pressed => {
                            // tela de controles esperando uma tecla: a próxima tecla vira o comando (Esc cancela)
                            if let Some(Menu::Controls { listening: Some(i) }) = self.menu.clone() {
                                if code != KeyCode::Escape {
                                    self.settings.keys[i] = Some(code);
                                }
                                self.menu = Some(Menu::Controls { listening: None });
                                self.apply_settings(true);
                                return;
                            }
                            // campos de texto (nome e semente do mundo): as teclas viram letras
                            if self.menu.as_ref().is_some_and(|m| m.has_text_field()) && code != KeyCode::Escape {
                                if code == KeyCode::Backspace {
                                    if let Some(m) = self.menu.as_mut() {
                                        menu::backspace(m);
                                    }
                                } else if matches!(code, KeyCode::Enter | KeyCode::NumpadEnter) {
                                    if let Some(mut m) = self.menu.clone() {
                                        let action = menu::enter(&mut m, &mut self.settings);
                                        self.menu = Some(m);
                                        self.menu_action(action);
                                    }
                                } else if let (Some(text), Some(m)) = (&text, self.menu.as_mut()) {
                                    for ch in text.chars() {
                                        menu::type_char(m, ch);
                                    }
                                }
                                return;
                            }
                            if code == KeyCode::Escape {
                                if self.title.is_some() {
                                    // no menu principal Esc só volta das telas de opções
                                    let back = match self.menu { Some(Menu::Options) | Some(Menu::SelectWorld { .. }) => Some(Menu::Title), Some(Menu::Video) | Some(Menu::Controls { .. }) => Some(Menu::Options), Some(Menu::CreateWorld { .. }) | Some(Menu::DeleteWorld { .. }) | Some(Menu::RenameWorld { .. }) => { self.open_select(); return; } _ => None };
                                    if let Some(m) = back {
                                        self.menu = Some(m);
                                        self.apply_settings(true);
                                    }
                                    return;
                                }
                                if let Some(Menu::EditSign { pos, lines, .. }) = self.menu.clone() {
                                    self.world.set_sign(pos[0], pos[1], pos[2], lines);
                                    self.sign_clock = 0;
                                }
                                if self.menu.is_some() {
                                    self.close_menu();
                                } else if self.screen.is_some() {
                                    self.close_screen();
                                } else if !self.dead {
                                    self.open_menu(Menu::Pause);
                                }
                            }
                            let drop_key = self.settings.key(key::DROP) == Some(code);
                            let inventory_key = self.settings.key(key::INVENTORY) == Some(code);
                            if drop_key && !repeat && self.menu.is_none() && self.screen.is_none() && !self.dead && (self.grabbed || self.touch_ui) {
                                // `vi.a(by.a(c, 1))`: solta um da mão (com Ctrl, a pilha toda)
                                let whole = self.keys.contains(&KeyCode::ControlLeft);
                                let sel = self.inventory.selected;
                                if let Some(held) = self.inventory.slots[sel] {
                                    let n = if whole { held.count } else { 1 };
                                    let out = ItemStack::new(held.id, n, held.damage);
                                    if !self.creative {
                                        let left = held.count - n;
                                        self.inventory.slots[sel] = (left > 0).then(|| ItemStack::new(held.id, left, held.damage));
                                    }
                                    self.throw_stack(out);
                                }
                            }
                            if inventory_key && !repeat && !self.dead && self.menu.is_none() {
                                if self.screen.is_some() {
                                    self.close_screen();
                                } else if self.grabbed || self.touch_ui {
                                    self.open_screen(if self.creative { ContainerKind::Creative } else { ContainerKind::Inventory });
                                }
                            }
                            if let Some(n) = [KeyCode::Digit1, KeyCode::Digit2, KeyCode::Digit3, KeyCode::Digit4, KeyCode::Digit5, KeyCode::Digit6, KeyCode::Digit7, KeyCode::Digit8, KeyCode::Digit9].iter().position(|k| *k == code) {
                                self.inventory.selected = n;
                            }
                            // F6 avança o relógio do mundo em 3000 tiques (150 s), para ver o dia virar noite
                            if code == KeyCode::F6 && !repeat {
                                self.world_time += 3000;
                            }
                            if code == KeyCode::KeyF && !repeat {
                                self.walking = !self.walking;
                                self.tick_acc = 0.0;
                                log::info!("modo: {}", if self.walking { "andar" } else { "voar" });
                            }
                            self.keys.insert(code);
                        }
                        ElementState::Released => {
                            self.keys.remove(&code);
                        }
                    }
    }
}

impl App {
    /// O chunk mudou: a malha dele (e a que estiver sendo montada) está velha.
    fn invalidate(&mut self, key: (i32, i32)) {
        self.meshed.remove(&key);
        *self.mesh_ver.entry(key).or_insert(0) += 1;
    }

    /// Todas as malhas precisam ser refeitas (opções gráficas, GPU recriada): recomeça as threads de malha com o registro novo.
    fn reset_meshes(&mut self) {
        self.meshed.clear();
        self.meshes = None;
        self.mesh_ver.clear();
    }
}

impl App {
    /// `xp.a()`/`xp.a(boolean)`: uma explosão (creeper): quebra blocos em volta (nem rocha-mãe, obsidiana nem líquidos), solta alguns
    /// como item e machuca e empurra o jogador conforme a distância.
    fn explode(&mut self, pos: [f64; 3], power: f32) {
        self.audio.play("random.explode", 4.0, (1.0 + (self.drop_rng.next_float() - self.drop_rng.next_float()) * 0.2) * 0.7, Some(pos), self.settings.sound);
        let r = power as i32 + 1;
        let (cx, cy, cz) = (pos[0].floor() as i32, pos[1].floor() as i32, pos[2].floor() as i32);
        for dx in -r..=r {
            for dy in -r..=r {
                for dz in -r..=r {
                    let dist = ((dx * dx + dy * dy + dz * dz) as f32).sqrt();
                    if dist > power * 1.3 {
                        continue;
                    }
                    let (x, y, z) = (cx + dx, cy + dy, cz + dz);
                    let id = self.world.block(x, y, z);
                    if id == 0 || matches!(id, 7 | 8 | 9 | 10 | 11 | 49) {
                        continue;
                    }
                    let chance = if dist <= power * 0.7 { 1.0 } else { 0.45 };
                    if self.drop_rng.next_float() >= chance {
                        continue;
                    }
                    if id == 46 {
                        // a dinamite em volta acende com um pavio curto (`ahb.a`: 10 a 30 tiques)
                        let fuse_pos = [x as f64 + 0.5, y as f64, z as f64 + 0.5];
                        self.mobs.spawn_kind(9, fuse_pos, &mut self.drop_rng);
                        for key in self.world.set_block_meta(x, y, z, 0, 0) {
                            self.meshed.remove(&key);
                            *self.mesh_ver.entry(key).or_insert(0) += 1;
                        }
                        continue;
                    }
                    let meta = self.world.meta(x, y, z);
                    if self.drop_rng.next_float() < 0.3 {
                        if let Some(d) = self.version.break_drop(id, meta, None, &mut self.drop_rng) {
                            self.dropped.spawn([x, y, z], ItemStack::new(d.id, d.count.max(1), d.damage), &mut self.drop_rng);
                        }
                    }
                    for key in self.world.set_block_meta(x, y, z, 0, 0) {
                        self.meshed.remove(&key);
                        *self.mesh_ver.entry(key).or_insert(0) += 1;
                    }
                }
            }
        }
        if let Some(p) = self.player.as_mut() {
            let b = p.bounds();
            let (px, py, pz) = ((b[0] + b[3]) / 2.0, (b[1] + b[4]) / 2.0, (b[2] + b[5]) / 2.0);
            let d = ((px - pos[0]).powi(2) + (py - pos[1]).powi(2) + (pz - pos[2]).powi(2)).sqrt();
            let radius = power as f64 * 2.0;
            if d < radius {
                let v = 1.0 - d / radius;
                p.hurt((((v * v + v) / 2.0 * 8.0 * power as f64) + 1.0) as i32, pos);
                let (dx, dy, dz) = ((px - pos[0]) / d.max(0.01), (py - pos[1]) / d.max(0.01), (pz - pos[2]) / d.max(0.01));
                p.push([dx * v, dy * v, dz * v]);
            }
        }
    }
}

impl App {
    /// Os pontos de armadura das peças vestidas (`ml.d`): couro 1/3/2/1, malha 2/5/4/1, ferro 2/6/5/2, diamante 3/8/6/3, ouro 2/5/3/1
    /// (capacete, peitoral, calça, botas).
    fn armor_points(inventory: &Inventory) -> i32 {
        const TABLE: [[i32; 4]; 5] = [[1, 3, 2, 1], [2, 5, 4, 1], [2, 6, 5, 2], [3, 8, 6, 3], [2, 5, 3, 1]];
        inventory
            .armor
            .iter()
            .flatten()
            .filter(|s| (298..=317).contains(&s.id))
            .map(|s| TABLE[((s.id - 298) / 4) as usize][((s.id - 298) % 4) as usize])
            .sum()
    }
}

impl App {
    /// `adt.d(float)`: a câmera balança de lado ao levar dano (`sin(t⁴·π) × 14°` em torno de quem bateu) e tomba ao morrer
    /// (`40 − 8000 / (tiques + 200)` graus).
    fn hurt_matrix(&self) -> glam::Mat4 {
        use glam::Mat4;
        let partial = (self.tick_acc / TICK).clamp(0.0, 1.0);
        let mut m = Mat4::IDENTITY;
        if self.dead {
            let ticks = self.dead_at.map_or(0.0, |t| t.elapsed().as_secs_f32() * 20.0);
            m *= Mat4::from_rotation_z((40.0 - 8000.0 / (ticks + 200.0)).to_radians());
        }
        if let Some(s) = self.player.as_ref().map(|p| p.status()) {
            let t = s.hurt_time as f32 - partial;
            if t >= 0.0 {
                let f = (t / 10.0).powi(4);
                let tilt = (f * std::f32::consts::PI).sin();
                let yaw = s.hurt_yaw.to_radians();
                m *= Mat4::from_rotation_y(-yaw) * Mat4::from_rotation_z((-tilt * 14.0).to_radians()) * Mat4::from_rotation_y(yaw);
            }
        }
        m
    }
}

impl App {
    /// O nível e a fração da barra de experiência: cada nível pede `7 + (nível × 7 >> 1)` pontos (`ml`/`vi.aK`).
    fn xp_level(total: i32) -> (i32, f32) {
        let (mut level, mut left) = (0, total.max(0));
        loop {
            let need = 7 + ((level * 7) >> 1);
            if left < need {
                return (level, left as f32 / need as f32);
            }
            left -= need;
            level += 1;
        }
    }
}
