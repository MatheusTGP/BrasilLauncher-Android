use crate::block::BlockId;

pub const CHUNK_W: usize = 16;

/// Uma coluna 16×altura×16. A altura depende da versão (128 na 1.0, 256 depois).
#[derive(Clone)]
pub struct Chunk {
    pub cx: i32,
    pub cz: i32,
    pub height: usize,
    blocks: Vec<BlockId>,
    /// Luz do céu e de bloco (0..15) por célula, no mesmo índice de `blocks`.
    pub sky: Vec<u8>,
    pub block_light: Vec<u8>,
    /// Metadado (4 bits) por célula: cor da lã, tipo da madeira, altura da água...
    pub meta: Vec<u8>,
}

impl Chunk {
    pub fn new(cx: i32, cz: i32, height: usize) -> Self {
        Self { cx, cz, height, blocks: vec![0; CHUNK_W * CHUNK_W * height], sky: vec![15; CHUNK_W * CHUNK_W * height], block_light: vec![0; CHUNK_W * CHUNK_W * height], meta: vec![0; CHUNK_W * CHUNK_W * height] }
    }

    #[inline]
    fn index(&self, x: usize, y: usize, z: usize) -> usize {
        (y * CHUNK_W + z) * CHUNK_W + x
    }

    /// Índice de uma célula nos vetores de luz (`sky`, `block_light`).
    #[inline]
    pub fn light_index(&self, x: usize, y: usize, z: usize) -> usize {
        self.index(x, y, z)
    }

    #[inline]
    pub fn get(&self, x: usize, y: usize, z: usize) -> BlockId {
        self.blocks[self.index(x, y, z)]
    }

    #[inline]
    pub fn set(&mut self, x: usize, y: usize, z: usize, id: BlockId) {
        let i = self.index(x, y, z);
        self.blocks[i] = id;
    }

    /// Troca o chunk inteiro pelo estado da versão (blocos, metadados e luz). Devolve se algo mudou.
    pub fn replace_all(&mut self, blocks: Vec<BlockId>, meta: Vec<u8>, sky: Vec<u8>, block_light: Vec<u8>) -> bool {
        let changed = self.blocks != blocks || self.meta != meta || self.sky != sky || self.block_light != block_light;
        self.blocks = blocks;
        self.meta = meta;
        self.sky = sky;
        self.block_light = block_light;
        changed
    }

    /// Y do bloco mais alto que não é ar na coluna, ou -1.
    pub fn top(&self, x: usize, z: usize) -> i32 {
        (0..self.height).rev().find(|&y| self.get(x, y, z) != 0).map(|y| y as i32).unwrap_or(-1)
    }
}
