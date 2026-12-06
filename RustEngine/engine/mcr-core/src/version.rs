//! O contrato entre o motor e uma versão do Minecraft. Para acrescentar a 1.7.10 ou a 1.12.2 basta um novo crate que implemente
//! [`GameVersion`]; o renderizador, a câmera, o streaming de chunks e o app não mudam.
use crate::{
    assets::Atlas,
    assets::Jar,
    block::{BlockId, BlockRegistry},
    chunk::Chunk,
    inventory::{Inventory, ItemRules, ItemStack},
    jrandom::JavaRandom,
};

/// A luz nova de um chunk depois de uma edição (mesmo índice de [`Chunk`]).
pub struct ChunkPatch {
    pub cx: i32,
    pub cz: i32,
    pub blocks: Vec<BlockId>,
    pub meta: Vec<u8>,
    pub sky: Vec<u8>,
    pub block_light: Vec<u8>,
}

/// O que um tique ou uma edição do mundo da versão produziu: os chunks que mudaram por inteiro e os blocos que se quebraram sozinhos
/// (tochas sem apoio, plantas sem solo, o que a água levou): `(x, y, z, id, meta)`, para o app soltar os itens.
#[derive(Default)]
pub struct WorldDelta {
    pub patches: Vec<ChunkPatch>,
    pub broken: Vec<(i32, i32, i32, u16, u8)>,
    /// Itens que saíram de um baú ou fornalha desfeitos: `(x, y, z, pilha)`.
    pub spilled: Vec<(i32, i32, i32, crate::inventory::ItemStack)>,
    /// Raios que caíram: `[x, y, z]`.
    pub lightning: Vec<[i32; 3]>,
    /// Dinamites que pegaram fogo: `[x, y, z]`.
    pub primed: Vec<[i32; 3]>,
    /// Sons do mundo (portas, pistões, bloco musical): `(nome, posição, volume, tom)`.
    pub sounds: Vec<(&'static str, [f64; 3], f32, f32)>,
}

/// O tempo: chuva e tempestade (0 a 1; o valor do tique anterior e o atual para interpolar) e o clarão do raio.
#[derive(Clone, Copy, Debug, Default)]
pub struct Weather {
    pub rain: f32,
    pub thunder: f32,
    pub rain_next: f32,
    pub thunder_next: f32,
    pub flash: i32,
}

pub trait ChunkGenerator: Send + Sync {
    fn generate(&self, cx: i32, cz: i32) -> Chunk;
    /// O jogador trocou um bloco: a versão atualiza o mundo dela (luz, persistência) e devolve a luz nova dos chunks afetados.
    fn edit(&self, _x: i32, _y: i32, _z: i32, _id: u16, _meta: u8) -> WorldDelta {
        WorldDelta::default()
    }
    /// Onde o mundo da versão guarda os chunks (e de onde lê os que já foram salvos); `None` desliga o salvamento.
    fn set_save_dir(&self, _dir: Option<std::path::PathBuf>) {}
    /// "Generate Structures" do mundo (minas, vilas, fortalezas); só vale para os chunks gerados depois.
    fn set_structures(&self, _on: bool) {}
    /// O tempo do mundo da versão.
    fn weather(&self) -> Weather {
        Weather::default()
    }
    /// Onde estão o jogador (tipo 0), os mobs (0) e os itens soltos (1): `[x, y, z, tipo]`. Placas de pressão usam.
    fn set_entities(&self, _entities: Vec<[f64; 4]>) {}
    /// As placas com texto perto do chunk `(cx, cz)` (raio em chunks): `([x, y, z], linhas)`.
    fn signs_near(&self, _cx: i32, _cz: i32, _radius: i32) -> Vec<([i32; 3], [String; 4])> {
        Vec::new()
    }
    /// Grava o texto de uma placa (`xe`, 4 linhas de até 15 letras).
    fn set_sign(&self, _x: i32, _y: i32, _z: i32, _lines: [String; 4]) {}
    /// Pó de osso (`ev`, corante 15) no bloco: devolve se fez efeito e o que mudou.
    fn bone_meal(&self, _x: i32, _y: i32, _z: i32) -> Option<WorldDelta> {
        None
    }
    /// Liga ou desliga a chuva e a tempestade na hora (testes e comandos).
    fn set_weather(&self, _rain: bool, _thunder: bool) {}
    /// O clima de cada coluna do chunk (0 sem chuva, 1 chuva, 2 neve), 256 valores.
    fn climate(&self, _cx: i32, _cz: i32) -> Option<Vec<u8>> {
        None
    }
    /// A tela do baú ou da fornalha em `(x, y, z)` (cria o conteúdo vazio se ainda não existe). `None` se o bloco não tem tela ou está tapado.
    fn open_tile(&self, _x: i32, _y: i32, _z: i32) -> Option<Box<dyn Container>> {
        None
    }
    /// Grava os chunks que mudaram. Devolve quantos.
    fn save(&self) -> usize {
        0
    }
    /// Um tique de jogo do mundo (`time` já avançado; `center` é o chunk do jogador, em volta do qual os blocos sorteiam tiques): ticks agendados de blocos, líquidos, blocos que caem.
    fn tick(&self, _time: i64, _center: (i32, i32)) -> WorldDelta {
        WorldDelta::default()
    }
}

pub trait GameVersion: Send + Sync {
    /// Identificador usado para escolher a versão ("1.0").
    fn id(&self) -> &'static str;
    fn display_name(&self) -> &'static str;
    /// Altura do mundo em blocos.
    fn world_height(&self) -> usize;
    fn sea_level(&self) -> i32;
    fn registry(&self) -> BlockRegistry;
    fn generator(&self, seed: i64) -> Box<dyn ChunkGenerator>;
    /// Monta o atlas de texturas a partir do jar do jogador; sem jar (ou sem a textura), cai num atlas de cores.
    fn build_atlas(&self, jar: Option<&mut Jar>) -> Atlas;
    /// O corpo do jogador (física) com os pés em `feet`.
    fn new_player(&self, feet: [f64; 3]) -> Box<dyn PlayerBody>;
    /// A caixa de seleção do bloco relativa à célula `[minx, miny, minz, maxx, maxy, maxz]` (para o contorno).
    fn selection_box(&self, block: u16) -> [f64; 6];
    /// As regras de pilha dos itens da versão.
    fn items(&self) -> &dyn ItemRules;
    /// Como o item aparece no inventário (cubo, ícone plano...).
    fn item_icon(&self, id: u16, damage: i32) -> ItemIcon;
    /// O que cai ao quebrar o bloco com `held` na mão (`None` = mão nua); `None` se nada cai (por exemplo, a mão não colhe a pedra).
    fn break_drop(&self, block: u16, meta: u8, held: Option<&ItemStack>, rng: &mut JavaRandom) -> Option<ItemStack>;
    /// Desgasta a ferramenta que quebrou `block`; `true` se ela quebrou (a pilha diminuiu em 1).
    fn wear_tool(&self, stack: &mut ItemStack, block: u16) -> bool;
    /// Desgasta a ferramenta em `amount` (`dk.a(int, nq)`); `true` se ela quebrou (some do espaço).
    fn damage_tool(&self, stack: &mut ItemStack, amount: i32) -> bool;
    /// A ferramenta `held` contra `block`, para a quebra: `(força, colhe)`.
    fn tool_vs(&self, held: Option<&ItemStack>, block: u16) -> (f32, bool);
    /// Os itens soltos no chão deste mundo.
    fn new_dropped_items(&self) -> Box<dyn DroppedItems>;
    /// Abre a tela de inventário (tecla E) ou a de uma mesa de trabalho.
    fn open_container(&self, kind: ContainerKind) -> Box<dyn Container>;
    /// A tela que abrir com o botão direito neste bloco (mesa de trabalho...), se houver.
    fn container_for_block(&self, block: u16) -> Option<ContainerKind>;
    /// O céu com a chuva (`rain`) e a tempestade (`thunder`) de 0 a 1: escurece e cinza.
    fn sky_weather(&self, time: i64, partial: f32, _rain: f32, _thunder: f32) -> SkyState {
        self.sky(time, partial)
    }
    /// O céu na hora `time` (tiques do mundo) com `partial` do tique atual: cores, escurecimento da luz do céu, estrelas, sol e lua.
    fn sky(&self, time: i64, partial: f32) -> SkyState;
    /// O mapa de luz (256 cores RGBA, `[céu * 16 + bloco]`) na hora `time`, com o brilho `gamma` das opções e a oscilação das tochas.
    fn lightmap(&self, time: i64, gamma: f32, flicker: f32) -> Vec<[f32; 4]>;
    /// Gráficos rápidos / detalhados: nos rápidos as folhas ficam opacas (`options.graphics.fast`).
    fn apply_graphics(&self, registry: &mut BlockRegistry, fancy: bool);
    /// O som do bloco.
    fn block_sound(&self, block: u16) -> BlockSound;
    /// O que o item na mão faz ao clicar com o botão direito no bloco `target` (face `face`, `above` é o bloco por cima) além de colocar um
    /// bloco: a enxada faz terra arada, a semente planta trigo. `None` se não faz nada.
    fn item_use(&self, item: &ItemStack, target: u16, face: u8, above: u16) -> Option<ItemUse>;
/// Valor de comida do item: `(fome que enche, modificador de saciedade, sempre comestível)`.
    fn food_value(&self, item: &ItemStack) -> Option<(i32, f32, bool)>;
    /// O bloco que o item coloca no mundo, se for um bloco.
    fn placed_block(&self, item: &ItemStack) -> Option<u16>;
    /// Move uma partícula de `size` de lado (`ia.b`): devolve a posição (centro), a velocidade depois das colisões e se está no chão.
    fn move_particle(&self, _world: &dyn BlockView, pos: [f64; 3], vel: [f64; 3], _size: f32) -> ([f64; 3], [f64; 3], bool) {
        ([pos[0] + vel[0], pos[1] + vel[1], pos[2] + vel[2]], vel, false)
    }
    /// Os mobs deste mundo.
    fn new_mobs(&self, _seed: i64) -> Box<dyn Mobs> {
        Box::new(NoMobs)
    }
    /// Os modelos dos mobs, indexados por `MobView::kind`.
    fn mob_models(&self) -> Vec<MobModel> {
        Vec::new()
    }
    /// A pose de cada parte do modelo do mob (`al.a(...)`), com `partial` do tique.
    fn mob_pose(&self, _view: &MobView, _partial: f32) -> Vec<PartPose> {
        Vec::new()
    }
    /// O dano de um golpe do jogador com este item na mão (`acy.a(nq)`).
    fn attack_damage(&self, _held: Option<&ItemStack>) -> i32 {
        1
    }
    /// Clicar com o botão direito no bloco `(x, y, z)` com as mãos livres de uso (portas, alçapões, bolo, cama, bloco musical). `daytime`:
    /// é dia (cama); `hungry`: a fome não está cheia (bolo).
    fn use_block(&self, _world: &dyn BlockView, _x: i32, _y: i32, _z: i32, _daytime: bool, _hungry: bool) -> Option<BlockUse> {
        None
    }
    /// O item fica virado 180° na mão (`acy.b()`: a vara de pescar).
    /// O bloco é um cubo opaco normal (`yy.g`): usado pelos carrinhos nos trilhos elétricos.
    fn opaque_cube(&self, _id: u16) -> bool {
        false
    }
    fn hand_flip(&self, _id: u16) -> bool {
        false
    }
    /// O metadado do bloco que o item coloca (cor da lã, tipo da madeira...).
    fn place_meta(&self, item: &ItemStack, face: u8, yaw_deg: f32) -> u8;
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ContainerKind {
    /// Inventário do jogador com a grade de criação 2×2.
    Inventory,
    /// Mesa de trabalho, grade 3×3.
    Workbench,
    /// Baú (simples ou duplo) e fornalha: o conteúdo mora no mundo (`ChunkGenerator::open_tile`).
    Chest,
    Furnace,
    /// A lista de todos os itens do modo criativo.
    Creative,
}

/// Um espaço de uma tela de inventário: posição (em pixels da interface, relativa ao canto da tela de 176×166) e o que tem.
#[derive(Clone, Copy, Debug)]
pub struct SlotView {
    pub x: i32,
    pub y: i32,
    pub stack: Option<ItemStack>,
}

/// Uma tela de inventário aberta (`pj` + `mg` do 1.0): espaços, cursor com item na mão, cliques e fechar.
pub trait Container: Send {
    /// Textura de fundo dentro do jar (`gui/inventory.png`, `gui/crafting.png`), do canto superior esquerdo, 176×166.
    fn background(&self) -> &'static str;
    /// Linhas de espaços do baú (3 ou 6); 0 nas outras telas. A altura da tela é `114 + 18 × linhas` no baú e 166 nas outras.
    fn chest_rows(&self) -> i32 {
        0
    }
    /// Altura da tela quando não é a padrão (a do criativo tem 208).
    fn height(&self) -> Option<i32> {
        None
    }
    /// A roda do mouse sobre a tela (listas com rolagem): `dir` > 0 sobe.
    fn scroll(&mut self, _dir: i32) {}
    /// Pedaços extras tirados da textura de fundo (chama da fornalha, seta): `[x, y, u, v, largura, altura]`.
    fn decorations(&self) -> Vec<[i32; 6]> {
        Vec::new()
    }
    /// Textos fixos: `(texto, x, y)` relativos à tela.
    fn labels(&self) -> Vec<(&'static str, i32, i32)>;
    fn slots(&self, inventory: &Inventory) -> Vec<SlotView>;
    /// O item na mão do cursor.
    fn cursor(&self) -> Option<ItemStack>;
    /// `pj.a(slot, botão, shift, jogador)`; `slot` -999 = fora da tela. Devolve o item que foi jogado fora, se houve.
    fn click(&mut self, slot: i32, button: u8, shift: bool, inventory: &mut Inventory) -> Option<ItemStack>;
    /// `pj.b(jogador)`: ao fechar, o cursor e a grade de criação voltam ao mundo (devolve o que deve ser jogado).
    fn close(&mut self) -> Vec<ItemStack>;
}

/// Os sons de um bloco (`yy.bX`): ao pisar, ao quebrar/colocar, e o volume e o tom.
#[derive(Clone, Copy, Debug)]
pub struct BlockSound {
    /// Nome do som ao quebrar (`wu.a()`), por exemplo `step.stone`.
    pub dig: &'static str,
    /// Nome do som dos passos e de colocar (`wu.d()`).
    pub step: &'static str,
    pub volume: f32,
    pub pitch: f32,
}

/// O que aconteceu com o jogador e faz barulho.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum PlayerEvent {
    Hurt,
    FallSmall,
    FallBig,
    /// Entrou na água, com esse volume.
    Splash(f32),
}

/// O estado do céu num instante (`k`, `ry.a/c/f/g/h` do 1.0).
#[derive(Clone, Copy, Debug)]
pub struct SkyState {
    /// Ângulo do sol de 0 a 1 (`ry.c`); 0,25 = meio-dia, 0,75 = meia-noite.
    pub celestial_angle: f32,
    pub sky_color: [f32; 3],
    pub fog_color: [f32; 3],
    /// Quanto a luz do céu perde (0 de dia, 11 à noite): `ry.a(1.0)`.
    pub sky_subtract: i32,
    pub star_brightness: f32,
    /// Cor `[r, g, b, a]` do brilho do nascer/pôr do sol no horizonte, se estiver na hora (`k.a(float, float)`).
    pub sunrise: Option<[f32; 4]>,
    /// Fase da lua 0..7.
    pub moon_phase: i32,
    /// Cor das nuvens (`ry.f`) e a altura delas (`k.e()`, 108).
    pub cloud_color: [f32; 3],
    pub cloud_height: f32,
}

/// O resultado de usar um item num bloco (`yy.a(...)` do alvo e `acy.a(dk, vi, ry, x, y, z, face)`).
#[derive(Clone, Copy, Debug)]
pub struct ItemUse {
    /// O bloco novo fica no alvo (0) ou na célula de cima (1).
    pub dy: i32,
    pub block: u16,
    pub meta: u8,
    /// Gasta o item (sementes) ou desgasta a ferramenta em 1.
    pub consume: bool,
    pub wear: bool,
}

/// Folha de texturas de onde o ícone sai.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Sheet {
    /// `terrain.png` (o atlas dos blocos).
    Terrain,
    /// `gui/items.png`.
    Items,
}

/// O desenho de um item no inventário/barra.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ItemIcon {
    None,
    /// Cubo isométrico com as texturas do bloco.
    Cube { block: u16, meta: u8 },
    /// Quadrado 16×16 da folha (índice em grade 16×16).
    Flat { sheet: Sheet, index: u16 },
}

/// O que a física lê do mundo do app (blocos já carregados; ar onde não há chunk).
pub trait BlockView {
    fn block_id(&self, x: i32, y: i32, z: i32) -> u16;
    /// Metadado (altura da água...). O mundo do app ainda não guarda metadados.
    fn meta(&self, _x: i32, _y: i32, _z: i32) -> u8 {
        0
    }
    fn column_loaded(&self, x: i32, z: i32) -> bool;
    /// Luz `(céu, bloco)` da célula (15 de céu onde não há dado).
    fn light(&self, _x: i32, _y: i32, _z: i32) -> (u8, u8) {
        (15, 0)
    }
}

/// Entrada do jogador num tique (20 por segundo). `forward`/`strafe` em [-1, 1]; `strafe` positivo é para a ESQUERDA, como no jogo.
#[derive(Clone, Copy, Debug, Default)]
pub struct PlayerInput {
    pub forward: f32,
    pub strafe: f32,
    pub jump: bool,
    pub sneak: bool,
    pub sprint: bool,
    /// Guinada em graus no sistema do jogo (0 = +Z, cresce no sentido horário visto de cima).
    pub yaw_deg: f32,
}

/// O corpo do jogador de uma versão: gravidade, colisão, pulo, água. Quem implementa é o crate da versão.
/// Um bloco apontado: a célula e a face (0 baixo, 1 cima, 2 norte -z, 3 sul +z, 4 oeste -x, 5 leste +x).
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct BlockHit {
    pub x: i32,
    pub y: i32,
    pub z: i32,
    pub face: u8,
}

/// Um item solto, para desenhar: posição interpolada, a pilha, a idade (para o balanço) e o giro inicial.
#[derive(Clone, Copy, Debug)]
pub struct DroppedView {
    pub pos: [f64; 3],
    pub prev: [f64; 3],
    pub stack: ItemStack,
    pub age: i32,
    pub spin: f32,
}

/// Os itens soltos no chão (`ih`): nascem de blocos quebrados, caem, e o jogador os recolhe ao chegar perto.
pub trait DroppedItems: Send {
    /// `yy.a(ry, x, y, z, dk)`: solta `stack` no bloco `cell`.
    fn spawn(&mut self, cell: [i32; 3], stack: ItemStack, rng: &mut JavaRandom);
    /// `vi.a(dk, true)`: o item sai dos olhos para um lado qualquer (o que se solta ao morrer).
    fn scatter(&mut self, eye: [f64; 3], stack: ItemStack, rng: &mut JavaRandom);
    /// `vi.a(dk, false)`: joga o item para onde o jogador olha (`yaw`/`pitch` em graus do jogo); só pode ser recolhido depois de 40 tiques.
    fn throw(&mut self, eye: [f64; 3], yaw: f32, pitch: f32, stack: ItemStack, rng: &mut JavaRandom);
    /// Um item que sai de `pos` com velocidade `vel` (o peixe puxado pela vara, `ael.g()`).
    fn launch(&mut self, pos: [f64; 3], _vel: [f64; 3], stack: ItemStack, rng: &mut JavaRandom) {
        self.spawn([pos[0].floor() as i32, pos[1].floor() as i32, pos[2].floor() as i32], stack, rng);
    }
    /// `ih.a()` de cada item, um tique; só mexe nos itens cujo chunk está carregado.
    fn tick(&mut self, world: &dyn BlockView, rng: &mut JavaRandom);
    /// `vi.a()` + `ih.a(vi)`: o jogador, com a caixa `player_box` (`[minx, miny, minz, maxx, maxy, maxz]`), recolhe o que tocar.
    fn collect(&mut self, player_box: [f64; 6], inventory: &mut Inventory, rules: &dyn ItemRules) -> usize;
    fn views(&self) -> Vec<DroppedView>;
}

/// O que o HUD e o jogo precisam saber do estado vital do jogador.
#[derive(Clone, Copy, Debug)]
pub struct PlayerStatus {
    pub health: i32,
    pub food: i32,
    /// Ar restante (300 = cheio).
    pub air: i32,
    /// A cabeça está na água (mostra as bolhas).
    pub underwater: bool,
    pub dead: bool,
    /// Tiques que faltam da inclinação ao levar dano (10 a 0) e de onde veio o golpe (graus, relativo ao olhar).
    pub hurt_time: i32,
    pub hurt_yaw: f32,
}

/// O que se guarda do jogador no disco (a posição são os pés).
#[derive(Clone, Copy, Debug, Default)]
pub struct PlayerState {
    pub feet: [f64; 3],
    pub health: i32,
    pub food: i32,
    pub saturation: f32,
    pub exhaustion: f32,
    pub air: i32,
}

pub trait PlayerBody: Send {
    /// O estado para salvar.
    fn state(&self) -> PlayerState;
    /// Restaura um estado salvo (o corpo nasce nos pés guardados).
    fn restore(&mut self, state: &PlayerState);
    fn status(&self) -> PlayerStatus;
    /// Os eventos sonoros desde a última chamada (dano, queda, mergulho).
    fn take_events(&mut self) -> Vec<PlayerEvent>;
    /// Quebrou um bloco (`yy.g(0,025)`: esgota um pouco).
    fn block_broken(&mut self);
    /// Comeu: `fome` e o modificador de saciedade do item.
    fn eat(&mut self, heal: i32, saturation: f32);
    /// Renasce em `feet`, com a vida, a fome e o ar cheios.
    fn respawn(&mut self, feet: [f64; 3]);
    /// Liga/desliga o modo criativo (sem dano nem fome).
    fn set_creative(&mut self, creative: bool);
    /// A dificuldade do mundo (0 pacífico … 3 difícil): muda a fome e o dano.
    fn set_difficulty(&mut self, difficulty: i32);
    /// Caixa de colisão do jogador.
    fn bounds(&self) -> [f64; 6];
    /// Um golpe de mob: `amount` base (a dificuldade escala) e de onde veio (empurra para longe).
    fn hurt(&mut self, _amount: i32, _from: [f64; 3]) {}
    /// Os pontos de armadura que o jogador veste (0 a 20).
    fn set_armor(&mut self, _points: i32) {}
    /// O desgaste que a armadura levou desde a última chamada (aplicar em cada peça).
    fn take_armor_wear(&mut self) -> i32 {
        0
    }
    /// Empurra o jogador (explosões).
    fn push(&mut self, _velocity: [f64; 3]) {}
    /// A velocidade atual do corpo (para o barco somar 20%).
    fn velocity(&self) -> [f64; 3] {
        [0.0; 3]
    }
    /// Põe o jogador com os olhos em `eye`, sem velocidade nem queda (sentado no barco).
    fn teleport(&mut self, _eye: [f64; 3]) {}
    /// Diz ao corpo qual é a ferramenta na mão (para a força da quebra).
    fn set_held(&mut self, held: Option<ItemStack>);
    fn tick(&mut self, world: &dyn BlockView, input: &PlayerInput);
    /// O bloco que o jogador está apontando (`look` é unitário), dentro do alcance do jogo.
    fn pick(&self, world: &dyn BlockView, look: [f64; 3]) -> Option<BlockHit>;
    /// O clique de quebrar: devolve a célula se o bloco quebra na hora.
    fn dig_press(&mut self, world: &dyn BlockView, hit: Option<BlockHit>) -> Option<[i32; 3]>;
    /// Um tique com o botão apertado: devolve a célula quando o bloco quebra.
    fn dig_hold(&mut self, world: &dyn BlockView, hit: Option<BlockHit>) -> Option<[i32; 3]>;
    /// Soltou o botão.
    fn dig_release(&mut self);
    /// Progresso da quebra do bloco atual (0..1).
    fn dig_progress(&self) -> f32;
    /// Onde o bloco `block` seria colocado ao clicar em `hit`, ou None se as regras do jogo não deixam.
    fn place_position(&self, world: &dyn BlockView, hit: BlockHit, block: u16) -> Option<[i32; 3]>;
    /// Posição dos olhos.
    fn eye(&self) -> [f64; 3];
    fn on_ground(&self) -> bool;
}

// ---------------------------------------------------------------------------------------------------------------------------------
// Mobs (criaturas): a versão decide a lógica (`Mobs`) e os modelos; o app só desenha caixas texturizadas na pose que a versão dá.

/// Uma caixa de um modelo (`acf.a(...)`): `[x, y, z, largura, altura, profundidade]` em pixels, o canto da textura, o ponto de giro e o
/// giro inicial do `ModelRenderer`, o quanto engorda (`escala`) e se é espelhada.
#[derive(Clone, Debug)]
pub struct ModelPart {
    pub boxes: Vec<([f32; 6], [i32; 2], f32, bool)>,
    pub pivot: [f32; 3],
    pub rot: [f32; 3],
}

/// Um modelo (`al`): a textura dentro do jar, o tamanho dela e as partes.
#[derive(Clone, Debug)]
pub struct MobModel {
    pub texture: &'static str,
    pub tex_size: [f32; 2],
    pub parts: Vec<ModelPart>,
    /// A segunda camada (a lã da ovelha): textura e as partes (`parts` na mesma ordem das do corpo, o mesmo giro).
    pub overlay: Option<(&'static str, Vec<ModelPart>)>,
}

/// O que o desenho precisa de um mob neste instante.
#[derive(Clone, Debug)]
pub struct MobView {
    pub id: u32,
    pub kind: u8,
    pub pos: [f64; 3],
    pub prev: [f64; 3],
    /// Giro do corpo em graus do jogo (0 = sul) e o anterior.
    pub body_yaw: f32,
    pub prev_body_yaw: f32,
    /// Para onde a cabeça olha em relação ao corpo (graus) e a inclinação.
    pub head_yaw: f32,
    pub head_pitch: f32,
    pub limb_swing: f32,
    pub limb_amount: f32,
    pub age: f32,
    /// 10 → 0 depois de levar um golpe (a cor vermelha); 0..20 na morte.
    pub hurt: i32,
    pub death: i32,
    /// Cor da lã, inchaço do creeper (0 a 1) ou outro número do mob.
    pub extra: f32,
    /// (largura, altura) da caixa.
    pub size: [f32; 2],
    pub light: [f32; 2],
}

/// A pose de uma parte: o giro `[x, y, z]` em radianos e o deslocamento do ponto de giro (pixels).
#[derive(Clone, Copy, Debug, Default)]
pub struct PartPose {
    pub rot: [f32; 3],
    pub offset: [f32; 3],
    pub hidden: bool,
}

/// O que um tique dos mobs pede ao app.
#[derive(Clone, Debug)]
pub enum MobEvent {
    Sound { name: &'static str, pos: [f64; 3], volume: f32, pitch: f32 },
    Drop { pos: [f64; 3], stack: ItemStack },
    /// Dano ao jogador: `amount` base (a dificuldade escala), `from` é de onde veio o golpe.
    HurtPlayer { amount: i32, from: [f64; 3] },
    Explode { pos: [f64; 3], power: f32 },
    /// Experiência por um mob morto pelo jogador.
    Xp { amount: i32, pos: [f64; 3] },
    /// Uma partícula de coração (`heart`) ou de fumaça (`smoke`) com a velocidade dada.
    Puff { pos: [f64; 3], vel: [f64; 3], heart: bool },
    /// Uma partícula roxa de portal (`afy`) que parte de `pos` com o deslocamento `vel`.
    Portal { pos: [f64; 3], vel: [f64; 3] },
    /// O mob mudou um bloco (o enderman pega e larga).
    SetBlock { pos: [i32; 3], id: u16, meta: u8 },
}

/// Os mobs do mundo (`nq` e as classes de criaturas).
pub trait Mobs: Send {
    /// Um tique de todos os mobs. `player`: os pés do jogador, se está vivo e a dificuldade do mundo.
    fn tick(&mut self, world: &dyn BlockView, player: Option<[f64; 3]>, difficulty: i32, time: i64, rng: &mut JavaRandom);
    /// Para onde o jogador olha (o enderman se zanga quando é encarado) e se usa abóbora na cabeça.
    fn set_player_view(&mut self, _eye: [f64; 3], _look: [f64; 3], _pumpkin: bool) {}
    /// O jogador golpeia olhando de `eye` na direção `look` (unitária) com alcance `reach`: devolve a distância do mob atingido.
    fn attack(&mut self, eye: [f64; 3], look: [f64; 3], reach: f64, damage: i32, rng: &mut JavaRandom) -> Option<f64>;
    /// Clique direito num mob com `held` na mão (tesoura na ovelha, balde na vaca).
    fn interact(&mut self, _eye: [f64; 3], _look: [f64; 3], _reach: f64, _held: Option<ItemStack>, _rng: &mut JavaRandom) -> Option<MobUse> {
        None
    }
    /// O chunk acabou de ser gerado: pode nascer um grupo de animais (`ry`/`bs` do original).
    fn populate_chunk(&mut self, world: &dyn BlockView, cx: i32, cz: i32);
    /// O jogador atira uma flecha (`ahq`): sai de `from` com velocidade `vel` (blocos por tique) e fere o primeiro mob que atingir.
    fn shoot(&mut self, _from: [f64; 3], _vel: [f64; 3], _rng: &mut JavaRandom) {}
    /// Faz nascer um mob de um tipo (para testes: `MCRUST_MOBS`).
    fn spawn_kind(&mut self, _kind: u8, _pos: [f64; 3], _rng: &mut JavaRandom) {}
    fn views(&self, world: &dyn BlockView) -> Vec<MobView>;
    fn take_events(&mut self) -> Vec<MobEvent>;
    fn len(&self) -> usize;
    fn clear(&mut self);
}

/// O que o clique direito num mob fez.
#[derive(Clone, Copy, Debug, Default)]
pub struct MobUse {
    /// A pilha na mão vira isto (balde de leite no lugar do vazio).
    pub replace_held: Option<ItemStack>,
    /// A ferramenta se desgasta 1.
    pub wear: bool,
    /// Gasta um da pilha na mão (o osso do lobo, a carne que o cura).
    pub consume: bool,
}

/// A versão sem mobs.
pub struct NoMobs;

impl Mobs for NoMobs {
    fn tick(&mut self, _: &dyn BlockView, _: Option<[f64; 3]>, _: i32, _: i64, _: &mut JavaRandom) {}
    fn attack(&mut self, _: [f64; 3], _: [f64; 3], _: f64, _: i32, _: &mut JavaRandom) -> Option<f64> {
        None
    }
    fn populate_chunk(&mut self, _: &dyn BlockView, _: i32, _: i32) {}
    fn views(&self, _: &dyn BlockView) -> Vec<MobView> {
        Vec::new()
    }
    fn take_events(&mut self) -> Vec<MobEvent> {
        Vec::new()
    }
    fn len(&self) -> usize {
        0
    }
    fn clear(&mut self) {}
}

/// O que clicar com o botão direito num bloco faz (`yy.a(ry, x, y, z, vi)`): portas abrem, bolo se come, cama dorme...
#[derive(Clone, Debug, Default)]
pub struct BlockUse {
    /// Blocos que mudam: `([x, y, z], id, metadado)`.
    pub edits: Vec<([i32; 3], u16, u8)>,
    /// Som e tom (`random.door_open`...).
    pub sound: Option<(&'static str, f32)>,
    /// Dormiu na cama: a noite passa e o ponto de nascimento muda para cá.
    pub sleep: bool,
    /// Comeu: `(fome, saciedade)`.
    pub eat: Option<(i32, f32)>,
}
