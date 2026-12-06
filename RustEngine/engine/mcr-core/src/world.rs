use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use crate::{block::BlockId, chunk::Chunk, chunk::CHUNK_W, version::ChunkGenerator};

/// Os chunks carregados e quem os gera. A geração em si vem da versão do jogo ([`ChunkGenerator`]).
pub struct World {
    pub height: usize,
    chunks: HashMap<(i32, i32), Chunk>,
    generator: Arc<dyn ChunkGenerator>,
    /// Chunks cujas atualizações chegaram antes de o chunk (gerado em segundo plano) ser inserido.
    missed: HashSet<(i32, i32)>,
    pending_drops: Vec<(i32, i32, i32, u16, u8)>,
    pending_spills: Vec<(i32, i32, i32, crate::inventory::ItemStack)>,
    pending_bolts: Vec<[i32; 3]>,
    pending_primed: Vec<[i32; 3]>,
    pending_sounds: Vec<(&'static str, [f64; 3], f32, f32)>,
}

impl World {
    pub fn new(height: usize, generator: Box<dyn ChunkGenerator>) -> Self {
        Self { height, chunks: HashMap::new(), generator: Arc::from(generator), missed: HashSet::new(), pending_drops: Vec::new(), pending_spills: Vec::new(), pending_bolts: Vec::new(), pending_primed: Vec::new(), pending_sounds: Vec::new() }
    }

    pub fn has(&self, cx: i32, cz: i32) -> bool {
        self.chunks.contains_key(&(cx, cz))
    }

    pub fn chunk(&self, cx: i32, cz: i32) -> Option<&Chunk> {
        self.chunks.get(&(cx, cz))
    }

    /// Gera o chunk se ainda não existe. Devolve true se gerou agora.
    pub fn ensure(&mut self, cx: i32, cz: i32) -> bool {
        if self.has(cx, cz) {
            return false;
        }
        let chunk = self.generator.generate(cx, cz);
        self.chunks.insert((cx, cz), chunk);
        true
    }

    /// O gerador compartilhado, para gerar chunks em outra thread.
    pub fn generator_handle(&self) -> Arc<dyn ChunkGenerator> {
        self.generator.clone()
    }

    /// Insere um chunk que foi gerado em segundo plano. Se o mundo mudou nele enquanto era gerado, a cópia é refeita (é barato: o mundo da versão já o tem).
    pub fn insert_generated(&mut self, cx: i32, cz: i32, chunk: Chunk) {
        if self.chunks.contains_key(&(cx, cz)) {
            return;
        }
        let chunk = if self.missed.remove(&(cx, cz)) { self.generator.generate(cx, cz) } else { chunk };
        self.chunks.insert((cx, cz), chunk);
    }

    /// Uma cópia só com os 3×3 chunks em volta de `(cx, cz)`, para malhar em outra thread sem tocar no mundo.
    pub fn snapshot(&self, cx: i32, cz: i32) -> World {
        let mut chunks = HashMap::new();
        for dx in -1..=1 {
            for dz in -1..=1 {
                if let Some(c) = self.chunks.get(&(cx + dx, cz + dz)) {
                    chunks.insert((cx + dx, cz + dz), c.clone());
                }
            }
        }
        World { height: self.height, chunks, generator: Arc::new(NoGenerator), missed: HashSet::new(), pending_drops: Vec::new(), pending_spills: Vec::new(), pending_bolts: Vec::new(), pending_primed: Vec::new(), pending_sounds: Vec::new() }
    }

    pub fn unload(&mut self, cx: i32, cz: i32) {
        self.chunks.remove(&(cx, cz));
    }

    pub fn loaded(&self) -> impl Iterator<Item = (i32, i32)> + '_ {
        self.chunks.keys().copied()
    }

    /// Bloco nas coordenadas do mundo; ar fora da altura ou em chunk não carregado.
    pub fn block(&self, x: i32, y: i32, z: i32) -> BlockId {
        if y < 0 || y >= self.height as i32 {
            return 0;
        }
        let w = CHUNK_W as i32;
        match self.chunks.get(&(x.div_euclid(w), z.div_euclid(w))) {
            Some(c) => c.get(x.rem_euclid(w) as usize, y as usize, z.rem_euclid(w) as usize),
            None => 0,
        }
    }

    /// Aplica o que a versão produziu (chunks inteiros e blocos quebrados). Devolve os chunks cuja malha ficou velha.
    fn apply_delta(&mut self, delta: crate::version::WorldDelta) -> Vec<(i32, i32)> {
        let mut dirty = Vec::new();
        for p in delta.patches {
            if let Some(c) = self.chunks.get_mut(&(p.cx, p.cz)) {
                if c.replace_all(p.blocks, p.meta, p.sky, p.block_light) {
                    dirty.push((p.cx, p.cz));
                }
            } else {
                self.missed.insert((p.cx, p.cz));
            }
        }
        self.pending_drops.extend(delta.broken);
        self.pending_spills.extend(delta.spilled);
        self.pending_bolts.extend(delta.lightning);
        self.pending_primed.extend(delta.primed);
        self.pending_sounds.extend(delta.sounds);
        dirty
    }

    /// Um tique de jogo do mundo da versão (líquidos, blocos que caem...). Devolve os chunks que mudaram.
    pub fn tick(&mut self, time: i64, center: (i32, i32)) -> Vec<(i32, i32)> {
        let delta = self.generator.tick(time, center);
        self.apply_delta(delta)
    }

    /// Liga o salvamento do mundo numa pasta (e passa a ler dela os chunks já salvos).
    pub fn set_save_dir(&self, dir: Option<std::path::PathBuf>) {
        self.generator.set_save_dir(dir);
    }

    /// Liga ou desliga as estruturas da geração (`ChunkGenerator::set_structures`).
    pub fn set_structures(&self, on: bool) {
        self.generator.set_structures(on);
    }

    /// Salva os chunks alterados. Devolve quantos.
    pub fn save(&self) -> usize {
        self.generator.save()
    }

    /// A tela do baú ou da fornalha em `(x, y, z)`.
    pub fn open_tile(&self, x: i32, y: i32, z: i32) -> Option<Box<dyn crate::version::Container>> {
        self.generator.open_tile(x, y, z)
    }

    /// O tempo do mundo (chuva, tempestade, clarão do raio).
    pub fn weather(&self) -> crate::version::Weather {
        self.generator.weather()
    }

    pub fn set_entities(&self, entities: Vec<[f64; 4]>) {
        self.generator.set_entities(entities);
    }

    pub fn signs_near(&self, cx: i32, cz: i32, radius: i32) -> Vec<([i32; 3], [String; 4])> {
        self.generator.signs_near(cx, cz, radius)
    }

    pub fn set_sign(&self, x: i32, y: i32, z: i32, lines: [String; 4]) {
        self.generator.set_sign(x, y, z, lines);
    }

    /// Pó de osso: devolve se funcionou e os chunks cuja malha ficou velha.
    pub fn bone_meal(&mut self, x: i32, y: i32, z: i32) -> (bool, Vec<(i32, i32)>) {
        match self.generator.bone_meal(x, y, z) {
            Some(delta) => (true, self.apply_delta(delta)),
            None => (false, Vec::new()),
        }
    }

    pub fn set_weather(&self, rain: bool, thunder: bool) {
        self.generator.set_weather(rain, thunder);
    }

    /// O clima de cada coluna de um chunk (0 sem chuva, 1 chuva, 2 neve).
    pub fn climate(&self, cx: i32, cz: i32) -> Option<Vec<u8>> {
        self.generator.climate(cx, cz)
    }

    /// Os sons do mundo desde a última chamada.
    pub fn take_sounds(&mut self) -> Vec<(&'static str, [f64; 3], f32, f32)> {
        std::mem::take(&mut self.pending_sounds)
    }

    /// As dinamites que pegaram fogo desde a última chamada.
    pub fn take_primed(&mut self) -> Vec<[i32; 3]> {
        std::mem::take(&mut self.pending_primed)
    }

    /// Os raios que caíram desde a última chamada.
    pub fn take_bolts(&mut self) -> Vec<[i32; 3]> {
        std::mem::take(&mut self.pending_bolts)
    }

    /// Os itens que baús e fornalhas desfeitos soltaram desde a última chamada.
    pub fn take_spills(&mut self) -> Vec<(i32, i32, i32, crate::inventory::ItemStack)> {
        std::mem::take(&mut self.pending_spills)
    }

    /// Os blocos que se quebraram sozinhos desde a última chamada: `(x, y, z, id, meta)`.
    pub fn take_drops(&mut self) -> Vec<(i32, i32, i32, u16, u8)> {
        std::mem::take(&mut self.pending_drops)
    }

    /// Luz `(céu, bloco)` numa célula: 15 de céu acima do mundo, nada abaixo, e céu aberto em chunk não carregado.
    pub fn light(&self, x: i32, y: i32, z: i32) -> (u8, u8) {
        if y < 0 {
            return (0, 0);
        }
        if y >= self.height as i32 {
            return (15, 0);
        }
        let w = CHUNK_W as i32;
        match self.chunks.get(&(x.div_euclid(w), z.div_euclid(w))) {
            Some(c) => {
                let i = c.light_index(x.rem_euclid(w) as usize, y as usize, z.rem_euclid(w) as usize);
                (c.sky[i], c.block_light[i])
            }
            None => (15, 0),
        }
    }

    /// Metadado da célula (0 fora do mundo ou em chunk não carregado).
    pub fn meta(&self, x: i32, y: i32, z: i32) -> u8 {
        if y < 0 || y >= self.height as i32 {
            return 0;
        }
        let w = CHUNK_W as i32;
        match self.chunks.get(&(x.div_euclid(w), z.div_euclid(w))) {
            Some(c) => c.meta[c.light_index(x.rem_euclid(w) as usize, y as usize, z.rem_euclid(w) as usize)],
            None => 0,
        }
    }

    /// Os quatro vizinhos existem (precisam para a malha não ter faces falsas na borda).
    pub fn neighbors_loaded(&self, cx: i32, cz: i32) -> bool {
        self.has(cx - 1, cz) && self.has(cx + 1, cz) && self.has(cx, cz - 1) && self.has(cx, cz + 1)
    }
}

impl crate::version::BlockView for World {
    fn meta(&self, x: i32, y: i32, z: i32) -> u8 {
        World::meta(self, x, y, z)
    }

    fn block_id(&self, x: i32, y: i32, z: i32) -> u16 {
        self.block(x, y, z)
    }

    fn column_loaded(&self, x: i32, z: i32) -> bool {
        self.has(x.div_euclid(CHUNK_W as i32), z.div_euclid(CHUNK_W as i32))
    }

    fn light(&self, x: i32, y: i32, z: i32) -> (u8, u8) {
        World::light(self, x, y, z)
    }
}

impl World {
    /// Troca o bloco numa posição do mundo (quebrar e colocar). Devolve os chunks cuja malha ficou velha: o do bloco e, se ele fica na
    /// borda, os vizinhos. Vazio se o chunk não existe ou a altura é inválida.
    pub fn set_block(&mut self, x: i32, y: i32, z: i32, id: BlockId) -> Vec<(i32, i32)> {
        self.set_block_meta(x, y, z, id, 0)
    }

    /// Igual a [`World::set_block`], com metadado.
    pub fn set_block_meta(&mut self, x: i32, y: i32, z: i32, id: BlockId, meta: u8) -> Vec<(i32, i32)> {
        let w = CHUNK_W as i32;
        let (cx, cz) = (x.div_euclid(w), z.div_euclid(w));
        if y < 0 || y >= self.height as i32 {
            return Vec::new();
        }
        let Some(chunk) = self.chunks.get_mut(&(cx, cz)) else { return Vec::new() };
        chunk.set(x.rem_euclid(w) as usize, y as usize, z.rem_euclid(w) as usize, id);
        let mi = chunk.light_index(x.rem_euclid(w) as usize, y as usize, z.rem_euclid(w) as usize);
        chunk.meta[mi] = meta & 15;
        let mut dirty = vec![(cx, cz)];
        // a versão recalcula a luz e devolve o que mudou
        let delta = self.generator.edit(x, y, z, id, meta & 15);
        dirty.extend(self.apply_delta(delta));
        let (lx, lz) = (x.rem_euclid(w), z.rem_euclid(w));
        if lx == 0 {
            dirty.push((cx - 1, cz));
        }
        if lx == w - 1 {
            dirty.push((cx + 1, cz));
        }
        if lz == 0 {
            dirty.push((cx, cz - 1));
        }
        if lz == w - 1 {
            dirty.push((cx, cz + 1));
        }
        dirty
    }
}

/// O gerador das cópias de [`World::snapshot`]: elas só servem para ler blocos e luz.
struct NoGenerator;

impl ChunkGenerator for NoGenerator {
    fn generate(&self, cx: i32, cz: i32) -> Chunk {
        Chunk::new(cx, cz, 128)
    }
}
