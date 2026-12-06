//! Minecraft 1.0 (17/11/2011), porte fiel do jar original para Rust.
//!
//! O que já está portado e conferido byte a byte contra as classes originais (veja `tests/`):
//! ruído, camadas de biomas, terreno em blocos, superfície/bedrock, cavernas e ravinas. O que ainda falta para o chunk ser igual ao
//! do jogo: população (árvores, minérios, lagos, masmorras, plantas), estruturas (minas, fortalezas, vilas) e luz.
pub mod biome;
pub mod block_data;
pub mod container;
pub mod creative;
pub mod creative_data;
pub mod decorator;
pub mod dropped;
pub mod fire;
pub mod interact;
pub mod item_data;
pub mod items;
pub mod light;
pub mod mineshaft;
pub mod rails;
pub mod randomticks;
pub mod stronghold;
pub mod structure;
pub mod structures;
pub mod village;
pub mod redstone;
pub mod ticks;
pub mod meta_data;
pub mod mobs;
pub mod persist;
pub mod pathfind;
pub mod physics;
pub mod recipe_data;
pub mod recipes;
pub mod sky;
pub mod hand_data;
pub mod smelt_data;
pub mod tiles;
pub mod weather;
pub mod population;
pub mod world;
mod blocks;
mod carvers;
pub mod genlayer;
pub mod terrain;
pub mod vitals;

use std::sync::Mutex;

use mcr_core::{
    assets::{Atlas, Jar},
    block::BlockRegistry,
    chunk::Chunk,
    version::{BlockView, ChunkGenerator, GameVersion, PlayerBody, PlayerInput},
};

use terrain::HEIGHT;
use world::World;

pub struct V1_0;

/// Gerador de chunks do 1.0 sobre o mundo portado (`world::World`): terreno, cavernas, ravinas, luz e a população já portada.
/// Um chunk só está pronto depois das populações de si e dos vizinhos -x/-z, que exigem os 3×3 chunks em volta carregados.
struct Generator {
    world: Mutex<World>,
    /// O tempo, copiado a cada tique: ler sem esperar a thread de geração soltar o mundo.
    weather: Mutex<mcr_core::version::Weather>,
}

impl ChunkGenerator for Generator {
    fn edit(&self, x: i32, y: i32, z: i32, id: u16, meta: u8) -> mcr_core::version::WorldDelta {
        let mut w = self.world.lock().unwrap();
        if tiles::is_tile_block(w.block(x, y, z)) && !tiles::is_tile_block(id.min(255) as u8) {
            w.spill_tile(x, y, z);
        }
        // quebrar é `ry.g(x, y, z, 0)` e colocar é `ry.d(x, y, z, id, meta)`: os dois avisam os vizinhos e disparam os ganchos
        if id == 0 {
            w.set_block_notify(x, y, z, 0);
        } else {
            w.set_block_meta_notify(x, y, z, id.min(255) as u8, meta);
            // `onBlockPlacedBy` vem depois do `onBlockAdded`: a fornalha fica virada para o jogador
            if matches!(id, 61 | 62) && w.block(x, y, z) == id as u8 {
                w.set_meta_notify(x, y, z, meta);
            }
        }
        delta_of(&mut w, Some((x >> 4, z >> 4)))
    }

    fn signs_near(&self, cx: i32, cz: i32, radius: i32) -> Vec<([i32; 3], [String; 4])> {
        let Ok(mut w) = self.world.try_lock() else { return Vec::new() };
        let keys: Vec<(i32, i32, i32)> = w.signs.keys().copied().filter(|(x, _, z)| ((x >> 4) - cx).abs() <= radius && ((z >> 4) - cz).abs() <= radius).collect();
        let mut out = Vec::new();
        for k in keys {
            if matches!(w.block(k.0, k.1, k.2), 63 | 68) {
                out.push(([k.0, k.1, k.2], w.signs[&k].clone()));
            } else {
                w.signs.remove(&k);
            }
        }
        out
    }

    fn set_sign(&self, x: i32, y: i32, z: i32, lines: [String; 4]) {
        let mut w = self.world.lock().unwrap();
        w.signs.insert((x, y, z), lines);
    }

    fn bone_meal(&self, x: i32, y: i32, z: i32) -> Option<mcr_core::version::WorldDelta> {
        let mut w = self.world.lock().unwrap();
        if !w.bone_meal(x, y, z) {
            return None;
        }
        Some(delta_of(&mut w, None))
    }

    fn open_tile(&self, x: i32, y: i32, z: i32) -> Option<Box<dyn mcr_core::version::Container>> {
        use mcr_core::version::ContainerKind;
        let mut w = self.world.lock().unwrap();
        match w.block(x, y, z) {
            tiles::FURNACE | tiles::FURNACE_LIT => Some(Box::new(container::CraftingScreen::with_tiles(ContainerKind::Furnace, vec![w.tile(x, y, z)?]))),
            tiles::CHEST => {
                // `au.a(...)`: um bloco opaco por cima (do baú ou de um vizinho do baú grande) tapa a tampa
                let covered = |w: &mut World, x: i32, y: i32, z: i32| block_data::OPAQUE_CUBE[w.block(x, y + 1, z) as usize];
                if covered(&mut w, x, y, z) {
                    return None;
                }
                let mut cells = vec![(x, z)];
                for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                    if w.block(x + dx, y, z + dz) == tiles::CHEST {
                        if covered(&mut w, x + dx, y, z + dz) {
                            return None;
                        }
                        // a metade com menor x/z vem primeiro, como `adv(esq, dir)` / `adv(norte, sul)`
                        if dx < 0 || dz < 0 { cells.insert(0, (x + dx, z + dz)); } else { cells.push((x + dx, z + dz)); }
                    }
                }
                let refs: Vec<_> = cells.into_iter().filter_map(|(cx, cz)| w.tile(cx, y, cz)).collect();
                Some(Box::new(container::CraftingScreen::with_tiles(ContainerKind::Chest, refs)))
            }
            _ => None,
        }
    }

    fn weather(&self) -> mcr_core::version::Weather {
        *self.weather.lock().unwrap()
    }

    fn set_weather(&self, rain: bool, thunder: bool) {
        let mut w = self.world.lock().unwrap();
        w.weather.raining = rain;
        w.weather.thundering = thunder;
        w.weather.rain_time = 12000;
        w.weather.thunder_time = 12000;
        if rain {
            w.weather.rain = 1.0;
            w.weather.prev_rain = 1.0;
        }
        if thunder {
            w.weather.thunder = 1.0;
            w.weather.prev_thunder = 1.0;
        }
    }

    fn climate(&self, cx: i32, cz: i32) -> Option<Vec<u8>> {
        Some(self.world.lock().unwrap().climate_of(cx, cz))
    }

    fn set_save_dir(&self, dir: Option<std::path::PathBuf>) {
        self.world.lock().unwrap().set_save_dir(dir);
    }

    fn set_structures(&self, on: bool) {
        self.world.lock().unwrap().structures = on;
    }

    fn save(&self) -> usize {
        self.world.lock().unwrap().save_dirty()
    }

    fn tick(&self, time: i64, center: (i32, i32)) -> mcr_core::version::WorldDelta {
        // enquanto a thread de geração segura o mundo, este tique é pulado (o tempo do jogo segue; o mundo recupera nos próximos)
        let Ok(mut w) = self.world.try_lock() else { return mcr_core::version::WorldDelta::default() };
        w.time = time;
        w.sky_subtract = sky::state_weather(time, 1.0, 0.8, w.weather.rain, w.weather.thunder).sky_subtract;
        w.run_scheduled();
        w.plates_tick();
        w.weather_tick();
        {
            let s = &w.weather;
            *self.weather.lock().unwrap() = mcr_core::version::Weather { rain: s.prev_rain, thunder: s.prev_thunder, rain_next: s.rain, thunder_next: s.thunder, flash: s.flash };
        }
        w.tick_chunks(center);
        w.tick_tiles();
        if std::env::var("MCRUST_DEBUG_TICKS").is_ok() && !w.changed.is_empty() {
            let first: Vec<[i32; 3]> = w.changed.iter().take(4).copied().collect();
            let s: Vec<String> = first.iter().map(|p| format!("{:?}:{}", p, w.block(p[0], p[1], p[2]))).collect();
            eprintln!("tick {}: {} mudanças, ex. {}", time, w.changed.len(), s.join(" "));
        }
        delta_of(&mut w, None)
    }

    fn set_entities(&self, entities: Vec<[f64; 4]>) {
        if let Ok(mut w) = self.world.try_lock() {
            w.entities = entities;
        }
    }

    fn generate(&self, cx: i32, cz: i32) -> Chunk {
        let mut w = self.world.lock().unwrap();
        for dx in -1..=1 {
            for dz in -1..=1 {
                w.load(cx + dx, cz + dz);
            }
        }
        // os aldeões das vilas e os animais do `we.a` já saem sorteados como no original, mas o app ainda não salva mobs (os
        // dele nascem de novo a cada carga): por enquanto são descartados para não acumular
        w.villagers.clear();
        w.initial_animals.clear();
        let wc = w.chunk(cx, cz).unwrap();
        let blocks = &wc.blocks;
        // o original guarda x majoritário, depois z, depois y: índice (x << 11) | (z << 7) | y
        let mut chunk = Chunk::new(cx, cz, HEIGHT);
        for x in 0..16usize {
            for z in 0..16usize {
                for y in 0..HEIGHT {
                    chunk.set(x, y, z, blocks[(x << 11) | (z << 7) | y] as u16);
                    let i = chunk.light_index(x, y, z);
                    chunk.sky[i] = wc.sky.get(x, y, z);
                    chunk.block_light[i] = wc.block_light.get(x, y, z);
                    chunk.meta[i] = wc.meta.get(x, y, z);
                }
            }
        }
        chunk
    }
}

impl GameVersion for V1_0 {
    fn id(&self) -> &'static str {
        "1.0"
    }

    fn display_name(&self) -> &'static str {
        "Minecraft 1.0 (Rust)"
    }

    fn world_height(&self) -> usize {
        HEIGHT
    }

    fn sea_level(&self) -> i32 {
        terrain::SEA_LEVEL
    }

    fn registry(&self) -> BlockRegistry {
        blocks::registry()
    }

    fn generator(&self, seed: i64) -> Box<dyn ChunkGenerator> {
        Box::new(Generator { world: Mutex::new(World::new(seed)), weather: Mutex::new(Default::default()) })
    }

    fn build_atlas(&self, jar: Option<&mut Jar>) -> Atlas {
        if let Some(image) = jar.and_then(|j| j.read_png("terrain.png")) {
            // 1.0: uma folha 16×16 tiles (256×256 px, ou múltiplo com pacote de texturas HD)
            return Atlas::grid(image, 16, 16);
        }
        log::warn!("terrain.png não encontrado: usando o atlas de cores");
        Atlas::placeholder(16, 16, 16)
    }

    fn new_player(&self, feet: [f64; 3]) -> Box<dyn PlayerBody> {
        Box::new(Body { player: physics::Player::new(feet[0], feet[1] + 1.62f32 as f64, feet[2]), mining: Default::default(), held: None, vitals: vitals::Vitals::new(false), underwater: false, was_in_water: false })
    }

    fn selection_box(&self, block: u16) -> [f64; 6] {
        block_data::BOUNDS[(block as usize).min(255)]
    }

    fn items(&self) -> &dyn mcr_core::inventory::ItemRules {
        &items::Items
    }

    fn item_icon(&self, id: u16, damage: i32) -> mcr_core::version::ItemIcon {
        items::icon(id, damage)
    }

    fn break_drop(&self, block: u16, meta: u8, held: Option<&mcr_core::inventory::ItemStack>, rng: &mut mcr_core::jrandom::JavaRandom) -> Option<mcr_core::inventory::ItemStack> {
        items::break_drop(block.min(255) as u8, meta, held, rng)
    }

    fn move_particle(&self, world: &dyn BlockView, pos: [f64; 3], vel: [f64; 3], size: f32) -> ([f64; 3], [f64; 3], bool) {
        let mut p = physics::Player::new(pos[0], pos[1], pos[2]);
        p.width = size;
        p.height = size;
        p.eye = size / 2.0;
        p.step_height = 0.0;
        p.set_position(pos[0], pos[1], pos[2]);
        p.vx = vel[0];
        p.vy = vel[1];
        p.vz = vel[2];
        p.move_entity(&View(world), vel[0], vel[1], vel[2]);
        ([p.x, p.y, p.z], [p.vx, p.vy, p.vz], p.on_ground)
    }

    fn new_mobs(&self, seed: i64) -> Box<dyn mcr_core::version::Mobs> {
        Box::new(mobs::MobWorld::new(seed))
    }

    fn mob_models(&self) -> Vec<mcr_core::version::MobModel> {
        mobs::models().clone()
    }

    fn mob_pose(&self, view: &mcr_core::version::MobView, partial: f32) -> Vec<mcr_core::version::PartPose> {
        mobs::pose(view, partial)
    }

    /// `acy.a(nq)`: o dano de um golpe: espadas 4 + material, machados 3 + material, picaretas 2, pás 1.
    fn attack_damage(&self, held: Option<&mcr_core::inventory::ItemStack>) -> i32 {
        let Some(s) = held else { return 1 };
        let tier = |ids: [u16; 5]| ids.iter().position(|&i| i == s.id);
        if let Some(t) = tier([268, 272, 267, 276, 283]) {
            return 4 + [0, 1, 2, 3, 0][t];
        }
        if let Some(t) = tier([271, 275, 258, 279, 286]) {
            return 3 + [0, 1, 2, 3, 0][t];
        }
        if let Some(t) = tier([270, 274, 257, 278, 285]) {
            return 2 + [0, 1, 2, 3, 0][t];
        }
        if let Some(t) = tier([269, 273, 256, 277, 284]) {
            return 1 + [0, 1, 2, 3, 0][t];
        }
        1
    }

    fn use_block(&self, world: &dyn BlockView, x: i32, y: i32, z: i32, daytime: bool, hungry: bool) -> Option<mcr_core::version::BlockUse> {
        use mcr_core::version::BlockUse;
        let id = world.block_id(x, y, z);
        match id {
            // porta de madeira (`ahu`): vira o bit 4 das duas metades; a de ferro só abre com redstone
            64 => {
                let meta = world.meta(x, y, z);
                let bottom = if meta & 8 != 0 { y - 1 } else { y };
                let (bm, tm) = (world.meta(x, bottom, z), world.meta(x, bottom + 1, z));
                let open_now = bm & 4 != 0;
                Some(BlockUse {
                    edits: vec![([x, bottom, z], 64, bm ^ 4), ([x, bottom + 1, z], 64, tm ^ 4)],
                    sound: Some((if open_now { "random.door_close" } else { "random.door_open" }, 1.0)),
                    ..Default::default()
                })
            }
            // alçapão (`aa`): bit 4 do metadado
            96 => {
                let meta = world.meta(x, y, z);
                Some(BlockUse { edits: vec![([x, y, z], 96, meta ^ 4)], sound: Some((if meta & 4 != 0 { "random.door_close" } else { "random.door_open" }, 1.0)), ..Default::default() })
            }
            // alavanca (`aaa`): vira o bit 8
            69 => {
                let m = world.meta(x, y, z);
                Some(BlockUse { edits: vec![([x, y, z], 69, m ^ 8)], sound: Some(("random.click", if m & 8 != 0 { 0.5 } else { 0.6 })), ..Default::default() })
            }
            // botão de pedra (`ahv`): liga por 20 tiques
            77 if world.meta(x, y, z) & 8 == 0 => {
                let m = world.meta(x, y, z);
                Some(BlockUse { edits: vec![([x, y, z], 77, m | 8)], sound: Some(("random.click", 0.6)), ..Default::default() })
            }
            // repetidor (`mz`): cada clique soma 1 tique de atraso (bits 2 e 3)
            93 | 94 => {
                let m = world.meta(x, y, z);
                Some(BlockUse { edits: vec![([x, y, z], id, (((m & 12) >> 2) + 1 << 2 & 12) | (m & 3))], ..Default::default() })
            }
            // bolo (`ro`): uma fatia dá 2 de fome
            92 if hungry => {
                let meta = world.meta(x, y, z) + 1;
                Some(BlockUse { edits: vec![([x, y, z], if meta >= 6 { 0 } else { 92 }, if meta >= 6 { 0 } else { meta })], eat: Some((2, 0.1)), sound: Some(("random.eat", 1.0)), ..Default::default() })
            }
            // cama (`ads`): só se dorme à noite
            26 if !daytime => Some(BlockUse { sleep: true, ..Default::default() }),
            // bloco musical (`aj`): cada clique sobe uma nota (0 a 24)
            25 => {
                let note = (world.meta(x, y, z) + 1) % 25;
                Some(BlockUse { edits: vec![([x, y, z], 25, note)], sound: Some(("note.harp", 2.0f32.powf((note as f32 - 12.0) / 12.0))), ..Default::default() })
            }
            _ => None,
        }
    }

    fn opaque_cube(&self, id: u16) -> bool {
        block_data::OPAQUE_CUBE.get(id as usize).copied().unwrap_or(false)
    }

    fn hand_flip(&self, id: u16) -> bool {
        hand_data::FULL_3D.contains(&id)
    }

    fn place_meta(&self, item: &mcr_core::inventory::ItemStack, face: u8, yaw_deg: f32) -> u8 {
        items::place_meta(item, face, yaw_deg)
    }

    fn wear_tool(&self, stack: &mut mcr_core::inventory::ItemStack, block: u16) -> bool {
        items::wear_tool(stack, block.min(255) as u8)
    }

    fn tool_vs(&self, held: Option<&mcr_core::inventory::ItemStack>, block: u16) -> (f32, bool) {
        let t = items::tool_vs(held, block.min(255) as u8);
        (t.strength, t.harvests)
    }

    fn lightmap(&self, time: i64, gamma: f32, flicker: f32) -> Vec<[f32; 4]> {
        sky::lightmap(sky::celestial_angle(time, 1.0), gamma, flicker)
    }

    fn sky_weather(&self, time: i64, partial: f32, rain: f32, thunder: f32) -> mcr_core::version::SkyState {
        sky::state_weather(time, partial, 0.8, rain, thunder)
    }

    fn sky(&self, time: i64, partial: f32) -> mcr_core::version::SkyState {
        sky::state(time, partial, 0.8)
    }

    fn apply_graphics(&self, registry: &mut mcr_core::block::BlockRegistry, fancy: bool) {
        if fancy {
            return;
        }
        // gráficos rápidos: folhas opacas, com a textura sem recorte (o tile seguinte em `terrain.png`)
        if let Some(mut leaves) = registry.get(18).cloned() {
            leaves.render = mcr_core::block::Render::Opaque;
            leaves.tiles = leaves.tiles.map(|t| t + 1);
            let mut meta = [[0u16; 16]; 6];
            for f in 0..6 {
                for m in 0..16 {
                    meta[f][m] = registry.tile(18, f, m as u8) + 1;
                }
            }
            registry.set(18, leaves);
            registry.set_meta_tiles(18, meta);
        }
    }

    fn block_sound(&self, block: u16) -> mcr_core::version::BlockSound {
        // `yy.b` … `yy.j`: pedra, madeira, cascalho, grama, pedra, metal (tom 1,5), vidro, pano, areia
        const NAMES: [(&str, &str); 9] = [("step.stone", "step.stone"), ("step.wood", "step.wood"), ("step.gravel", "step.gravel"), ("step.grass", "step.grass"), ("step.stone", "step.stone"), ("step.stone", "step.stone"), ("random.glass", "step.stone"), ("step.cloth", "step.cloth"), ("step.gravel", "step.sand")];
        let t = meta_data::SOUND_TYPE[block.min(255) as usize] as usize;
        mcr_core::version::BlockSound { dig: NAMES[t].0, step: NAMES[t].1, volume: 1.0, pitch: if t == 5 { 1.5 } else { 1.0 } }
    }

    fn damage_tool(&self, stack: &mut mcr_core::inventory::ItemStack, amount: i32) -> bool {
        stack.damage += amount;
        stack.damage > item_data::ITEM_MAX_DAMAGE.get(stack.id as usize).copied().unwrap_or(0) as i32
    }

    fn item_use(&self, item: &mcr_core::inventory::ItemStack, target: u16, face: u8, above: u16) -> Option<mcr_core::version::ItemUse> {
        items::item_use(item, target, face, above)
    }

    fn food_value(&self, item: &mcr_core::inventory::ItemStack) -> Option<(i32, f32, bool)> {
        item_data::FOOD.iter().find(|f| f.0 == item.id).map(|f| (f.1 as i32, f.2, f.3))
    }

    fn new_dropped_items(&self) -> Box<dyn mcr_core::version::DroppedItems> {
        Box::new(DroppedItems(dropped::Dropped::default()))
    }

    fn open_container(&self, kind: mcr_core::version::ContainerKind) -> Box<dyn mcr_core::version::Container> {
        if kind == mcr_core::version::ContainerKind::Creative {
            return Box::new(creative::CreativeScreen::new());
        }
        Box::new(container::CraftingScreen::new(kind))
    }

    fn container_for_block(&self, block: u16) -> Option<mcr_core::version::ContainerKind> {
        match block {
            58 => Some(mcr_core::version::ContainerKind::Workbench),
            54 => Some(mcr_core::version::ContainerKind::Chest),
            61 | 62 => Some(mcr_core::version::ContainerKind::Furnace),
            _ => None,
        }
    }

    fn placed_block(&self, item: &mcr_core::inventory::ItemStack) -> Option<u16> {
        items::placed_block(item)
    }
}

/// Liga o [`BlockView`] do app à física (`physics::BlockSource`).
struct View<'a>(&'a dyn BlockView);

impl physics::BlockSource for View<'_> {
    fn block_at(&self, x: i32, y: i32, z: i32) -> u8 {
        self.0.block_id(x, y, z) as u8
    }

    fn meta_at(&self, x: i32, y: i32, z: i32) -> u8 {
        self.0.meta(x, y, z)
    }

    fn column_loaded(&self, x: i32, z: i32) -> bool {
        self.0.column_loaded(x, z)
    }
}

/// O jogador do 1.0: a física portada de `ia`/`nq` (veja `physics.rs`).
struct Body {
    player: physics::Player,
    mining: interact::Mining,
    held: Option<mcr_core::inventory::ItemStack>,
    vitals: vitals::Vitals,
    /// a cabeça estava na água no último tique
    underwater: bool,
    /// estava na água no tique anterior (para o som de mergulho)
    was_in_water: bool,
}

/// Os itens soltos do 1.0 (`dropped::Dropped`) ligados ao contrato do núcleo.
struct DroppedItems(dropped::Dropped);

impl mcr_core::version::DroppedItems for DroppedItems {
    fn spawn(&mut self, cell: [i32; 3], stack: mcr_core::inventory::ItemStack, rng: &mut mcr_core::jrandom::JavaRandom) {
        self.0.spawn(cell, stack, rng);
    }

    fn scatter(&mut self, eye: [f64; 3], stack: mcr_core::inventory::ItemStack, rng: &mut mcr_core::jrandom::JavaRandom) {
        self.0.scatter(eye, stack, rng);
    }

    fn throw(&mut self, eye: [f64; 3], yaw: f32, pitch: f32, stack: mcr_core::inventory::ItemStack, rng: &mut mcr_core::jrandom::JavaRandom) {
        self.0.throw(eye, yaw, pitch, stack, rng);
    }

    fn launch(&mut self, pos: [f64; 3], vel: [f64; 3], stack: mcr_core::inventory::ItemStack, rng: &mut mcr_core::jrandom::JavaRandom) {
        self.0.launch(pos, vel, stack, rng);
    }

    fn tick(&mut self, world: &dyn BlockView, rng: &mut mcr_core::jrandom::JavaRandom) {
        self.0.tick(&View(world), rng);
    }

    fn collect(&mut self, player_box: [f64; 6], inventory: &mut mcr_core::inventory::Inventory, rules: &dyn mcr_core::inventory::ItemRules) -> usize {
        self.0.collect(player_box, inventory, rules)
    }

    fn views(&self) -> Vec<mcr_core::version::DroppedView> {
        self.0.views()
    }
}

impl PlayerBody for Body {
    fn bounds(&self) -> [f64; 6] {
        let b = &self.player.bb;
        [b.min_x, b.min_y, b.min_z, b.max_x, b.max_y, b.max_z]
    }

    fn set_held(&mut self, held: Option<mcr_core::inventory::ItemStack>) {
        self.held = held;
    }

    fn state(&self) -> mcr_core::version::PlayerState {
        let bb = &self.player.bb;
        mcr_core::version::PlayerState { feet: [(bb.min_x + bb.max_x) / 2.0, bb.min_y, (bb.min_z + bb.max_z) / 2.0], health: self.vitals.health, food: self.vitals.food.level, saturation: self.vitals.food.saturation, exhaustion: self.vitals.food.exhaustion, air: self.vitals.air }
    }

    fn restore(&mut self, s: &mcr_core::version::PlayerState) {
        self.player = physics::Player::new(s.feet[0], s.feet[1] + 1.62f32 as f64, s.feet[2]);
        self.vitals.health = s.health.max(1);
        self.vitals.food.level = s.food;
        self.vitals.food.saturation = s.saturation;
        self.vitals.food.exhaustion = s.exhaustion;
        self.vitals.air = s.air;
    }

    fn status(&self) -> mcr_core::version::PlayerStatus {
        mcr_core::version::PlayerStatus { health: self.vitals.health.max(0), food: self.vitals.food.level, air: self.vitals.air, underwater: self.underwater, dead: self.vitals.is_dead(), hurt_time: self.vitals.hurt_time, hurt_yaw: self.vitals.hurt_yaw }
    }

    fn hurt(&mut self, amount: i32, from: [f64; 3]) {
        // `ahw`/`bs`: a dificuldade escala o golpe (pacífico 0, fácil metade + 1, difícil 1,5×)
        let scaled = match self.vitals.difficulty {
            0 => 0,
            1 => (amount / 2 + 1).min(amount),
            2 => amount,
            _ => amount * 3 / 2,
        };
        if self.vitals.damage(vitals::Damage::Generic, scaled) {
            self.vitals.hurt_yaw = ((from[2] - self.player.z).atan2(from[0] - self.player.x) as f32).to_degrees() - self.player.yaw;
            // `nq.a(ia, int, double, double)`: o empurrão para longe de quem bateu
            let (dx, dz) = (from[0] - self.player.x, from[2] - self.player.z);
            let len = ((dx * dx + dz * dz) as f32).sqrt().max(1.0e-4) as f64;
            self.player.vx = self.player.vx / 2.0 - dx / len * 0.4f32 as f64;
            self.player.vy = (self.player.vy / 2.0 + 0.4f32 as f64).min(0.4f32 as f64);
            self.player.vz = self.player.vz / 2.0 - dz / len * 0.4f32 as f64;
        }
    }

    fn set_armor(&mut self, points: i32) {
        self.vitals.armor = points.clamp(0, 20);
    }

    fn take_armor_wear(&mut self) -> i32 {
        std::mem::take(&mut self.vitals.armor_wear)
    }

    fn push(&mut self, velocity: [f64; 3]) {
        self.player.vx += velocity[0];
        self.player.vy += velocity[1];
        self.player.vz += velocity[2];
    }

    fn velocity(&self) -> [f64; 3] {
        [self.player.vx, self.player.vy, self.player.vz]
    }

    fn teleport(&mut self, eye: [f64; 3]) {
        self.player.set_position(eye[0], eye[1], eye[2]);
        self.player.vy = 0.0;
        self.player.fall_distance = 0.0;
    }

    fn take_events(&mut self) -> Vec<mcr_core::version::PlayerEvent> {
        std::mem::take(&mut self.vitals.events)
    }

    fn block_broken(&mut self) {
        self.vitals.exhaust(0.025f32);
    }

    fn eat(&mut self, heal: i32, saturation: f32) {
        self.vitals.food.eat(heal, saturation);
    }

    fn respawn(&mut self, feet: [f64; 3]) {
        self.player = physics::Player::new(feet[0], feet[1] + 1.62f32 as f64, feet[2]);
        self.vitals = vitals::Vitals::new(self.vitals.creative);
        self.mining = Default::default();
    }

    fn set_creative(&mut self, creative: bool) {
        self.vitals.creative = creative;
    }

    fn set_difficulty(&mut self, difficulty: i32) {
        self.vitals.difficulty = difficulty.clamp(0, 3);
    }

    fn tick(&mut self, world: &dyn BlockView, input: &PlayerInput) {
        let p = &mut self.player;
        // o jogo reduz a entrada a 30% ao agachar (MovementInputFromOptions)
        let scale = if input.sneak { 0.3f32 } else { 1.0 };
        p.forward = input.forward * scale;
        p.strafe = input.strafe * scale;
        p.jumping = input.jump;
        p.sneaking = input.sneak;
        p.sprinting = input.sprint && input.forward > 0.0;
        // `acq.d()`: no criativo, dois toques seguidos no pulo ligam e desligam o voo
        if p.fly_timer > 0 {
            p.fly_timer -= 1;
        }
        if self.vitals.creative && input.jump && !p.prev_jump {
            if p.fly_timer == 0 {
                p.fly_timer = 7;
            } else {
                p.flying = !p.flying;
                p.fly_timer = 0;
            }
        }
        if !self.vitals.creative {
            p.flying = false;
        }
        p.prev_jump = input.jump;
        // voando, agachar não reduz o passo
        if p.flying {
            p.forward = input.forward;
            p.strafe = input.strafe;
        }
        p.yaw = input.yaw_deg;
        if self.vitals.is_dead() {
            // morto: sem controle, só a física (cai, flutua)
            p.forward = 0.0;
            p.strafe = 0.0;
            p.jumping = false;
            p.sprinting = false;
        }
        if self.vitals.hurt_time > 0 {
            self.vitals.hurt_time -= 1;
        }
        let before = (p.x, p.y, p.z);
        let view = View(world);
        p.tick(&view);
        // `vi.j(dx, dy, dz)`: andar, nadar e pular esgotam; `nq.c(queda)`: o pouso machuca
        let (dx, dy, dz) = (p.x - before.0, p.y - before.1, p.z - before.2);
        let flat = ((dx * dx + dz * dz) as f32).sqrt();
        self.underwater = p.head_in_water(&view);
        let cm = |d: f32| (d * 100.0f32).round() as i32;
        if self.underwater {
            let d = cm(((dx * dx + dy * dy + dz * dz) as f32).sqrt());
            if d > 0 {
                self.vitals.exhaust(0.015f32 * d as f32 * 0.01f32);
            }
        } else if p.in_water {
            let d = cm(flat);
            if d > 0 {
                self.vitals.exhaust(0.015f32 * d as f32 * 0.01f32);
            }
        } else if p.on_ground {
            let d = cm(flat);
            if d > 0 {
                self.vitals.exhaust(if p.sprinting { 0.099999994f32 } else { 0.01f32 } * d as f32 * 0.01f32);
            }
        }
        if p.in_water && !self.was_in_water {
            // `ia.a()`: o mergulho faz barulho proporcional à velocidade
            let v = (((p.vx * p.vx * 0.2 + p.vy * p.vy + p.vz * p.vz * 0.2) as f32).sqrt() * 0.2f32).min(1.0);
            self.vitals.events.push(mcr_core::version::PlayerEvent::Splash(v));
        }
        self.was_in_water = p.in_water;
        if p.jumped {
            self.vitals.exhaust(if p.sprinting { 0.8f32 } else { 0.2f32 });
            p.jumped = false;
        }
        if p.landing > 0.0 {
            self.vitals.land(p.landing);
            p.landing = 0.0;
        }
        let bb = p.bb.shrink(0.1, 0.4, 0.1);
        let in_lava = lava_in(&view, &bb);
        // fogo: ficar em cima do bloco de fogo (ou na lava) faz queimar; a água apaga; cada segundo queimando tira 1 de vida
        {
            let (fx, fy, fz) = (p.x.floor() as i32, p.bb.min_y.floor() as i32, p.z.floor() as i32);
            let in_fire = world.block_id(fx, fy, fz) == 51 || world.block_id(fx, fy + 1, fz) == 51;
            if in_lava {
                self.vitals.burn = self.vitals.burn.max(300);
            } else if in_fire {
                self.vitals.burn = self.vitals.burn.max(160);
            }
            if p.in_water {
                self.vitals.burn = 0;
            }
            if self.vitals.burn > 0 {
                if self.vitals.burn % 20 == 0 {
                    self.vitals.damage(vitals::Damage::Generic, 1);
                }
                self.vitals.burn -= 1;
            }
        }
        self.vitals.tick(self.underwater, in_lava, p.bb.min_y);
    }

    fn eye(&self) -> [f64; 3] {
        [self.player.x, self.player.y, self.player.z]
    }

    fn on_ground(&self) -> bool {
        self.player.on_ground
    }

    fn pick(&self, world: &dyn BlockView, look: [f64; 3]) -> Option<mcr_core::version::BlockHit> {
        interact::pick(&View(world), self.eye(), look).map(Body::hit_of)
    }

    fn dig_press(&mut self, world: &dyn BlockView, hit: Option<mcr_core::version::BlockHit>) -> Option<[i32; 3]> {
        let h = hit?;
        let (ground, water) = self.dig_context(world);
        self.mining.press(&View(world), (h.x, h.y, h.z), ground, water, &|id| items::tool_vs(self.held.as_ref(), id)).then_some([h.x, h.y, h.z])
    }

    fn dig_hold(&mut self, world: &dyn BlockView, hit: Option<mcr_core::version::BlockHit>) -> Option<[i32; 3]> {
        let Some(h) = hit else {
            self.mining.release();
            return None;
        };
        let (ground, water) = self.dig_context(world);
        self.mining.hold(&View(world), (h.x, h.y, h.z), ground, water, &|id| items::tool_vs(self.held.as_ref(), id)).map(|c| [c.0, c.1, c.2])
    }

    fn dig_release(&mut self) {
        self.mining.release();
    }

    fn dig_progress(&self) -> f32 {
        self.mining.progress
    }

    fn place_position(&self, world: &dyn BlockView, hit: mcr_core::version::BlockHit, block: u16) -> Option<[i32; 3]> {
        let h = interact::Hit { x: hit.x, y: hit.y, z: hit.z, face: hit.face, point: [0.0; 3] };
        interact::place_position(&View(world), &self.player.bb, block as u8, &h).map(|c| [c.0, c.1, c.2])
    }
}

impl Body {
    fn hit_of(h: interact::Hit) -> mcr_core::version::BlockHit {
        mcr_core::version::BlockHit { x: h.x, y: h.y, z: h.z, face: h.face }
    }
}

impl Body {
    fn dig_context(&self, world: &dyn BlockView) -> (bool, bool) {
        (self.player.on_ground, self.player.head_in_water(&View(world)))
    }
}

/// `ia.h_()` (lava): há lava (parada ou correndo) dentro da caixa.
fn lava_in(world: &dyn physics::BlockSource, bb: &physics::Aabb) -> bool {
    let floor = |v: f64| v.floor() as i32;
    for x in floor(bb.min_x)..=floor(bb.max_x) {
        for y in floor(bb.min_y)..=floor(bb.max_y) {
            for z in floor(bb.min_z)..=floor(bb.max_z) {
                if matches!(world.block_at(x, y, z), 10 | 11) {
                    return true;
                }
            }
        }
    }
    false
}

/// Os chunks inteiros que mudaram desde a última vez (blocos, metadados e luz) e os blocos que se quebraram sozinhos. Com `around`, os
/// 3×3 chunks em volta dele entram também (a luz se espalha até 15 blocos).
fn delta_of(w: &mut World, around: Option<(i32, i32)>) -> mcr_core::version::WorldDelta {
    let mut coords: std::collections::BTreeSet<(i32, i32)> = w.changed.drain(..).map(|p| (p[0] >> 4, p[2] >> 4)).collect();
    if let Some((cx, cz)) = around {
        for dx in -1..=1 {
            for dz in -1..=1 {
                coords.insert((cx + dx, cz + dz));
            }
        }
    }
    let mut patches = Vec::new();
    for (cx, cz) in coords {
        let Some(wc) = w.chunk(cx, cz) else { continue };
        let tmp = Chunk::new(cx, cz, HEIGHT);
        let n = tmp.sky.len();
        let (mut blocks, mut meta, mut sky, mut block_light) = (vec![0u16; n], vec![0u8; n], vec![0u8; n], vec![0u8; n]);
        for lx in 0..16usize {
            for lz in 0..16usize {
                for ly in 0..HEIGHT {
                    let i = tmp.light_index(lx, ly, lz);
                    blocks[i] = wc.blocks[(lx << 11) | (lz << 7) | ly] as u16;
                    meta[i] = wc.meta.get(lx, ly, lz);
                    sky[i] = wc.sky.get(lx, ly, lz);
                    block_light[i] = wc.block_light.get(lx, ly, lz);
                }
            }
        }
        patches.push(mcr_core::version::ChunkPatch { cx, cz, blocks, meta, sky, block_light });
    }
    let broken = w.broken.drain(..).map(|(x, y, z, id, m)| (x, y, z, id as u16, m)).collect();
    let spilled = w.spilled.drain(..).collect();
    let lightning = w.bolts.drain(..).collect();
    let primed = w.primed.drain(..).collect();
    let sounds = w.sounds.drain(..).collect();
    mcr_core::version::WorldDelta { patches, broken, spilled, lightning, primed, sounds }
}
