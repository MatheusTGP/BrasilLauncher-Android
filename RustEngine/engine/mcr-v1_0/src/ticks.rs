//! Ticks agendados, avisos aos vizinhos e o comportamento dinâmico dos blocos: porte de `ry.a(x,y,z,id,atraso)` (agenda), `ry.a(boolean)`
//! (roda os ticks vencidos), `ry.g/d/f/b` (trocas com aviso e com ganchos), `ry.j(x,y,z,id)` (avisa os 6 vizinhos), `agw`/`ahx`/`add`
//! (água e lava, correndo e parada) e a areia/cascalho que cai. Os ganchos só rodam nas trocas feitas por esta API.
use crate::{
    block_data::{MATERIAL_B_SOLID, MATERIAL_D, MATERIAL_G, MATERIAL_ID},
    world::World,
};

const WATER: u8 = 6; // p.g
const LAVA: u8 = 7; // p.h
const PORTAL: u8 = 26; // p.A

const OBSIDIAN: u8 = 49; // yy.ap
const COBBLESTONE: u8 = 4; // yy.w
const FIRE: u8 = 51; // yy.ar

#[inline]
fn material(id: u8) -> u8 {
    MATERIAL_ID[id as usize]
}

/// `agw.d()`: o intervalo entre ticks do líquido: água 5, lava 30.
fn tick_rate(id: u8) -> i32 {
    match material(id) {
        WATER => 5,
        LAVA => 30,
        _ => 0,
    }
}

fn is_liquid_block(id: u8) -> bool {
    matches!(id, 8..=11)
}

impl World {
    // ------------------------------------------------------------------ agenda

    /// `ry.a(x, y, z, id, atraso)`: agenda um tick do bloco (só se a área em volta, 8 blocos, está carregada).
    pub fn schedule_tick(&mut self, x: i32, y: i32, z: i32, id: u8, delay: i32) {
        if self.immediate_ticks {
            // `ry.f`: roda já, com o `Random` do mundo, se o bloco ainda é o mesmo
            if self.region_loaded(x, y, z, 8) {
                let here = self.block(x, y, z);
                if here == id && here > 0 {
                    let outer = std::mem::replace(&mut self.tick_uses_terrain_rng, false);
                    self.update_tick(x, y, z, id);
                    self.tick_uses_terrain_rng = outer;
                }
            }
            return;
        }
        if !self.region_loaded(x, y, z, 8) {
            return;
        }
        if id == 0 || self.tick_index.contains_key(&(x, y, z, id)) {
            return;
        }
        let key = (self.time + delay as i64, self.tick_seq);
        self.tick_seq += 1;
        self.ticks.insert(key, (x, y, z, id));
        self.tick_index.insert((x, y, z, id), key);
    }

    /// O `Random` do tique em andamento (`ry.w`, ou o da população no primeiro tique de uma fonte `ib`).
    pub(crate) fn tick_rand(&mut self, bound: i32) -> i32 {
        if self.tick_uses_terrain_rng {
            self.terrain.rng.next_int_bound(bound)
        } else {
            self.rng.next_int_bound(bound)
        }
    }

    /// `ry.a(false)`: roda os ticks vencidos (até 1.000 por chamada). Chame uma vez por tique de jogo, depois de avançar `time`.
    pub fn run_scheduled(&mut self) {
        let count = self.ticks.len().min(1000);
        for _ in 0..count {
            let Some((&key, &(x, y, z, id))) = self.ticks.iter().next() else { break };
            if key.0 > self.time {
                break;
            }
            self.ticks.remove(&key);
            self.tick_index.remove(&(x, y, z, id));
            if self.region_loaded(x, y, z, 8) {
                let here = self.block(x, y, z);
                if here == id && here > 0 {
                    self.update_tick(x, y, z, id);
                }
            }
        }
    }

    /// Esvazia a agenda de ticks (`ry.K` e `ry.L`).
    pub fn clear_scheduled(&mut self) {
        self.ticks.clear();
        self.tick_index.clear();
    }

    /// Quantos ticks estão agendados.
    pub fn pending_ticks(&self) -> usize {
        self.ticks.len()
    }

    // ------------------------------------------------------------------ trocas com aviso

    pub(crate) fn with_hooks<R>(&mut self, f: impl FnOnce(&mut Self) -> R) -> R {
        let prev = self.hooks;
        self.hooks = true;
        let r = f(self);
        self.hooks = prev;
        r
    }

    /// `ry.b(x, y, z, id, meta)`: troca o bloco e o metadado, com os ganchos (`onBlockAdded`) mas sem avisar os vizinhos.
    pub fn set_block_meta_hooked(&mut self, x: i32, y: i32, z: i32, id: u8, meta: u8) -> bool {
        self.with_hooks(|w| w.put_block(x, y, z, id, Some(meta)))
    }

    /// `ry.g(x, y, z, id)`: troca o bloco (metadado 0), com ganchos, e avisa os vizinhos.
    pub fn set_block_notify(&mut self, x: i32, y: i32, z: i32, id: u8) -> bool {
        let old = self.block(x, y, z);
        let ok = self.with_hooks(|w| w.put_block(x, y, z, id, None));
        if ok {
            self.notify_neighbors(x, y, z, id);
            if crate::redstone::relevant(old) || crate::redstone::relevant(id) {
                self.rs_changed(x, y, z);
            }
        }
        ok
    }

    /// `ry.d(x, y, z, id, meta)`: igual a `set_block_notify`, com metadado.
    pub fn set_block_meta_notify(&mut self, x: i32, y: i32, z: i32, id: u8, meta: u8) -> bool {
        let old = self.block(x, y, z);
        let ok = self.with_hooks(|w| w.put_block(x, y, z, id, Some(meta)));
        if ok {
            self.notify_neighbors(x, y, z, id);
            if crate::redstone::relevant(old) || crate::redstone::relevant(id) {
                self.rs_changed(x, y, z);
            }
        }
        ok
    }

    /// `ry.f(x, y, z, meta)`: muda só o metadado e avisa os vizinhos se mudou.
    pub fn set_meta_notify(&mut self, x: i32, y: i32, z: i32, meta: u8) {
        if y < 0 || y >= 128 {
            return;
        }
        let (cx, cz) = (x >> 4, z >> 4);
        let (lx, lz) = ((x & 15) as usize, (z & 15) as usize);
        let Some(c) = self.chunks.get_mut(&(cx, cz)) else { return };
        if c.meta.get(lx, y as usize, lz) == meta {
            return;
        }
        c.meta.set(lx, y as usize, lz, meta);
        c.dirty = true;
        self.changed.push([x, y, z]);
        let id = self.block(x, y, z);
        self.notify_neighbors(x, y, z, id);
        if crate::redstone::relevant(id) {
            self.rs_changed(x, y, z);
        }
    }

    /// `ry.j(x, y, z, id)`: avisa os seis vizinhos de que o bloco em (x, y, z) virou `id`.
    pub fn notify_neighbors(&mut self, x: i32, y: i32, z: i32, id: u8) {
        for (dx, dy, dz) in [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)] {
            if self.suppress_notify {
                return;
            }
            let (nx, ny, nz) = (x + dx, y + dy, z + dz);
            let here = self.block(nx, ny, nz);
            if here != 0 {
                self.on_neighbor_changed(nx, ny, nz, here, id);
            }
        }
    }

    // ------------------------------------------------------------------ ganchos por bloco

    /// `yy.a(ry, x, y, z)` (onBlockAdded).
    pub(crate) fn on_block_added(&mut self, x: i32, y: i32, z: i32, id: u8) {
        match id {
            8 | 10 => {
                self.lava_meets_water(x, y, z, id);
                if self.block(x, y, z) == id {
                    self.schedule_tick(x, y, z, id, tick_rate(id));
                }
            }
            9 | 11 => self.lava_meets_water(x, y, z, id),
            12 | 13 => self.schedule_tick(x, y, z, id, 3),
            50 => self.torch_added(x, y, z, id),
            75 | 76 => {
                self.torch_added(x, y, z, id);
                self.schedule_tick(x, y, z, id, 2);
            }
            55 | 69 => self.rs_support(x, y, z, id),
            93 | 94 => self.rs_repeater_neighbor(x, y, z, id),
            33 | 29 => self.piston_check(x, y, z),
            77 => {
                self.rs_support(x, y, z, id);
                if self.meta(x, y, z) & 8 != 0 {
                    self.schedule_tick(x, y, z, 77, 20);
                }
            }
            51 => self.fire_added(x, y, z),
            66 | 27 | 28 => self.rail_added(x, y, z),
            54 => self.chest_added(x, y, z),
            61 | 62 => self.furnace_added(x, y, z),
            _ => {}
        }
    }

    /// `yy.a(ry, x, y, z, vizinho)` (onNeighborBlockChange).
    fn on_neighbor_changed(&mut self, x: i32, y: i32, z: i32, id: u8, changed: u8) {
        match id {
            8 | 10 => self.lava_meets_water(x, y, z, id),
            9 | 11 => {
                // `add.a`: o líquido parado volta a correr quando um vizinho muda
                self.lava_meets_water(x, y, z, id);
                if self.block(x, y, z) == id {
                    self.still_to_flowing(x, y, z, id);
                }
            }
            12 | 13 => self.schedule_tick(x, y, z, id, 3),
            50 => self.torch_neighbor(x, y, z, id),
            75 | 76 => {
                self.torch_neighbor(x, y, z, id);
                if self.block(x, y, z) == id {
                    self.schedule_tick(x, y, z, id, 2);
                }
            }
            55 => {
                self.rs_support(x, y, z, id);
                if self.block(x, y, z) == id {
                    self.rs_update(x, y, z);
                }
            }
            69 | 77 => self.rs_support(x, y, z, id),
            63 | 68 => {
                // a placa cai se perde o bloco de baixo (em pé) ou de trás (na parede)
                let meta = self.meta(x, y, z);
                let held = if id == 63 {
                    self.is_normal_cube_solid(x, y - 1, z) || matches!(self.block(x, y - 1, z), 63 | 68)
                } else {
                    let b = match meta {
                        2 => [x, y, z + 1],
                        3 => [x, y, z - 1],
                        4 => [x + 1, y, z],
                        _ => [x - 1, y, z],
                    };
                    self.is_normal_cube(b[0], b[1], b[2])
                };
                if !held {
                    self.pop_off(x, y, z);
                }
            }
            93 | 94 => self.rs_repeater_neighbor(x, y, z, id),
            33 | 29 => self.piston_check(x, y, z),
            64 | 71 => {
                if self.door_neighbor(x, y, z, id) && changed > 0 {
                    self.rs_consumer(x, y, z);
                }
            }
            46 | 25 => self.rs_consumer(x, y, z),
            27 => {
                if self.rail_neighbor(x, y, z, id, changed) {
                    self.rs_consumer(x, y, z);
                }
            }
            66 | 28 => {
                self.rail_neighbor(x, y, z, id, changed);
            }
            51 => self.fire_neighbor(x, y, z),
            65 => self.ladder_neighbor(x, y, z, id),
            106 => self.vine_neighbor(x, y, z),
            6 | 31 | 32 | 37 | 38 | 39 | 40 | 59 => self.plant_neighbor(x, y, z, id),
            _ => {}
        }
    }

    /// `yy.a(ry, x, y, z, Random)` (updateTick).
    pub(crate) fn update_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        match id {
            8 | 10 => self.flowing_tick(x, y, z, id),
            9 | 11 => self.still_tick(x, y, z, id),
            12 | 13 => self.falling_tick(x, y, z, id),
            51 => self.fire_tick(x, y, z),
            75 | 76 => self.rs_torch_tick(x, y, z, id),
            77 => self.rs_button_tick(x, y, z),
            93 | 94 => self.rs_repeater_tick(x, y, z, id),
            _ => {}
        }
    }

    // ------------------------------------------------------------------ líquidos

    fn mat_at(&mut self, x: i32, y: i32, z: i32) -> u8 {
        let id = self.block(x, y, z);
        material(id)
    }

    /// `agw.g(ry, x, y, z)`: o metadado do líquido do mesmo material do bloco `id`, ou -1.
    fn decay(&mut self, id: u8, x: i32, y: i32, z: i32) -> i32 {
        if self.mat_at(x, y, z) != material(id) { -1 } else { self.meta(x, y, z) as i32 }
    }

    /// `agw.j`: a lava encostada na água vira obsidiana (fonte) ou pedregulho (correndo até 4).
    fn lava_meets_water(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if self.block(x, y, z) != id || material(id) != LAVA {
            return;
        }
        let touches = [(0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0), (0, 1, 0)].into_iter().any(|(dx, dy, dz)| self.mat_at(x + dx, y + dy, z + dz) == WATER);
        if touches {
            let meta = self.meta(x, y, z);
            if meta == 0 {
                self.set_block_notify(x, y, z, OBSIDIAN);
            } else if meta <= 4 {
                self.set_block_notify(x, y, z, COBBLESTONE);
            }
            self.fizz(x, y, z);
        }
    }

    /// `add.j`: líquido parado → correndo (mesmo metadado) e agenda o tick.
    fn still_to_flowing(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let meta = self.meta(x, y, z);
        self.suppress_notify = true;
        self.set_block_meta_hooked(x, y, z, id - 1, meta);
        self.schedule_tick(x, y, z, id - 1, tick_rate(id));
        self.suppress_notify = false;
    }

    /// `ahx.j`: líquido correndo → parado (mesmo metadado).
    fn flowing_to_still(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let meta = self.meta(x, y, z);
        self.set_block_meta_hooked(x, y, z, id + 1, meta);
    }

    /// `ahx.l`: o bloco impede o líquido (portas, placas, escadas, cana, e tudo que bloqueia movimento).
    fn blocks_liquid(&mut self, x: i32, y: i32, z: i32) -> bool {
        let id = self.block(x, y, z);
        if matches!(id, 63 | 64 | 65 | 71 | 83) {
            return true;
        }
        if id == 0 {
            return false;
        }
        let m = material(id);
        m == PORTAL || MATERIAL_D[id as usize]
    }

    /// `ahx.m`: o líquido `mat` pode entrar nessa célula.
    fn can_flow_into(&mut self, mat: u8, x: i32, y: i32, z: i32) -> bool {
        let here = self.mat_at(x, y, z);
        if here == mat {
            false
        } else if here == LAVA {
            false
        } else {
            !self.blocks_liquid(x, y, z)
        }
    }

    /// `ahx.f`: o menor decaimento entre os vizinhos; conta as fontes vizinhas em `sources`.
    fn min_decay(&mut self, id: u8, x: i32, y: i32, z: i32, best: i32, sources: &mut i32) -> i32 {
        let mut d = self.decay(id, x, y, z);
        if d < 0 {
            return best;
        }
        if d == 0 {
            *sources += 1;
        }
        if d >= 8 {
            d = 0;
        }
        if best >= 0 && d >= best { best } else { d }
    }

    /// `ahx.c`: a distância até um buraco para onde a água escorre, buscando até 4 células.
    fn flow_distance(&mut self, id: u8, x: i32, y: i32, z: i32, steps: i32, from: usize) -> i32 {
        let mut best = 1000;
        for dir in 0..4usize {
            if (dir == 0 && from == 1) || (dir == 1 && from == 0) || (dir == 2 && from == 3) || (dir == 3 && from == 2) {
                continue;
            }
            let (nx, nz) = (x + [-1, 1, 0, 0][dir], z + [0, 0, -1, 1][dir]);
            let same_source = self.mat_at(nx, y, nz) == material(id) && self.meta(nx, y, nz) == 0;
            if !self.blocks_liquid(nx, y, nz) && !same_source {
                if !self.blocks_liquid(nx, y - 1, nz) {
                    return steps;
                }
                if steps < 4 {
                    let d = self.flow_distance(id, nx, y, nz, steps + 1, dir);
                    if d < best {
                        best = d;
                    }
                }
            }
        }
        best
    }

    /// `ahx.k`: para quais dos 4 lados a água deve correr (os de menor distância até um buraco).
    fn flow_directions(&mut self, id: u8, x: i32, y: i32, z: i32) {
        let mut dist = [1000i32; 4];
        for dir in 0..4usize {
            let (nx, nz) = (x + [-1, 1, 0, 0][dir], z + [0, 0, -1, 1][dir]);
            let same_source = self.mat_at(nx, y, nz) == material(id) && self.meta(nx, y, nz) == 0;
            if !self.blocks_liquid(nx, y, nz) && !same_source {
                dist[dir] = if !self.blocks_liquid(nx, y - 1, nz) { 0 } else { self.flow_distance(id, nx, y, nz, 1, dir) };
            }
        }
        let min = *dist.iter().min().unwrap();
        self.flow_dirs[flow_slot(id)] = [dist[0] == min, dist[1] == min, dist[2] == min, dist[3] == min];
    }

    /// `ahx.g(ry, x, y, z, decaimento)`: espalha o líquido para a célula (quebrando o que estiver lá).
    fn spread_into(&mut self, id: u8, x: i32, y: i32, z: i32, decay: i32) {
        if !self.can_flow_into(material(id), x, y, z) {
            return;
        }
        let there = self.block(x, y, z);
        if there > 0 {
            if material(id) == LAVA {
                self.fizz(x, y, z);
            } else {
                let meta = self.meta(x, y, z);
                self.world_drop(x, y, z, there, meta);
            }
        }
        self.set_block_meta_notify(x, y, z, id, decay as u8);
    }

    /// `ahx.a(ry, x, y, z, Random)`: o tick do líquido correndo.
    fn flowing_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let mut decay = self.decay(id, x, y, z);
        let spread = if material(id) == LAVA { 2 } else { 1 };
        let mut settle = true;
        if decay > 0 {
            let mut sources = 0;
            let mut best = -100;
            best = self.min_decay(id, x - 1, y, z, best, &mut sources);
            best = self.min_decay(id, x + 1, y, z, best, &mut sources);
            best = self.min_decay(id, x, y, z - 1, best, &mut sources);
            best = self.min_decay(id, x, y, z + 1, best, &mut sources);
            let mut new_decay = best + spread;
            if new_decay >= 8 || best < 0 {
                new_decay = -1;
            }
            let above = self.decay(id, x, y + 1, z);
            if above >= 0 {
                new_decay = if above >= 8 { above } else { above + 8 };
            }
            if sources >= 2 && material(id) == WATER {
                let below = self.block(x, y - 1, z);
                if MATERIAL_B_SOLID[below as usize] {
                    new_decay = 0;
                } else if self.mat_at(x, y - 1, z) == material(id) && self.meta(x, y, z) == 0 {
                    new_decay = 0;
                }
            }
            if material(id) == LAVA && decay < 8 && new_decay < 8 && new_decay > decay && self.tick_rand(4) != 0 {
                new_decay = decay;
                settle = false;
            }
            if new_decay != decay {
                decay = new_decay;
                if decay < 0 {
                    self.set_block_notify(x, y, z, 0);
                } else {
                    self.set_meta_notify(x, y, z, decay as u8);
                    self.schedule_tick(x, y, z, id, tick_rate(id));
                    self.notify_neighbors(x, y, z, id);
                }
            } else if settle {
                self.flowing_to_still(x, y, z, id);
            }
        } else {
            self.flowing_to_still(x, y, z, id);
        }

        if self.can_flow_into(material(id), x, y - 1, z) {
            if material(id) == LAVA && self.mat_at(x, y - 1, z) == WATER {
                self.set_block_notify(x, y - 1, z, 1);
                self.fizz(x, y - 1, z);
                return;
            }
            let below = if decay >= 8 { decay } else { decay + 8 };
            self.set_block_meta_notify(x, y - 1, z, id, below as u8);
        } else if decay >= 0 && (decay == 0 || self.blocks_liquid(x, y - 1, z)) {
            self.flow_directions(id, x, y, z);
            let mut next = decay + spread;
            if decay >= 8 {
                next = 1;
            }
            if next >= 8 {
                return;
            }
            // lido a cada passo: um tique imediato dentro de `spread_into` pode ter trocado o vetor (`ahx.cb`)
            let slot = flow_slot(id);
            if self.flow_dirs[slot][0] {
                self.spread_into(id, x - 1, y, z, next);
            }
            if self.flow_dirs[slot][1] {
                self.spread_into(id, x + 1, y, z, next);
            }
            if self.flow_dirs[slot][2] {
                self.spread_into(id, x, y, z - 1, next);
            }
            if self.flow_dirs[slot][3] {
                self.spread_into(id, x, y, z + 1, next);
            }
        }
    }

    /// `add.a(ry, x, y, z, Random)`: a lava parada às vezes ateia fogo perto.
    fn still_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if material(id) != LAVA {
            return;
        }
        let n = self.rng.next_int_bound(3);
        let (mut x, mut y, mut z) = (x, y, z);
        for _ in 0..n {
            x += self.rng.next_int_bound(3) - 1;
            y += 1;
            z += self.rng.next_int_bound(3) - 1;
            let here = self.block(x, y, z);
            if here == 0 {
                let flammable = |w: &mut World, a: i32, b: i32, c: i32| {
                    let id = w.block(a, b, c);
                    id != 0 && MATERIAL_G[id as usize]
                };
                if flammable(self, x - 1, y, z) || flammable(self, x + 1, y, z) || flammable(self, x, y, z - 1) || flammable(self, x, y, z + 1) || flammable(self, x, y - 1, z) || flammable(self, x, y + 1, z) {
                    self.set_block_notify(x, y, z, FIRE);
                    return;
                }
            } else if MATERIAL_D[here as usize] {
                return;
            }
        }
    }

    // ------------------------------------------------------------------ blocos que se soltam sem apoio

    /// O bloco quebra sozinho: solta o item (o app o cria) e some.
    pub(crate) fn pop_off(&mut self, x: i32, y: i32, z: i32) {
        let id = self.block(x, y, z);
        let meta = self.meta(x, y, z);
        self.world_drop(x, y, z, id, meta);
        self.set_block_notify(x, y, z, 0);
    }

    /// `bg.g`: o bloco serve de base para a tocha (cubo normal, cerca ou vidro-cerca).
    fn torch_base(&mut self, x: i32, y: i32, z: i32) -> bool {
        let id = self.block(x, y, z);
        self.is_normal_cube(x, y, z) || id == 85 || id == 113
    }

    /// `bg.c`: a tocha tem onde se apoiar (as quatro paredes ou o chão).
    fn torch_can_place(&mut self, x: i32, y: i32, z: i32) -> bool {
        self.is_normal_cube(x - 1, y, z) || self.is_normal_cube(x + 1, y, z) || self.is_normal_cube(x, y, z - 1) || self.is_normal_cube(x, y, z + 1) || self.torch_base(x, y - 1, z)
    }

    /// `bg.h`: confere o apoio; sem ele a tocha cai.
    fn torch_check(&mut self, x: i32, y: i32, z: i32, id: u8) -> bool {
        if !self.torch_can_place(x, y, z) {
            if self.block(x, y, z) == id {
                self.pop_off(x, y, z);
            }
            return false;
        }
        true
    }

    /// `bg.a(ry, x, y, z)`: ao ser colocada, a tocha escolhe a parede ou o chão onde encosta.
    fn torch_added(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if self.is_normal_cube(x - 1, y, z) {
            self.set_meta_notify(x, y, z, 1);
        } else if self.is_normal_cube(x + 1, y, z) {
            self.set_meta_notify(x, y, z, 2);
        } else if self.is_normal_cube(x, y, z - 1) {
            self.set_meta_notify(x, y, z, 3);
        } else if self.is_normal_cube(x, y, z + 1) {
            self.set_meta_notify(x, y, z, 4);
        } else if self.torch_base(x, y - 1, z) {
            self.set_meta_notify(x, y, z, 5);
        }
        self.torch_check(x, y, z, id);
    }

    /// `bg.a(ry, x, y, z, vizinho)`: se a parede ou o chão em que a tocha está some, ela cai.
    fn torch_neighbor(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if !self.torch_check(x, y, z, id) {
            return;
        }
        let meta = self.meta(x, y, z);
        let lost = (meta == 1 && !self.is_normal_cube(x - 1, y, z))
            || (meta == 2 && !self.is_normal_cube(x + 1, y, z))
            || (meta == 3 && !self.is_normal_cube(x, y, z - 1))
            || (meta == 4 && !self.is_normal_cube(x, y, z + 1))
            || (meta == 5 && !self.torch_base(x, y - 1, z));
        if lost {
            self.pop_off(x, y, z);
        }
    }

    /// `afu.a(ry, x, y, z, vizinho)`: a escada de mão cai se a parede some.
    fn ladder_neighbor(&mut self, x: i32, y: i32, z: i32, _id: u8) {
        let meta = self.meta(x, y, z);
        let held = (meta == 2 && self.is_normal_cube(x, y, z + 1))
            || (meta == 3 && self.is_normal_cube(x, y, z - 1))
            || (meta == 4 && self.is_normal_cube(x + 1, y, z))
            || (meta == 5 && self.is_normal_cube(x - 1, y, z));
        if !held {
            self.pop_off(x, y, z);
        }
    }

    /// Plantas (`ahg`, `yy.a(ry,..,vizinho)` + `d`): precisam do solo certo embaixo; sem ele, soltam o item.
    pub(crate) fn plant_neighbor(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let below = self.block(x, y - 1, z);
        let ok = match id {
            6 | 31 | 37 | 38 => matches!(below, 2 | 3 | 60),
            32 => below == 12,
            39 | 40 => self.is_normal_cube(x, y - 1, z),
            59 => below == 60,
            _ => true,
        };
        if !ok {
            self.pop_off(x, y, z);
        }
    }

    // ------------------------------------------------------------------ blocos que caem

    /// Areia e cascalho: se embaixo há ar, fogo ou líquido, descem uma célula (o original solta uma entidade que cai; aqui o bloco
    /// desce a cada tique agendado, 3 por célula).
    fn falling_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if y <= 0 {
            return;
        }
        let below = self.block(x, y - 1, z);
        let free = below == 0 || below == FIRE || is_liquid_block(below);
        if free {
            self.set_block_notify(x, y, z, 0);
            self.set_block_notify(x, y - 1, z, id);
        }
    }
}

impl World {
    /// `ahl.a(ry, x, y, z, vizinho)` + `ahl.g`: a trepadeira perde os lados sem apoio (cubo que bloqueia movimento, ou a trepadeira
    /// de cima com o mesmo lado); sem lado nenhum e sem apoio em cima, cai.
    pub(crate) fn vine_neighbor(&mut self, x: i32, y: i32, z: i32) {
        use crate::block_data::{BLOCK_B, MATERIAL_D};
        const DX: [i32; 4] = [0, -1, 0, 1];
        const DZ: [i32; 4] = [1, 0, -1, 0];
        let supports = |id: u8| id != 0 && BLOCK_B[id as usize] && MATERIAL_D[id as usize];
        let meta = self.meta(x, y, z);
        let mut kept = meta;
        if meta > 0 {
            for i in 0..4 {
                let bit = 1u8 << i;
                if meta & bit != 0
                    && !supports(self.block(x + DX[i], y, z + DZ[i]))
                    && (self.block(x, y + 1, z) != 106 || self.meta(x, y + 1, z) & bit == 0)
                {
                    kept &= !bit;
                }
            }
        }
        if kept == 0 && !supports(self.block(x, y + 1, z)) {
            self.pop_off(x, y, z);
            return;
        }
        if kept != meta {
            self.set_meta_notify(x, y, z, kept);
        }
    }
}

/// Qual `ahx` (água ou lava correndo) é dono do vetor de direções.
fn flow_slot(id: u8) -> usize {
    if id == 10 || id == 11 {
        1
    } else {
        0
    }
}

impl World {
    /// `agw.h(ry, x, y, z)`: o chiado da lava (som `random.fizz` com tom sorteado no `ry.w`; a fumaça usa `Math.random`).
    pub(crate) fn fizz(&mut self, x: i32, y: i32, z: i32) {
        let a = self.rng.next_float();
        let b = self.rng.next_float();
        let pitch = 2.6 + (a - b) * 0.8;
        self.sounds.push(("random.fizz", [x as f64 + 0.5, y as f64 + 0.5, z as f64 + 0.5], 0.5, pitch));
    }
}

impl World {
    /// `yy.b(ry, x, y, z, meta, 0)`: o mundo quebrou o bloco; o app solta o item (`broken`) e aqui se gastam os sorteios do
    /// `ry.w` (quantidade, chance, id e a posição de cada item), que a lava das fontes também usa.
    pub(crate) fn world_drop(&mut self, x: i32, y: i32, z: i32, id: u8, meta: u8) {
        self.broken.push((x, y, z, id, meta));
        crate::items::drop_units(id, meta, &mut self.rng, true);
    }
}

impl World {
    /// `uc.a(ry, x, y, z, vizinho)`: a metade de cima some sem a de baixo; a de baixo some sem a de cima ou sem chão (e leva a de
    /// cima), soltando a porta. Devolve se a porta continua lá.
    pub(crate) fn door_neighbor(&mut self, x: i32, y: i32, z: i32, id: u8) -> bool {
        let meta = self.meta(x, y, z);
        if meta & 8 != 0 {
            if self.block(x, y - 1, z) != id {
                self.set_block_notify(x, y, z, 0);
                return false;
            }
            return true;
        }
        let mut gone = false;
        if self.block(x, y + 1, z) != id {
            self.set_block_notify(x, y, z, 0);
            gone = true;
        }
        if !self.is_normal_cube(x, y - 1, z) {
            self.set_block_notify(x, y, z, 0);
            gone = true;
            if self.block(x, y + 1, z) == id {
                self.set_block_notify(x, y + 1, z, 0);
            }
        }
        if gone {
            self.world_drop(x, y, z, id, meta);
        }
        !gone
    }
}
