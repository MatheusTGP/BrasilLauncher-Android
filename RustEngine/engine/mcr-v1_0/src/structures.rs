//! As estruturas do `xj` com "Generate Structures" (`xj.t`): minas (`f`, `kd`), vilas (`e`, `xn`) e fortalezas (`d`, `dc`).
//! Cada uma registra os inícios ao GERAR um chunk e constrói as peças ao POPULAR, nessa ordem (`xj.b` e `xj.a(ej, x, z)`).
use mcr_core::jrandom::JavaRandom;

use crate::{mineshaft::Mineshafts, stronghold::Strongholds, terrain::Terrain, village::Villages, world::World};

pub struct StructureGens {
    pub mines: Mineshafts,
    pub villages: Villages,
    pub strongholds: Strongholds,
    /// Para os oráculos que isolam um tipo (no jogo as três estão sempre ligadas juntas).
    pub villages_on: bool,
    pub strongholds_on: bool,
}

impl Default for StructureGens {
    fn default() -> Self {
        Self { mines: Default::default(), villages: Default::default(), strongholds: Default::default(), villages_on: true, strongholds_on: true }
    }
}

impl StructureGens {
    /// `xj.b(cx, cz)`: `f.a(...)`, `e.a(...)`, `d.a(...)`. A vila ressemeia o `ry.w` (`world_rng`) a cada região consultada.
    pub fn register(&mut self, seed: i64, cx: i32, cz: i32, terrain: &Terrain, world_rng: &mut JavaRandom) {
        self.mines.register(seed, cx, cz);
        if self.villages_on {
            self.villages.register(seed, cx, cz, terrain, world_rng);
        }
        if self.strongholds_on {
            self.strongholds.register(seed, cx, cz, terrain);
        }
    }
}

impl World {
    /// `xj.a(ej, cx, cz)` com estruturas: minas, vilas (a resposta "há vila aqui" desliga os lagos) e fortalezas.
    pub(crate) fn place_structures(&mut self, cx: i32, cz: i32) -> bool {
        let Some(mut g) = self.structure_gens.take() else { return false };
        g.mines.place(self, cx, cz);
        let village = g.villages.place(self, cx, cz);
        g.strongholds.map.place(self, cx, cz);
        let seed = self.seed;
        for (x, z) in std::mem::take(&mut self.pending_structures) {
            g.register(seed, x, z, &self.terrain, &mut self.rng);
        }
        self.structure_gens = Some(g);
        village
    }
}
