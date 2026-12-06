//! Ticks aleatórios do 1.0 (`ry.f()`): a cada tique de jogo, cada chunk a até 7 chunks do jogador sorteia 20 células e dá um tique
//! aleatório nos blocos que sorteiam (`yy.l`), além de uma célula por chunk para congelar a água. Aqui estão os comportamentos já
//! portados: grama (espalha e morre), folhas (secam longe de troncos), mudas (viram árvore), plantações, terra arada, cactus, cana,
//! gelo (derrete perto de luz) e a água/lava correndo.
use crate::{
    block_data::LIGHT_OPACITY,
    meta_data::RANDOM_TICK,
    world::{World, BLOCK, SKY},
};

const GRASS: u8 = 2;
const DIRT: u8 = 3;
const LOG: u8 = 17;
const LEAVES: u8 = 18;
const WATER_STILL: u8 = 9;
const CROPS: u8 = 59;
const FARMLAND: u8 = 60;
const CACTUS: u8 = 81;
const REEDS: u8 = 83;
const ICE: u8 = 79;

impl World {
    /// `ry.n(x, y, z)`: a luz do ponto (a maior entre o céu menos o escurecimento da hora e a de bloco).
    pub fn light_value(&mut self, x: i32, y: i32, z: i32) -> i32 {
        if y < 0 {
            return 0;
        }
        let y = y.min(127);
        let sky = self.stored_light(SKY, x, y, z) - self.sky_subtract;
        let block = self.stored_light(BLOCK, x, y, z);
        sky.max(block)
    }

    /// `ry.q(x, y, z)`: a água parada na célula pode congelar (frio, pouca luz e pelo menos uma borda sem água).
    fn can_freeze_water(&mut self, x: i32, y: i32, z: i32) -> bool {
        if self.terrain.temperature_at(x, z) > 0.15f32 {
            return false;
        }
        if y < 0 || y >= 128 || self.stored_light(BLOCK, x, y, z) >= 10 {
            return false;
        }
        let id = self.block(x, y, z);
        if !(id == 8 || id == 9) || self.meta(x, y, z) != 0 {
            return false;
        }
        let water = |w: &mut World, a: i32, b: i32| crate::block_data::MATERIAL_ID[w.block(a, y, b) as usize] == 6;
        !(water(self, x - 1, z) && water(self, x + 1, z) && water(self, x, z - 1) && water(self, x, z + 1))
    }

    /// `ry.c(x, y, z, meta)`: muda o metadado sem avisar ninguém.
    pub(crate) fn set_meta_quiet_pub(&mut self, x: i32, y: i32, z: i32, meta: u8) {
        self.set_meta_quiet(x, y, z, meta);
    }

    fn set_meta_quiet(&mut self, x: i32, y: i32, z: i32, meta: u8) {
        if y < 0 || y >= 128 {
            return;
        }
        let Some(c) = self.chunks.get_mut(&(x >> 4, z >> 4)) else { return };
        let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
        if c.meta.get(lx, y as usize, lz) != meta {
            c.meta.set(lx, y as usize, lz, meta);
            c.dirty = true;
            self.changed.push([x, y, z]);
        }
    }

    /// `ry.f()` (a parte que muda blocos): um tique de jogo para todos os chunks em volta de `center` (raio 7).
    pub fn tick_chunks(&mut self, center: (i32, i32)) {
        for cx in center.0 - 7..=center.0 + 7 {
            for cz in center.1 - 7..=center.1 + 7 {
                if !self.is_loaded(cx, cz) {
                    continue;
                }
                let (bx, bz) = (cx * 16, cz * 16);
                // gelo: uma coluna por chunk
                self.lcg = self.lcg.wrapping_mul(3).wrapping_add(1013904223);
                let v = self.lcg >> 2;
                let (lx, lz) = (v & 15, (v >> 8) & 15);
                let top = self.rain_height(bx + lx, bz + lz);
                if self.can_freeze_water(bx + lx, top - 1, bz + lz) {
                    self.set_block_notify(bx + lx, top - 1, bz + lz, ICE);
                }
                // chuva: coluna fria recebe uma camada de neve; na tempestade, às vezes cai um raio
                if self.weather.raining {
                    if self.can_snow_at(bx + lx, top, bz + lz) {
                        self.set_block_notify(bx + lx, top, bz + lz, 78);
                    }
                    if self.weather.thundering && self.rng.next_int_bound(100000) == 0 {
                        self.bolts.push([bx + lx, top, bz + lz]);
                        self.weather.flash = 2;
                    }
                }
                // 20 células aleatórias
                for _ in 0..20 {
                    self.lcg = self.lcg.wrapping_mul(3).wrapping_add(1013904223);
                    let v = self.lcg >> 2;
                    let (lx, lz, y) = (v & 15, (v >> 8) & 15, (v >> 16) & 127);
                    let id = self.chunks[&(cx, cz)].blocks[((lx as usize) << 11) | ((lz as usize) << 7) | y as usize];
                    if RANDOM_TICK[id as usize] {
                        self.random_tick(bx + lx, y, bz + lz, id);
                    }
                }
            }
        }
    }

    /// `yy.a(ry, x, y, z, Random)` de cada bloco que sorteia.
    fn random_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        match id {
            GRASS => self.grass_tick(x, y, z),
            LEAVES => self.leaves_tick(x, y, z),
            6 => self.sapling_tick(x, y, z),
            CROPS => self.crops_tick(x, y, z),
            FARMLAND => self.farmland_tick(x, y, z),
            CACTUS | REEDS => self.stack_tick(x, y, z, id),
            ICE => {
                if self.stored_light(BLOCK, x, y, z) > 11 - LIGHT_OPACITY[ICE as usize] as i32 {
                    self.set_block_notify(x, y, z, WATER_STILL);
                }
            }
            8 | 10 | 11 => self.update_tick(x, y, z, id),
            6 | 31 | 32 | 37 | 38 | 39 | 40 => self.plant_neighbor(x, y, z, id),
            50 | 75 | 76 => {
                if self.meta(x, y, z) == 0 {
                    self.on_block_added(x, y, z, id);
                }
            }
            _ => {}
        }
    }

    /// `jb.a`: a grama sem luz embaixo de um bloco opaco vira terra; com luz, espalha para a terra em volta.
    fn grass_tick(&mut self, x: i32, y: i32, z: i32) {
        let above = self.block(x, y + 1, z);
        let light = self.light_value(x, y + 1, z);
        if light < 4 && LIGHT_OPACITY[above as usize] > 2 {
            self.set_block_notify(x, y, z, DIRT);
        } else if light >= 9 {
            for _ in 0..4 {
                let nx = x + self.rng.next_int_bound(3) - 1;
                let ny = y + self.rng.next_int_bound(5) - 3;
                let nz = z + self.rng.next_int_bound(3) - 1;
                let over = self.block(nx, ny + 1, nz);
                if self.block(nx, ny, nz) == DIRT && self.light_value(nx, ny + 1, nz) >= 4 && LIGHT_OPACITY[over as usize] <= 2 {
                    self.set_block_notify(nx, ny, nz, GRASS);
                }
            }
        }
    }

    /// `ry.b(x1, y1, z1, x2, y2, z2)`: a caixa está toda carregada.
    fn box_loaded(&self, x: i32, y: i32, z: i32, r: i32) -> bool {
        self.region_loaded(x, y, z, r)
    }

    /// `qo.d` (ao sumir uma folha) e o tronco (`r` = 4): marca as folhas em volta para conferirem se ainda têm tronco por perto.
    pub(crate) fn mark_leaves_for_decay(&mut self, x: i32, y: i32, z: i32, r: i32) {
        if !self.box_loaded(x, y, z, r + 1) {
            return;
        }
        for dx in -r..=r {
            for dy in -r..=r {
                for dz in -r..=r {
                    if self.block(x + dx, y + dy, z + dz) == LEAVES {
                        let m = self.meta(x + dx, y + dy, z + dz);
                        self.set_meta_quiet(x + dx, y + dy, z + dz, m | 8);
                    }
                }
            }
        }
    }

    /// `qo.a`: a folha marcada seca se não há tronco a 4 blocos de caminho (pela água do ar ou outras folhas).
    fn leaves_tick(&mut self, x: i32, y: i32, z: i32) {
        let meta = self.meta(x, y, z);
        if meta & 8 == 0 || meta & 4 != 0 {
            return;
        }
        const R: i32 = 4;
        const N: usize = 32;
        const C: i32 = 16;
        if !self.box_loaded(x, y, z, R + 1) {
            return;
        }
        let at = |a: i32, b: i32, c: i32| ((a + C) as usize) * N * N + ((b + C) as usize) * N + (c + C) as usize;
        let mut grid = vec![-1i32; N * N * N];
        for a in -R..=R {
            for b in -R..=R {
                for c in -R..=R {
                    let id = self.block(x + a, y + b, z + c);
                    grid[at(a, b, c)] = if id == LOG {
                        0
                    } else if id == LEAVES {
                        -2
                    } else {
                        -1
                    };
                }
            }
        }
        for step in 1..=4 {
            for a in -R..=R {
                for b in -R..=R {
                    for c in -R..=R {
                        if grid[at(a, b, c)] == step - 1 {
                            for (da, db, dc) in [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)] {
                                let i = at(a + da, b + db, c + dc);
                                if grid[i] == -2 {
                                    grid[i] = step;
                                }
                            }
                        }
                    }
                }
            }
        }
        if grid[at(0, 0, 0)] >= 0 {
            self.set_meta_quiet(x, y, z, meta & !8);
        } else {
            self.broken.push((x, y, z, LEAVES, meta));
            self.set_block_notify(x, y, z, 0);
        }
    }

    /// `aet.a`: a muda marca o estágio e, no seguinte, vira árvore (com 1/7 por tique aleatório e luz 9 ou mais).
    /// `ev.a(...)` com corante 15: muda o bloco. Devolve se o osso foi usado (a muda tem só 45% de chance, mas gasta o osso).
    pub fn bone_meal(&mut self, x: i32, y: i32, z: i32) -> bool {
        match self.block(x, y, z) {
            6 => {
                if self.rng.next_float() < 0.45 {
                    let meta = self.meta(x, y, z);
                    if meta & 8 == 0 {
                        self.set_meta_notify(x, y, z, meta | 8);
                    } else {
                        let kind = meta & 3;
                        self.set_block_meta_hooked(x, y, z, 0, 0);
                        let big = kind == 0 && self.rng.next_int_bound(10) == 0;
                        if !crate::decorator::grow_sapling_tree(self, kind, big, x, y, z) {
                            self.set_block_meta_hooked(x, y, z, 6, kind);
                        }
                    }
                }
                true
            }
            59 => {
                let meta = self.meta(x, y, z);
                if meta >= 7 {
                    return false;
                }
                let grown = (meta as i32 + 2 + self.rng.next_int_bound(3)).min(7) as u8;
                self.set_meta_notify(x, y, z, grown);
                true
            }
            104 | 105 => {
                let meta = self.meta(x, y, z);
                if meta >= 7 {
                    return false;
                }
                let grown = (meta as i32 + 2 + self.rng.next_int_bound(3)).min(7) as u8;
                self.set_meta_notify(x, y, z, grown);
                true
            }
            2 => {
                // 128 tentativas de andar ao acaso a partir de cima do bloco e semear grama alta (9 em 10) ou flor
                for n in 0..128 {
                    let (mut cx, mut cy, mut cz) = (x, y + 1, z);
                    let mut ok = true;
                    for _ in 0..n / 16 {
                        cx += self.rng.next_int_bound(3) - 1;
                        cy += (self.rng.next_int_bound(3) - 1) * self.rng.next_int_bound(3) / 2;
                        cz += self.rng.next_int_bound(3) - 1;
                        if self.block(cx, cy - 1, cz) != 2 || self.is_normal_cube(cx, cy, cz) {
                            ok = false;
                            break;
                        }
                    }
                    if ok && self.block(cx, cy, cz) == 0 {
                        if self.rng.next_int_bound(10) != 0 {
                            self.set_block_meta_notify(cx, cy, cz, 31, 1);
                        } else if self.rng.next_int_bound(2) == 0 {
                            self.set_block_notify(cx, cy, cz, 37);
                        } else {
                            self.set_block_notify(cx, cy, cz, 38);
                        }
                    }
                }
                true
            }
            _ => false,
        }
    }

    fn sapling_tick(&mut self, x: i32, y: i32, z: i32) {
        // `wg.a`: confere o solo
        self.plant_neighbor(x, y, z, 6);
        if self.block(x, y, z) != 6 {
            return;
        }
        if self.light_value(x, y + 1, z) >= 9 && self.rng.next_int_bound(7) == 0 {
            let meta = self.meta(x, y, z);
            if meta & 8 == 0 {
                self.set_meta_notify(x, y, z, meta | 8);
            } else {
                let kind = meta & 3;
                self.set_block_meta_hooked(x, y, z, 0, 0);
                let big = kind == 0 && self.rng.next_int_bound(10) == 0;
                let ok = crate::decorator::grow_sapling_tree(self, kind, big, x, y, z);
                if ok {
                    for (dx, dz) in [(-8, -8), (8, 8), (-8, 8), (8, -8), (0, 0)] {
                        self.changed.push([x + dx, y, z + dz]);
                    }
                } else {
                    self.set_block_meta_hooked(x, y, z, 6, kind);
                }
            }
        }
    }

    /// `aha.j`: o fator de crescimento da plantação (terra arada molhada e plantações vizinhas).
    fn crop_growth_factor(&mut self, x: i32, y: i32, z: i32) -> f32 {
        let mut factor = 1.0f32;
        let (n, s, w, e) = (self.block(x, y, z - 1), self.block(x, y, z + 1), self.block(x - 1, y, z), self.block(x + 1, y, z));
        let (nw, ne, se, sw) = (self.block(x - 1, y, z - 1), self.block(x + 1, y, z - 1), self.block(x + 1, y, z + 1), self.block(x - 1, y, z + 1));
        let row = w == CROPS || e == CROPS;
        let col = n == CROPS || s == CROPS;
        let diag = nw == CROPS || ne == CROPS || se == CROPS || sw == CROPS;
        for gx in x - 1..=x + 1 {
            for gz in z - 1..=z + 1 {
                let below = self.block(gx, y - 1, gz);
                let mut v = 0.0f32;
                if below == FARMLAND {
                    v = 1.0;
                    if self.meta(gx, y - 1, gz) > 0 {
                        v = 3.0;
                    }
                }
                if gx != x || gz != z {
                    v /= 4.0;
                }
                factor += v;
            }
        }
        if diag || (row && col) {
            factor /= 2.0;
        }
        factor
    }

    /// `aha.a`: a plantação cresce um estágio (de 0 a 7) com chance 1/(25/fator + 1), com luz 9 ou mais.
    fn crops_tick(&mut self, x: i32, y: i32, z: i32) {
        self.plant_neighbor(x, y, z, CROPS);
        if self.block(x, y, z) != CROPS {
            return;
        }
        if self.light_value(x, y + 1, z) >= 9 {
            let meta = self.meta(x, y, z);
            if meta < 7 {
                let f = self.crop_growth_factor(x, y, z);
                if self.rng.next_int_bound((25.0f32 / f) as i32 + 1) == 0 {
                    self.set_meta_notify(x, y, z, meta + 1);
                }
            }
        }
    }

    /// `ni.a`: a terra arada seca sem água a 4 blocos e volta a ser terra se não tem plantação em cima.
    fn farmland_tick(&mut self, x: i32, y: i32, z: i32) {
        let mut wet = false;
        'search: for dx in -4..=4 {
            for dy in 0..=1 {
                for dz in -4..=4 {
                    let id = self.block(x + dx, y + dy, z + dz);
                    if crate::block_data::MATERIAL_ID[id as usize] == 6 {
                        wet = true;
                        break 'search;
                    }
                }
            }
        }
        if !wet {
            let meta = self.meta(x, y, z);
            if meta > 0 {
                self.set_meta_notify(x, y, z, meta - 1);
            } else if !matches!(self.block(x, y + 1, z), 59 | 104 | 105) {
                self.set_block_notify(x, y, z, DIRT);
            }
        } else {
            self.set_meta_notify(x, y, z, 7);
        }
    }

    /// `ow.a` / `md.a`: cactus e cana crescem para cima até 3 de altura (o metadado conta até 15).
    fn stack_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if self.block(x, y + 1, z) != 0 {
            return;
        }
        let mut h = 1;
        while self.block(x, y - h, z) == id {
            h += 1;
        }
        if h < 3 {
            let meta = self.meta(x, y, z);
            if meta == 15 {
                self.set_block_notify(x, y + 1, z, id);
                self.set_meta_notify(x, y, z, 0);
            } else {
                self.set_meta_notify(x, y, z, meta + 1);
            }
        }
    }
}
