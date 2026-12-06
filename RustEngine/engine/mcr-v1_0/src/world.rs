//! O mundo do 1.0 durante a geração: porte fiel das partes de `ry` (World), `zx` (Chunk) e `jz` (cache de chunks) de que a população
//! precisa: ler/escrever blocos, mapa de alturas, luz do céu e de bloco com propagação (BFS) e o gatilho da população por vizinhos.
//!
//! Os chunks são carregados sob demanda, como no original (`ry.c(cx, cz)` → `jz.b`), e carregar um chunk pode disparar populações
//! (a ordem de carga decide a ordem das populações). Ganchos de bloco (`onBlockAdded`...) ainda não existem.
use std::collections::{BTreeMap, HashMap};

use mcr_core::jrandom::JavaRandom;

use crate::{
    block_data::{LIGHT_EMISSION, LIGHT_OPACITY, MATERIAL_A_LIQUID, MATERIAL_B_SOLID, MATERIAL_D, MATERIAL_ID, USES_NEIGHBOR_LIGHT},
    light::{initial_light, Nibbles},
    terrain::{Terrain, HEIGHT},
};

pub const SKY: usize = 0; // bn.a
pub const BLOCK: usize = 1; // bn.b

const H: i32 = HEIGHT as i32;

#[inline]
fn index(x: usize, y: usize, z: usize) -> usize {
    (x << 11) | (z << 7) | y
}

pub struct WChunk {
    pub cx: i32,
    pub cz: i32,
    pub blocks: Vec<u8>,
    pub meta: Nibbles,
    pub sky: Nibbles,
    pub block_light: Nibbles,
    /// `zx.j`: índice `(z << 4) | x`.
    pub height_map: [u8; 256],
    /// `zx.k`
    pub min_height: i32,
    /// `zx.p`: já foi populado.
    pub populated: bool,
    /// `zx.c`: cache da altura da precipitação, -999 = não calculado.
    rain_height: [i32; 256],
    /// Mudou desde que foi carregado ou salvo (é o que vai para o disco).
    pub dirty: bool,
}

impl WChunk {
    /// Um chunk lido do disco (já populado e com a luz salva).
    #[allow(clippy::too_many_arguments)]
    pub(crate) fn from_saved(cx: i32, cz: i32, blocks: Vec<u8>, meta: Nibbles, sky: Nibbles, block_light: Nibbles, height_map: [u8; 256], min_height: i32, populated: bool) -> Self {
        Self { cx, cz, blocks, meta, sky, block_light, height_map, min_height, populated, rain_height: [-999; 256], dirty: false }
    }
}

pub struct World {
    pub seed: i64,
    pub terrain: Terrain,
    pub(crate) chunks: HashMap<(i32, i32), WChunk>,
    /// `ry.H`: fila da propagação de luz.
    queue: Vec<i32>,
    /// `yd.e` de cada decorador de bioma: a altura da árvore grande FICA guardada entre chamadas (estado do original).
    pub big_tree_height: [i32; 16],
    /// `ry.C.f()`: o relógio do mundo em tiques (agenda os ticks de blocos).
    pub time: i64,
    /// `ry.K`/`ry.L`: os ticks agendados, ordenados por (hora, ordem de chegada), e o índice (x, y, z, id) → chave.
    pub(crate) ticks: BTreeMap<(i64, u64), (i32, i32, i32, u8)>,
    pub(crate) tick_index: HashMap<(i32, i32, i32, u8), (i64, u64)>,
    pub(crate) tick_seq: u64,
    /// `ry.t`: enquanto verdadeiro, os vizinhos não são avisados.
    pub suppress_notify: bool,
    /// Os ganchos `onBlockAdded` só rodam nas trocas feitas pela API com ganchos (a geração do terreno não os dispara aqui).
    pub(crate) hooks: bool,
    /// `ry.l`: o gerador congruencial dos ticks aleatórios dos chunks.
    pub lcg: i32,
    /// `ry.d`: quanto a luz do céu perde pela hora (0 de dia, 11 à noite).
    pub sky_subtract: i32,
    /// `ry.w`: o sorteio dos ticks.
    pub rng: JavaRandom,
    /// Posições que mudaram por ticks e notificações (para o app atualizar as malhas e os blocos dele).
    pub changed: Vec<[i32; 3]>,
    /// Onde os chunks são salvos (`world/c.X.Z.bin`); sem pasta, nada é salvo.
    pub save_dir: Option<std::path::PathBuf>,
    /// Blocos que um líquido quebrou ao passar: `(x, y, z, id, meta)` (o app solta o item).
    pub broken: Vec<(i32, i32, i32, u8, u8)>,
    /// Baús e fornalhas: o conteúdo de cada posição.
    pub tiles: std::collections::HashMap<(i32, i32, i32), crate::tiles::TileRef>,
    /// Itens soltos por baús e fornalhas desfeitos.
    pub spilled: Vec<(i32, i32, i32, mcr_core::inventory::ItemStack)>,
    /// O tempo (chuva, tempestade, raios).
    pub weather: crate::weather::WeatherState,
    /// Raios que caíram neste tique: `(x, y, z)`.
    pub bolts: Vec<[i32; 3]>,
    /// Dinamites que pegaram fogo: viram entidades acesas no app.
    pub primed: Vec<[i32; 3]>,
    /// Sons a tocar (portas, pistões, bloco musical).
    pub sounds: Vec<(&'static str, [f64; 3], f32, f32)>,
    /// Blocos musicais que já estão energizados (só toca na subida).
    pub notes_on: std::collections::HashSet<[i32; 3]>,
    /// Redstone: escudo contra recursão ao recalcular a rede.
    pub(crate) rs_busy: bool,
    /// O texto das placas (`xe`): quatro linhas por posição.
    pub signs: std::collections::HashMap<(i32, i32, i32), [String; 4]>,
    /// Quem pisa nas placas de pressão e as placas apertadas.
    pub entities: Vec<[f64; 4]>,
    pub(crate) pressed: std::collections::HashSet<[i32; 3]>,
    /// `xj.t` (`yw` "Generate Structures"): minas, vilas e fortalezas. Só as minas estão portadas.
    pub structures: bool,
    /// `xj.f`, `xj.e`, `xj.d`: os geradores de estrutura; fica `None` só enquanto a população está construindo.
    pub structure_gens: Option<Box<crate::structures::StructureGens>>,
    /// Aldeões que as casas das vilas fizeram nascer (`xf.a(ry, nl, ...)`): posição e profissão; o app os tira daqui.
    pub villagers: Vec<([f64; 3], i32)>,
    /// Animais que nasceram com os chunks (`we.a`): bicho (índice de `mobs`; 18 = vaca-cogumelo), posição, giro e cor da lã.
    pub initial_animals: Vec<(u8, [f64; 3], f32, i32)>,
    /// Chunks gerados enquanto `mineshafts` estava fora (registram os inícios quando ele volta).
    pub(crate) pending_structures: Vec<(i32, i32)>,
    /// `ry.f`: os ticks agendados rodam na hora (as fontes `ib` da população ligam isto para a água/lava correr de uma vez).
    pub(crate) immediate_ticks: bool,
    /// O tique em andamento recebeu o `Random` da população (`xj.n`) e não o do mundo (`ry.w`): só o primeiro tique de uma fonte.
    pub(crate) tick_uses_terrain_rng: bool,
    /// `ahx.cb` da água (0) e da lava (1) correndo: o vetor de direções é um campo do bloco, e um tique imediato aninhado o
    /// sobrescreve enquanto o de fora ainda está espalhando (peculiaridade do original, reproduzida).
    pub(crate) flow_dirs: [[bool; 4]; 2],
}

impl World {
    pub fn new(seed: i64) -> Self {
        Self { seed, terrain: Terrain::new(seed), chunks: HashMap::new(), queue: vec![0; 32768], big_tree_height: [0; 16], time: 0, ticks: BTreeMap::new(), tick_index: HashMap::new(), tick_seq: 0, suppress_notify: false, hooks: false, lcg: 0x2545F491, sky_subtract: 0, rng: JavaRandom::new(seed ^ 0x5DEECE66D), changed: Vec::new(), save_dir: None, broken: Vec::new(), tiles: std::collections::HashMap::new(), spilled: Vec::new(), weather: crate::weather::WeatherState::default(), bolts: Vec::new(), primed: Vec::new(), sounds: Vec::new(), notes_on: Default::default(), rs_busy: false, signs: Default::default(), entities: Vec::new(), pressed: Default::default(), structures: false, structure_gens: Some(Default::default()), villagers: Vec::new(), initial_animals: Vec::new(), pending_structures: Vec::new(), immediate_ticks: false, tick_uses_terrain_rng: false, flow_dirs: [[false; 4]; 2] }
    }

    // ------------------------------------------------------------------ cache de chunks (jz)

    /// `jz.c(cx, cz)`: o chunk está carregado.
    pub fn is_loaded(&self, cx: i32, cz: i32) -> bool {
        self.chunks.contains_key(&(cx, cz))
    }

    pub fn chunk(&self, cx: i32, cz: i32) -> Option<&WChunk> {
        self.chunks.get(&(cx, cz))
    }

    /// `jz.a(cx, cz)` / `jz.b`: devolve o chunk, gerando-o (e populando vizinhos) se ainda não existe.
    pub fn load(&mut self, cx: i32, cz: i32) {
        if self.is_loaded(cx, cz) {
            return;
        }
        if self.try_load_saved(cx, cz) {
            self.populate_neighbors(cx, cz);
            return;
        }
        // `xj.b(cx, cz)`: terreno → superfície → cavernas → ravinas; depois `zx.c()` (luz inicial)
        self.terrain.seed_chunk(cx, cz);
        let mut blocks = self.terrain.shape(cx, cz);
        let biomes = self.terrain.block_biomes(cx, cz);
        self.terrain.surface(cx, cz, &mut blocks, &biomes);
        let seed = self.seed;
        self.terrain.caves(seed, cx, cz, &mut blocks);
        self.terrain.ravines(seed, cx, cz, &mut blocks);
        // `xj.b`: com estruturas, `f.a(...)` (minas), `e.a(...)` (vilas) e `d.a(...)` (fortalezas) registram os inícios
        if self.structures {
            match self.structure_gens.as_mut() {
                Some(g) => g.register(seed, cx, cz, &self.terrain, &mut self.rng),
                None => self.pending_structures.push((cx, cz)),
            }
        }
        let light = initial_light(&blocks);
        let len = blocks.len();
        self.chunks.insert(
            (cx, cz),
            WChunk {
                cx,
                cz,
                blocks,
                meta: Nibbles::new(len),
                sky: light.sky,
                block_light: Nibbles::new(len),
                height_map: light.height_map,
                min_height: light.min_height,
                populated: false,
                rain_height: [-999; 256],
                dirty: true,
            },
        );
        self.populate_neighbors(cx, cz);
    }

    /// `zx.a(ej, ej, cx, cz)`: quando os vizinhos existem, popula este chunk e os que ficaram completos.
    fn populate_neighbors(&mut self, cx: i32, cz: i32) {
        let pop = |w: &World, x: i32, z: i32| w.chunk(x, z).map(|c| c.populated).unwrap_or(false);
        if !pop(self, cx, cz) && self.is_loaded(cx + 1, cz + 1) && self.is_loaded(cx, cz + 1) && self.is_loaded(cx + 1, cz) {
            self.populate(cx, cz);
        }
        if self.is_loaded(cx - 1, cz) && !pop(self, cx - 1, cz) && self.is_loaded(cx - 1, cz + 1) && self.is_loaded(cx, cz + 1) && self.is_loaded(cx - 1, cz + 1) {
            self.populate(cx - 1, cz);
        }
        if self.is_loaded(cx, cz - 1) && !pop(self, cx, cz - 1) && self.is_loaded(cx + 1, cz - 1) && self.is_loaded(cx + 1, cz - 1) && self.is_loaded(cx + 1, cz) {
            self.populate(cx, cz - 1);
        }
        if self.is_loaded(cx - 1, cz - 1) && !pop(self, cx - 1, cz - 1) && self.is_loaded(cx, cz - 1) && self.is_loaded(cx - 1, cz) {
            self.populate(cx - 1, cz - 1);
        }
    }

    /// `jz.a(ej, cx, cz)`: marca o chunk como populado e chama a população do gerador.
    fn populate(&mut self, cx: i32, cz: i32) {
        self.chunks.get_mut(&(cx, cz)).unwrap().populated = true;
        // `ry.I` é falso no jogo: os ganchos dos blocos (`onBlockAdded`/`onBlockRemoved`) rodam também na população
        self.with_hooks(|w| crate::population::populate(w, cx, cz));
    }

    // ------------------------------------------------------------------ blocos

    fn in_range(x: i32, z: i32) -> bool {
        x >= -30_000_000 && z >= -30_000_000 && x < 30_000_000 && z < 30_000_000
    }

    /// `ry.a(x, y, z)`: id do bloco (0 fora da altura; carrega o chunk se preciso).
    pub fn block(&mut self, x: i32, y: i32, z: i32) -> u8 {
        if !Self::in_range(x, z) || y < 0 || y >= H {
            return 0;
        }
        self.load(x >> 4, z >> 4);
        self.chunks[&(x >> 4, z >> 4)].blocks[index((x & 15) as usize, y as usize, (z & 15) as usize)]
    }

    pub fn is_air(&mut self, x: i32, y: i32, z: i32) -> bool {
        self.block(x, y, z) == 0
    }

    /// `ry.d(x, y, z)`: metadado.
    pub fn meta(&mut self, x: i32, y: i32, z: i32) -> u8 {
        if !Self::in_range(x, z) || y < 0 || y >= H {
            return 0;
        }
        self.load(x >> 4, z >> 4);
        self.chunks[&(x >> 4, z >> 4)].meta.get((x & 15) as usize, y as usize, (z & 15) as usize)
    }

    /// `ry.d(x, y, z, id)`: coloca um bloco (metadado 0), atualiza alturas e luz, sem avisar os vizinhos.
    pub fn set_block(&mut self, x: i32, y: i32, z: i32, id: u8) -> bool {
        self.put_block(x, y, z, id, None)
    }

    /// `ry.b(x, y, z, id, meta)`: igual a `set_block`, mas com metadado.
    pub fn set_block_meta(&mut self, x: i32, y: i32, z: i32, id: u8, meta: u8) -> bool {
        self.put_block(x, y, z, id, Some(meta))
    }

    pub(crate) fn put_block(&mut self, x: i32, y: i32, z: i32, id: u8, meta: Option<u8>) -> bool {
        if !Self::in_range(x, z) || y < 0 || y >= H {
            return false;
        }
        self.load(x >> 4, z >> 4);
        let changed = self.chunk_set(x >> 4, z >> 4, (x & 15) as usize, y as usize, (z & 15) as usize, id, meta);
        self.update_light_both(x, y, z);
        changed
    }

    /// `ry.s(x, y, z)`: recalcula a luz do céu e do bloco em volta.
    fn update_light_both(&mut self, x: i32, y: i32, z: i32) {
        self.update_light(SKY, x, y, z);
        self.update_light(BLOCK, x, y, z);
    }

    /// `zx.a(x, y, z, id)`
    pub(crate) fn chunk_set(&mut self, cx: i32, cz: i32, x: usize, y: usize, z: usize, id: u8, meta: Option<u8>) -> bool {
        let c = self.chunks.get_mut(&(cx, cz)).unwrap();
        let col = (z << 4) | x;
        if y as i32 >= c.rain_height[col] - 1 {
            c.rain_height[col] = -999;
        }
        let old_height = c.height_map[col] as usize;
        let old = c.blocks[index(x, y, z)];
        if old == id && meta.map_or(true, |m| c.meta.get(x, y, z) == m) {
            return false;
        }
        c.blocks[index(x, y, z)] = id;
        c.dirty = true;
        if self.hooks && (old == 17 || old == 18) {
            // `aip.d` (tronco) e `qo.d` (folha): as folhas em volta conferem se ainda têm tronco por perto. No `zx.a` original o
            // gancho de remoção roda ANTES de gravar o metadado novo (uma folha que substitui um tronco perde a marca)
            let (rwx, rwz) = (cx * 16 + x as i32, cz * 16 + z as i32);
            self.mark_leaves_for_decay(rwx, y as i32, rwz, if old == 17 { 4 } else { 1 });
        }
        let c = self.chunks.get_mut(&(cx, cz)).unwrap();
        c.meta.set(x, y, z, meta.unwrap_or(0));
        if LIGHT_OPACITY[id as usize] != 0 {
            if y >= old_height {
                self.update_height(cx, cz, x, y + 1, z);
            }
        } else if y + 1 == old_height {
            self.update_height(cx, cz, x, y, z);
        }
        if self.hooks {
            let (wx, wz) = (cx * 16 + x as i32, cz * 16 + z as i32);
            self.changed.push([wx, y as i32, wz]);
            self.on_block_added(wx, y as i32, wz, id);
        }
        true
    }

    /// `zx.g(x, y, z)`: recalcula a altura da coluna e a luz do céu vertical dela.
    fn update_height(&mut self, cx: i32, cz: i32, x: usize, y: usize, z: usize) {
        let (old_height, mut new_height) = {
            let c = &self.chunks[&(cx, cz)];
            let old = c.height_map[(z << 4) | x] as usize;
            (old, old.max(y))
        };
        {
            let c = &self.chunks[&(cx, cz)];
            let base = index(x, 0, z);
            while new_height > 0 && LIGHT_OPACITY[c.blocks[base + new_height - 1] as usize] == 0 {
                new_height -= 1;
            }
        }
        if new_height == old_height {
            return;
        }
        let (wx, wz) = (cx * 16 + x as i32, cz * 16 + z as i32);
        // `ry.i(x, z, y1, y2)`
        self.light_column(wx, wz, new_height as i32, old_height as i32);
        {
            let c = self.chunks.get_mut(&(cx, cz)).unwrap();
            c.height_map[(z << 4) | x] = new_height as u8;
            if (new_height as i32) < c.min_height {
                c.min_height = new_height as i32;
            } else {
                c.min_height = c.height_map.iter().map(|&v| v as i32).fold(H - 1, i32::min);
            }
        }
        // luz do céu vertical da coluna
        {
            let c = self.chunks.get_mut(&(cx, cz)).unwrap();
            if new_height < old_height {
                for yy in new_height..old_height {
                    c.dirty = true;
                    c.sky.set(x, yy, z, 15);
                }
            } else {
                for yy in old_height..new_height {
                    c.sky.set(x, yy, z, 0);
                }
            }
        }
        let mut level = 15i32;
        let mut yy = new_height;
        while yy > 0 && level > 0 {
            yy -= 1;
            let mut op = LIGHT_OPACITY[self.chunks[&(cx, cz)].blocks[index(x, yy, z)] as usize] as i32;
            if op == 0 {
                op = 1;
            }
            level -= op;
            if level < 0 {
                level = 0;
            }
            if let Some(c) = self.chunks.get_mut(&(cx, cz)) {
                c.dirty = true;
            }
            self.chunks.get_mut(&(cx, cz)).unwrap().sky.set(x, yy, z, level as u8);
        }
        let new_h = self.chunks[&(cx, cz)].height_map[(z << 4) | x] as i32;
        let (mut lo, mut hi) = (old_height as i32, new_h);
        if hi < lo {
            std::mem::swap(&mut lo, &mut hi);
        }
        for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1), (0, 0)] {
            self.light_range(wx + dx, wz + dz, lo, hi);
        }
    }

    /// `zx.d(x, z, y1, y2)` (privado): atualiza a luz do céu entre `y1` e `y2` se a região em volta está carregada.
    fn light_range(&mut self, x: i32, z: i32, y1: i32, y2: i32) {
        if y2 > y1 && self.region_loaded(x, H / 2, z, 16) {
            for y in y1..y2 {
                self.update_light(SKY, x, y, z);
            }
        }
    }

    /// `ry.i(x, z, y1, y2)`: atualiza a luz do céu na coluna entre as duas alturas (inclusive).
    fn light_column(&mut self, x: i32, z: i32, mut y1: i32, mut y2: i32) {
        if y1 > y2 {
            std::mem::swap(&mut y1, &mut y2);
        }
        for y in y1..=y2 {
            self.update_light(SKY, x, y, z);
        }
    }

    // ------------------------------------------------------------------ regiões carregadas

    /// `ry.b(x1, y1, z1, x2, y2, z2)`: todos os chunks da caixa estão carregados.
    fn boxed_loaded(&self, x1: i32, y1: i32, z1: i32, x2: i32, y2: i32, z2: i32) -> bool {
        let _ = (y1, y2);
        if y2 >= 0 && y1 < H {
            for cx in (x1 >> 4)..=(x2 >> 4) {
                for cz in (z1 >> 4)..=(z2 >> 4) {
                    if !self.is_loaded(cx, cz) {
                        return false;
                    }
                }
            }
            true
        } else {
            false
        }
    }

    /// `ry.e(x, y, z, r)`
    pub fn region_loaded(&self, x: i32, y: i32, z: i32, r: i32) -> bool {
        self.boxed_loaded(x - r, y - r, z - r, x + r, y + r, z + r)
    }

    // ------------------------------------------------------------------ luz

    /// `ry.b(bn, x, y, z)`: valor armazenado (com y preso à faixa); 0 se o chunk não está carregado.
    pub fn stored_light(&self, kind: usize, x: i32, y: i32, z: i32) -> i32 {
        let y = y.clamp(0, H - 1);
        if !Self::in_range(x, z) {
            return if kind == SKY { 15 } else { 0 };
        }
        match self.chunk(x >> 4, z >> 4) {
            None => 0,
            Some(c) => {
                let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
                (if kind == SKY { c.sky.get(lx, y as usize, lz) } else { c.block_light.get(lx, y as usize, lz) }) as i32
            }
        }
    }

    /// `ry.a(bn, x, y, z)`: luz, usando o máximo dos vizinhos em blocos "especiais" (degraus, lajes).
    pub fn light(&mut self, kind: usize, x: i32, y: i32, z: i32) -> i32 {
        let mut y = y;
        if y < 0 {
            y = 0;
        }
        if y >= H && kind == SKY {
            return 15;
        }
        if y >= 0 && y < H && Self::in_range(x, z) {
            if !self.is_loaded(x >> 4, z >> 4) {
                return 0;
            }
            if USES_NEIGHBOR_LIGHT[self.block(x, y, z) as usize] {
                let mut best = self.stored_light(kind, x, y + 1, z);
                for (dx, dz) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
                    best = best.max(self.stored_light(kind, x + dx, y, z + dz));
                }
                best
            } else {
                self.stored_light(kind, x, y, z)
            }
        } else if kind == SKY {
            15
        } else {
            0
        }
    }

    /// `ry.a(bn, x, y, z, valor)`
    fn put_light(&mut self, kind: usize, x: i32, y: i32, z: i32, value: i32) {
        if Self::in_range(x, z) && y >= 0 && y < H && self.is_loaded(x >> 4, z >> 4) {
            let c = self.chunks.get_mut(&(x >> 4, z >> 4)).unwrap();
            let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
            if kind == SKY {
                c.dirty = true;
                c.sky.set(lx, y as usize, lz, value as u8);
            } else {
                c.dirty = true;
                c.block_light.set(lx, y as usize, lz, value as u8);
            }
        }
    }

    /// `ry.l(x, y, z)`: o bloco vê o céu (está na altura do mapa ou acima).
    pub fn can_see_sky(&mut self, x: i32, y: i32, z: i32) -> bool {
        self.load(x >> 4, z >> 4);
        let c = &self.chunks[&(x >> 4, z >> 4)];
        y >= c.height_map[(((z & 15) << 4) | (x & 15)) as usize] as i32
    }

    /// `ry.a(int, int, int, int, int, int)`: o valor que a luz do céu deveria ter neste bloco.
    fn wanted_sky(&mut self, x: i32, y: i32, z: i32, opacity: i32) -> i32 {
        if self.can_see_sky(x, y, z) {
            return 15;
        }
        let opacity = if opacity == 0 { 1 } else { opacity };
        let mut best = 0;
        for i in 0..6 {
            let s = (i % 2) * 2 - 1;
            let nx = x + i / 2 % 3 / 2 * s;
            let ny = y + (i / 2 + 1) % 3 / 2 * s;
            let nz = z + (i / 2 + 2) % 3 / 2 * s;
            best = best.max(self.stored_light(SKY, nx, ny, nz) - opacity);
        }
        best
    }

    /// `ry.d(int, int, int, int, int, int)`: o valor que a luz de bloco deveria ter neste bloco.
    fn wanted_block(&mut self, x: i32, y: i32, z: i32, id: u8, opacity: i32) -> i32 {
        let mut best = LIGHT_EMISSION[id as usize] as i32;
        for (dx, dy, dz) in [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)] {
            best = best.max(self.stored_light(BLOCK, x + dx, y + dy, z + dz) - opacity);
        }
        best
    }

    fn wanted(&mut self, kind: usize, current: i32, x: i32, y: i32, z: i32, id: u8, opacity: i32) -> i32 {
        let _ = current;
        if kind == SKY { self.wanted_sky(x, y, z, opacity) } else { self.wanted_block(x, y, z, id, opacity) }
    }

    /// `ry.c(bn, x, y, z)`: propagação de luz (BFS) a partir do bloco; só roda se os chunks num raio de 17 estão carregados.
    pub fn update_light(&mut self, kind: usize, x: i32, y: i32, z: i32) {
        if !self.region_loaded(x, y, z, 17) {
            return;
        }
        let mut head = 0usize;
        let mut tail = 0usize;
        let current = self.stored_light(kind, x, y, z);
        let id = self.block(x, y, z);
        let mut opacity = LIGHT_OPACITY[id as usize] as i32;
        if opacity == 0 {
            opacity = 1;
        }
        let wanted = self.wanted(kind, current, x, y, z, id, opacity);
        if wanted > current {
            self.queue[tail] = 133152;
            tail += 1;
        } else if wanted < current {
            self.queue[tail] = 133152 + (current << 18);
            tail += 1;
            while head < tail {
                let entry = self.queue[head];
                head += 1;
                let nx = (entry & 63) - 32 + x;
                let ny = (entry >> 6 & 63) - 32 + y;
                let nz = (entry >> 12 & 63) - 32 + z;
                let level = entry >> 18 & 15;
                let stored = self.stored_light(kind, nx, ny, nz);
                if stored == level {
                    self.put_light(kind, nx, ny, nz, 0);
                    if level > 0 {
                        let (ax, ay, az) = ((nx - x).abs(), (ny - y).abs(), (nz - z).abs());
                        if ax + ay + az < 17 {
                            for i in 0..6 {
                                let s = (i % 2) * 2 - 1;
                                let px = nx + i / 2 % 3 / 2 * s;
                                let py = ny + (i / 2 + 1) % 3 / 2 * s;
                                let pz = nz + (i / 2 + 2) % 3 / 2 * s;
                                let neighbor = self.stored_light(kind, px, py, pz);
                                let mut op = LIGHT_OPACITY[self.block(px, py, pz) as usize] as i32;
                                if op == 0 {
                                    op = 1;
                                }
                                if neighbor == level - op {
                                    self.queue[tail] = (px - x + 32) + ((py - y + 32) << 6) + ((pz - z + 32) << 12) + ((level - op) << 18);
                                    tail += 1;
                                }
                            }
                        }
                    }
                }
            }
            head = 0;
        }
        while head < tail {
            let entry = self.queue[head];
            head += 1;
            let nx = (entry & 63) - 32 + x;
            let ny = (entry >> 6 & 63) - 32 + y;
            let nz = (entry >> 12 & 63) - 32 + z;
            let stored = self.stored_light(kind, nx, ny, nz);
            let id = self.block(nx, ny, nz);
            let mut op = LIGHT_OPACITY[id as usize] as i32;
            if op == 0 {
                op = 1;
            }
            let wanted = self.wanted(kind, stored, nx, ny, nz, id, op);
            if wanted != stored {
                self.put_light(kind, nx, ny, nz, wanted);
                if wanted > stored {
                    let (ax, ay, az) = ((nx - x).abs(), (ny - y).abs(), (nz - z).abs());
                    if ax + ay + az < 17 && tail < self.queue.len() - 6 {
                        for (dx, dy, dz) in [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)] {
                            if self.stored_light(kind, nx + dx, ny + dy, nz + dz) < wanted {
                                self.queue[tail] = (nx + dx - x + 32) + ((ny + dy - y + 32) << 6) + ((nz + dz - z + 32) << 12);
                                tail += 1;
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ consultas usadas pela população

    /// `ry.e(x, y, z)`: material do bloco.
    pub fn material_of(&mut self, x: i32, y: i32, z: i32) -> Material {
        let id = self.block(x, y, z);
        material(id)
    }

    /// `ry.f(x, z)`: altura do topo do primeiro bloco que bloqueia movimento (exceto folhas, material `i`), +1.
    pub fn top_solid(&mut self, x: i32, z: i32) -> i32 {
        self.load(x >> 4, z >> 4);
        let mut y = H - 1;
        while y > 0 {
            let id = self.chunks[&(x >> 4, z >> 4)].blocks[index((x & 15) as usize, y as usize, (z & 15) as usize)];
            if id != 0 && MATERIAL_D[id as usize] && MATERIAL_ID[id as usize] != MATERIAL_LEAVES {
                return y + 1;
            }
            y -= 1;
        }
        -1
    }

    /// `ry.d(x, z)` / `zx.b(x, z)`: mapa de alturas.
    pub fn height_at(&mut self, x: i32, z: i32) -> i32 {
        self.load(x >> 4, z >> 4);
        self.chunks[&(x >> 4, z >> 4)].height_map[(((z & 15) << 4) | (x & 15)) as usize] as i32
    }

    /// `ry.e(x, z)`: altura da precipitação (`zx.c(x, z)`): o primeiro bloco de cima que bloqueia movimento ou é líquido, +1.
    pub fn rain_height(&mut self, x: i32, z: i32) -> i32 {
        self.load(x >> 4, z >> 4);
        let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
        let key = (x >> 4, z >> 4);
        let cached = self.chunks[&key].rain_height[(lz << 4) | lx];
        if cached != -999 {
            return cached;
        }
        let mut y = H - 1;
        let mut result = -1;
        while y > 0 && result == -1 {
            let id = self.chunks[&key].blocks[index(lx, y as usize, lz)];
            let (blocks_movement, liquid) = if id == 0 { (false, false) } else { (MATERIAL_D[id as usize], MATERIAL_A_LIQUID[id as usize]) };
            if !blocks_movement && !liquid {
                y -= 1;
            } else {
                result = y + 1;
            }
        }
        self.chunks.get_mut(&key).unwrap().rain_height[(lz << 4) | lx] = result;
        result
    }

    /// Bioma de cada coluna (`ry.a().a(x, z)`), do chunk já carregado.
    pub fn biome_at(&mut self, x: i32, z: i32) -> &'static crate::biome::Biome {
        let b = self.terrain.block_biomes(x >> 4, z >> 4);
        b[(((z & 15) << 4) | (x & 15)) as usize]
    }
}

/// Índice de `p.i` (folhas) em `MATERIAL_ID`: a identidade do material importa em `ry.f(x, z)`.
pub const MATERIAL_LEAVES: u8 = 8;

/// O material de um bloco (`yy.k[id].bZ`; o ar é `p.a`), com os métodos de `p` que a geração usa.
#[derive(Clone, Copy, Debug)]
pub struct Material {
    /// `p.a()`: líquido.
    pub liquid: bool,
    /// `p.b()`: sólido.
    pub solid: bool,
    /// `p.d()`: bloqueia o movimento.
    pub blocks_movement: bool,
    /// Qual constante de `p` é (a = 0, b = 1, ...).
    pub kind: u8,
}

pub fn material(id: u8) -> Material {
    Material {
        liquid: MATERIAL_A_LIQUID[id as usize],
        solid: MATERIAL_B_SOLID[id as usize],
        blocks_movement: MATERIAL_D[id as usize],
        kind: MATERIAL_ID[id as usize],
    }
}

impl World {
    /// `ry.m(x, y, z)`: claridade (o maior entre luz do céu e de bloco, sem escurecimento).
    pub fn brightness(&mut self, x: i32, y: i32, z: i32) -> i32 {
        if y < 0 {
            return 0;
        }
        let y = y.min(H - 1);
        self.load(x >> 4, z >> 4);
        let c = &self.chunks[&(x >> 4, z >> 4)];
        let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
        c.sky.get(lx, y as usize, lz).max(c.block_light.get(lx, y as usize, lz)) as i32
    }

    /// `ry.g(x, y, z)`: o bloco é um cubo "normal" (material sólido que bloqueia e `yy.b()`).
    /// Um bloco sólido onde a placa em pé se apoia (cubos, cercas, degraus...: qualquer coisa que não seja ar, líquido ou planta).
    pub fn is_normal_cube_solid(&mut self, x: i32, y: i32, z: i32) -> bool {
        let id = self.block(x, y, z);
        id != 0 && !matches!(id, 6 | 8..=11 | 31 | 32 | 37..=40 | 50 | 51 | 55 | 59 | 65 | 66 | 69 | 70 | 72 | 75..=78 | 83 | 106)
    }

    pub fn is_normal_cube(&mut self, x: i32, y: i32, z: i32) -> bool {
        let id = self.block(x, y, z);
        id != 0 && crate::block_data::MATERIAL_J[id as usize] && crate::block_data::BLOCK_B[id as usize]
    }
}
