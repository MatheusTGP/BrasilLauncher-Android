//! Blocos. O registro pertence à versão do jogo; o núcleo só consulta.
pub type BlockId = u16;
pub const AIR: BlockId = 0;

/// Como o bloco entra na malha.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Render {
    /// Não desenha (ar).
    None,
    /// Cubo opaco.
    Opaque,
    /// Cubo recortado: some o pixel com alpha < 0.5 (folhas, vidro). Não esconde as faces vizinhas.
    Cutout,
    /// Cubo translúcido (água).
    Translucent,
}

/// A forma do bloco na malha (os tipos de desenho do `RenderBlocks` do 1.0).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Shape {
    /// Cubo (as faces vêm de `tiles`).
    Cube,
    /// Caixa menor que a célula (lajes, neve, plataformas, cama...): usa `bounds`.
    Boxed,
    /// Plantas em X (flores, mudas, grama alta, teia).
    Cross,
    /// Plantações em # (trigo).
    Crops,
    Torch,
    Ladder,
    Rail,
    Cactus,
    Fence,
    Stairs,
    Door,
    /// Água e lava: a altura da superfície vem do metadado.
    Liquid,
    Vine,
    LilyPad,
    Wire,
    Fire,
    Sign,
    Pane,
    /// Baú (render type 22): uma caixa de 14/16, com a tampa; sem o modelo da entidade, usa as texturas do terreno.
    Chest,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Tint {
    None,
    Grass,
    Foliage,
}

#[derive(Clone, Debug)]
pub struct BlockInfo {
    pub name: &'static str,
    pub render: Render,
    /// Colide com o jogador.
    pub solid: bool,
    /// Textura de cada face, na ordem `[topo, base, norte(-z), sul(+z), oeste(-x), leste(+x)]`, como índices do atlas.
    pub tiles: [u16; 6],
    /// Qual face recebe a cor do bioma.
    pub tint_top: Tint,
    pub tint_side: Tint,
    pub shape: Shape,
    /// Caixa do bloco `[minx, miny, minz, maxx, maxy, maxz]` dentro da célula (usada por `Shape::Boxed`).
    pub bounds: [f32; 6],
}

impl BlockInfo {
    pub fn cube(name: &'static str, tile: u16) -> Self {
        Self { name, render: Render::Opaque, solid: true, tiles: [tile; 6], tint_top: Tint::None, tint_side: Tint::None, shape: Shape::Cube, bounds: [0.0, 0.0, 0.0, 1.0, 1.0, 1.0] }
    }

    pub fn top_side_bottom(name: &'static str, top: u16, side: u16, bottom: u16) -> Self {
        Self { tiles: [top, bottom, side, side, side, side], ..Self::cube(name, side) }
    }
}

#[derive(Clone)]
pub struct BlockRegistry {
    blocks: Vec<Option<BlockInfo>>,
    /// Texturas que mudam com o metadado: `[face][meta]` na ordem topo, base, norte, sul, oeste, leste.
    meta_tiles: std::collections::HashMap<BlockId, [[u16; 16]; 6]>,
    /// Caixas que mudam com o metadado (degraus, portas, neve...).
    meta_bounds: std::collections::HashMap<BlockId, [[f32; 6]; 16]>,
}

impl BlockRegistry {
    pub fn new() -> Self {
        let mut r = Self { blocks: Vec::new(), meta_tiles: Default::default(), meta_bounds: Default::default() };
        r.set(AIR, BlockInfo { render: Render::None, solid: false, ..BlockInfo::cube("air", 0) });
        r
    }

    pub fn set(&mut self, id: BlockId, info: BlockInfo) {
        let i = id as usize;
        if self.blocks.len() <= i {
            self.blocks.resize(i + 1, None);
        }
        self.blocks[i] = Some(info);
    }

    pub fn set_meta_bounds(&mut self, id: BlockId, b: [[f32; 6]; 16]) {
        self.meta_bounds.insert(id, b);
    }

    /// A caixa do bloco com esse metadado.
    pub fn bounds(&self, id: BlockId, meta: u8) -> [f32; 6] {
        if let Some(b) = self.meta_bounds.get(&id) {
            return b[(meta & 15) as usize];
        }
        self.get(id).map(|i| i.bounds).unwrap_or([0.0, 0.0, 0.0, 1.0, 1.0, 1.0])
    }

    pub fn set_meta_tiles(&mut self, id: BlockId, tiles: [[u16; 16]; 6]) {
        self.meta_tiles.insert(id, tiles);
    }

    /// A textura da face `face` (0 topo … 5 leste) do bloco com esse metadado.
    pub fn tile(&self, id: BlockId, face: usize, meta: u8) -> u16 {
        if let Some(t) = self.meta_tiles.get(&id) {
            return t[face][(meta & 15) as usize];
        }
        self.get(id).map(|b| b.tiles[face]).unwrap_or(0)
    }

    pub fn get(&self, id: BlockId) -> Option<&BlockInfo> {
        self.blocks.get(id as usize).and_then(|b| b.as_ref())
    }

    /// Cubo que esconde a face do vizinho.
    pub fn hides_neighbor(&self, id: BlockId) -> bool {
        matches!(self.get(id), Some(b) if b.render == Render::Opaque)
    }

    pub fn render_of(&self, id: BlockId) -> Render {
        self.get(id).map(|b| b.render).unwrap_or(Render::None)
    }

    pub fn is_solid(&self, id: BlockId) -> bool {
        self.get(id).map(|b| b.solid).unwrap_or(false)
    }
}

impl Default for BlockRegistry {
    fn default() -> Self {
        Self::new()
    }
}
