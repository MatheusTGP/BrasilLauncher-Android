//! Núcleo do motor. Nada aqui sabe qual versão do Minecraft está rodando: as versões implementam [`version::GameVersion`].
pub mod assets;
pub mod block;
pub mod chunk;
pub mod inventory;
pub mod jrandom;
pub mod mesh;
pub mod noise;
pub mod shapes;
pub mod version;
pub mod world;
