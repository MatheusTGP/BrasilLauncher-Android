//! Redstone do 1.0, na forma essencial: pó (`kw`, nível 0 a 15 que cai 1 por bloco), alavanca (`aaa`), botão (`ahv`), tocha de redstone
//! (`ku`, inversora com atraso de 2 tiques), portas e dinamite que respondem à energia. O pó é recalculado de uma vez para a rede inteira
//! quando algo muda (o original propaga por avisos de vizinhança, com o mesmo resultado final).
use std::collections::{HashMap, HashSet, VecDeque};

use crate::world::World;

pub const WIRE: u8 = 55;
pub const LEVER: u8 = 69;
pub const BUTTON: u8 = 77;
pub const TORCH_OFF: u8 = 75;
pub const TORCH_ON: u8 = 76;

const SIDES: [(i32, i32, i32); 6] = [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)];

/// Os blocos que mexem com a rede quando aparecem, somem ou mudam.
pub fn relevant(id: u8) -> bool {
    matches!(id, WIRE | LEVER | BUTTON | TORCH_OFF | TORCH_ON | 93 | 94 | 70 | 72 | 27 | 28)
}

/// O bloco em que alavanca, botão ou tocha estão apoiados (`meta & 7`: 1 oeste, 2 leste, 3 norte, 4 sul, 5 e 6 o chão).
pub fn attached(x: i32, y: i32, z: i32, meta: u8) -> [i32; 3] {
    match meta & 7 {
        1 => [x - 1, y, z],
        2 => [x + 1, y, z],
        3 => [x, y, z - 1],
        4 => [x, y, z + 1],
        _ => [x, y - 1, z],
    }
}

impl World {
    /// A célula é uma fonte ligada (alavanca ou botão acionado).
    fn rs_source_on(&mut self, x: i32, y: i32, z: i32) -> bool {
        match self.block(x, y, z) {
            LEVER | BUTTON => self.meta(x, y, z) & 8 != 0,
            70 | 72 => self.meta(x, y, z) & 1 != 0,
            28 => self.meta(x, y, z) & 8 != 0,
            _ => false,
        }
    }

    /// O bloco sólido em `(x, y, z)` está fortemente energizado: tem uma alavanca ou botão ligado preso a ele, ou uma tocha acesa embaixo.
    fn rs_strong(&mut self, x: i32, y: i32, z: i32) -> bool {
        if !self.is_normal_cube(x, y, z) {
            return false;
        }
        for (dx, dy, dz) in SIDES {
            let (nx, ny, nz) = (x + dx, y + dy, z + dz);
            match self.block(nx, ny, nz) {
                LEVER | BUTTON => {
                    let m = self.meta(nx, ny, nz);
                    if m & 8 != 0 && attached(nx, ny, nz, m) == [x, y, z] {
                        return true;
                    }
                }
                70 | 72 if dy == 1 && self.meta(nx, ny, nz) & 1 != 0 => return true,
                TORCH_ON if dy == -1 => return true,
                94 => {
                    let m = self.meta(nx, ny, nz);
                    if repeater_cells(nx, ny, nz, m).0 == [x, y, z] {
                        return true;
                    }
                }
                _ => {}
            }
        }
        false
    }

    /// `ry.v(x, y, z)`: alguém energiza esta célula (consumidor: porta, dinamite, tocha). `skip` é uma célula a ignorar.
    pub(crate) fn rs_powered(&mut self, x: i32, y: i32, z: i32, skip: Option<[i32; 3]>) -> bool {
        for (dx, dy, dz) in SIDES {
            let n = [x + dx, y + dy, z + dz];
            if Some(n) == skip {
                continue;
            }
            match self.block(n[0], n[1], n[2]) {
                94 => {
                    let m = self.meta(n[0], n[1], n[2]);
                    if repeater_cells(n[0], n[1], n[2], m).0 == [x, y, z] {
                        return true;
                    }
                }
                WIRE => {
                    if self.meta(n[0], n[1], n[2]) > 0 {
                        return true;
                    }
                }
                TORCH_ON => {
                    // a tocha não energiza o bloco em que está apoiada
                    let m = self.meta(n[0], n[1], n[2]);
                    if attached(n[0], n[1], n[2], m) != [x, y, z] {
                        return true;
                    }
                }
                LEVER | BUTTON | 70 | 72 | 28 => {
                    if self.rs_source_on(n[0], n[1], n[2]) {
                        return true;
                    }
                }
                _ => {
                    if self.rs_strong(n[0], n[1], n[2]) {
                        return true;
                    }
                }
            }
        }
        false
    }

    /// As células de pó ligadas a `(x, y, z)` (mesmo nível, ou um degrau acima/abaixo quando nada bloqueia).
    fn rs_wire_neighbors(&mut self, x: i32, y: i32, z: i32) -> Vec<[i32; 3]> {
        let mut out = Vec::new();
        for (dx, dz) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
            let (nx, nz) = (x + dx, z + dz);
            if self.block(nx, y, nz) == WIRE {
                out.push([nx, y, nz]);
            }
            if self.block(nx, y + 1, nz) == WIRE && !self.is_normal_cube(x, y + 1, z) {
                out.push([nx, y + 1, nz]);
            }
            if self.block(nx, y - 1, nz) == WIRE && !self.is_normal_cube(nx, y, nz) {
                out.push([nx, y - 1, nz]);
            }
        }
        out
    }

    /// Esta célula de pó recebe 15 direto de uma fonte vizinha (ou de uma tocha acesa embaixo, ou de um bloco energizado).
    fn rs_wire_fed(&mut self, x: i32, y: i32, z: i32) -> bool {
        for (dx, dy, dz) in SIDES {
            let (nx, ny, nz) = (x + dx, y + dy, z + dz);
            if self.rs_source_on(nx, ny, nz) {
                return true;
            }
            if self.block(nx, ny, nz) == 94 {
                let m = self.meta(nx, ny, nz);
                if repeater_cells(nx, ny, nz, m).0 == [x, y, z] {
                    return true;
                }
            }
            if self.block(nx, ny, nz) == TORCH_ON && dy != 1 {
                return true;
            }
            if dy != 1 && self.rs_strong(nx, ny, nz) {
                return true;
            }
        }
        false
    }

    /// `kw.g`: recalcula a rede de pó perto de `(x, y, z)` e avisa os consumidores perto das células que mudaram.
    pub(crate) fn rs_update(&mut self, x: i32, y: i32, z: i32) {
        if self.rs_busy {
            return;
        }
        self.rs_busy = true;
        let mut queue: VecDeque<[i32; 3]> = VecDeque::new();
        for dx in -2..=2 {
            for dy in -2..=2 {
                for dz in -2..=2 {
                    if self.block(x + dx, y + dy, z + dz) == WIRE {
                        queue.push_back([x + dx, y + dy, z + dz]);
                    }
                }
            }
        }
        // a rede toda, por largura
        let mut net: HashSet<[i32; 3]> = HashSet::new();
        while let Some(p) = queue.pop_front() {
            if net.len() > 900 || !net.insert(p) {
                continue;
            }
            for n in self.rs_wire_neighbors(p[0], p[1], p[2]) {
                if !net.contains(&n) {
                    queue.push_back(n);
                }
            }
        }
        // níveis: 15 onde há fonte; o resto vem dos vizinhos menos 1 (até estabilizar)
        let cells: Vec<[i32; 3]> = net.iter().copied().collect();
        let mut level: HashMap<[i32; 3], i32> = HashMap::new();
        for p in &cells {
            let fed = self.rs_wire_fed(p[0], p[1], p[2]);
            level.insert(*p, if fed { 15 } else { 0 });
        }
        let mut adj: HashMap<[i32; 3], Vec<[i32; 3]>> = HashMap::new();
        for p in &cells {
            let n = self.rs_wire_neighbors(p[0], p[1], p[2]);
            adj.insert(*p, n);
        }
        for _ in 0..16 {
            let mut changed = false;
            for p in &cells {
                let best = adj[p].iter().filter_map(|n| level.get(n)).max().copied().unwrap_or(0) - 1;
                if best > level[p] {
                    level.insert(*p, best);
                    changed = true;
                }
            }
            if !changed {
                break;
            }
        }
        let mut touched: Vec<[i32; 3]> = vec![[x, y, z]];
        for (p, l) in &level {
            if self.meta(p[0], p[1], p[2]) as i32 != *l {
                self.set_meta_quiet_pub(p[0], p[1], p[2], *l as u8);
                touched.push(*p);
            }
        }
        // quem está perto de uma célula que mudou confere a energia (portas, dinamite, tochas)
        let mut seen: HashSet<[i32; 3]> = HashSet::new();
        for p in touched {
            for dx in -2..=2 {
                for dy in -2..=2 {
                    for dz in -2..=2 {
                        let c = [p[0] + dx, p[1] + dy, p[2] + dz];
                        if seen.insert(c) {
                            self.rs_consumer(c[0], c[1], c[2]);
                        }
                    }
                }
            }
        }
        self.rs_busy = false;
    }

    /// Um consumidor confere a energia: a porta abre/fecha, a dinamite acende, a tocha agenda sua inversão.
    pub(crate) fn rs_consumer(&mut self, x: i32, y: i32, z: i32) {
        match self.block(x, y, z) {
            id @ (64 | 71) => {
                let m = self.meta(x, y, z);
                let bottom = if m & 8 != 0 { y - 1 } else { y };
                if self.block(x, bottom, z) != id {
                    return;
                }
                let powered = self.rs_powered(x, bottom, z, None) || self.rs_powered(x, bottom + 1, z, None);
                let open = self.meta(x, bottom, z) & 4 != 0;
                if powered != open {
                    let (bm, tm) = (self.meta(x, bottom, z), self.meta(x, bottom + 1, z));
                    self.set_meta_quiet_pub(x, bottom, z, bm ^ 4);
                    self.set_meta_quiet_pub(x, bottom + 1, z, tm ^ 4);
                    self.sounds.push((if open { "random.door_close" } else { "random.door_open" }, [x as f64 + 0.5, bottom as f64 + 0.5, z as f64 + 0.5], 1.0, 1.0));
                }
            }
            25 => {
                // bloco musical (`aj.a`): toca quando recebe energia; o timbre vem do bloco de baixo
                let powered = self.rs_powered(x, y, z, None);
                let was = self.notes_on.contains(&[x, y, z]);
                if powered && !was {
                    self.notes_on.insert([x, y, z]);
                    let below = self.block(x, y - 1, z);
                    let name = match below {
                        1 | 4 | 7 | 14 | 15 | 16 | 21 | 22 | 24 | 41 | 42 | 43 | 44 | 45 | 48 | 49 | 56 | 57 | 61 | 62 | 67 | 73 | 74 | 87 | 97 | 98 | 108 | 109 | 112 | 113 | 114 => "note.bd",
                        12 | 13 | 88 => "note.snare",
                        20 | 102 => "note.hat",
                        5 | 17 | 47 | 53 | 54 | 58 | 64 | 85 | 96 | 107 => "note.bassattack",
                        _ => "note.harp",
                    };
                    let note = self.meta(x, y, z) as f32;
                    self.sounds.push((name, [x as f64 + 0.5, y as f64 + 0.5, z as f64 + 0.5], 3.0, 2.0f32.powf((note - 12.0) / 12.0)));
                } else if !powered && was {
                    self.notes_on.remove(&[x, y, z]);
                }
            }
            46 => {
                if self.rs_powered(x, y, z, None) {
                    self.set_block_notify(x, y, z, 0);
                    self.primed.push([x, y, z]);
                }
            }
            id @ (TORCH_OFF | TORCH_ON) => self.schedule_tick(x, y, z, id, 2),
            27 => self.rail_power(x, y, z),
            PISTON | STICKY => self.piston_check(x, y, z),
            _ => {}
        }
    }

    /// `ku.a(...)`: a tocha de redstone acende quando o bloco em que está não recebe energia, e apaga quando recebe.
    pub(crate) fn rs_torch_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let meta = self.meta(x, y, z);
        let base = attached(x, y, z, meta);
        let powered = self.rs_powered(base[0], base[1], base[2], Some([x, y, z]));
        let strong = self.rs_strong(base[0], base[1], base[2]);
        let want_on = !(powered || strong);
        if (id == TORCH_ON) != want_on {
            // troca o bloco sem rodar os ganchos da tocha (eles reescolheriam a parede)
            let new = if want_on { TORCH_ON } else { TORCH_OFF };
            if self.put_block(x, y, z, new, Some(meta)) {
                self.notify_neighbors(x, y, z, new);
                self.rs_changed(x, y, z);
            }
        }
    }

    /// Botão: solta depois de 20 tiques.
    pub(crate) fn rs_button_tick(&mut self, x: i32, y: i32, z: i32) {
        let m = self.meta(x, y, z);
        if m & 8 != 0 {
            self.set_meta_notify(x, y, z, m & 7);
        }
    }

    /// Chamado quando um bloco de redstone muda de verdade (aparece, some ou muda de estado).
    pub(crate) fn rs_changed(&mut self, x: i32, y: i32, z: i32) {
        self.rs_update(x, y, z);
    }

    /// Alavanca, botão e pó precisam de apoio: sem ele, soltam o item.
    pub(crate) fn rs_support(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let ok = match id {
            WIRE => self.is_normal_cube(x, y - 1, z),
            _ => {
                let m = self.meta(x, y, z);
                let a = attached(x, y, z, m);
                self.is_normal_cube(a[0], a[1], a[2])
            }
        };
        if !ok {
            self.pop_off(x, y, z);
        }
    }
}

pub const REPEATER_OFF: u8 = 93;
pub const REPEATER_ON: u8 = 94;
pub const PISTON: u8 = 33;
pub const STICKY: u8 = 29;
pub const HEAD: u8 = 34;

/// A direção de cada face do pistão (`meta & 7`): 0 baixo, 1 cima, 2 norte, 3 sul, 4 oeste, 5 leste.
pub fn face_dir(face: u8) -> (i32, i32, i32) {
    match face & 7 {
        0 => (0, -1, 0),
        1 => (0, 1, 0),
        2 => (0, 0, -1),
        3 => (0, 0, 1),
        4 => (-1, 0, 0),
        _ => (1, 0, 0),
    }
}

/// Para onde o repetidor aponta (saída) e de onde recebe (entrada), por `meta & 3` (`mz.f`).
pub fn repeater_cells(x: i32, y: i32, z: i32, meta: u8) -> ([i32; 3], [i32; 3]) {
    match meta & 3 {
        0 => ([x, y, z - 1], [x, y, z + 1]),
        1 => ([x + 1, y, z], [x - 1, y, z]),
        2 => ([x, y, z + 1], [x, y, z - 1]),
        _ => ([x - 1, y, z], [x + 1, y, z]),
    }
}

impl World {
    /// A célula `cell` energiza o repetidor que olha para ela (a entrada).
    fn rs_feeds(&mut self, cell: [i32; 3], toward: [i32; 3]) -> bool {
        let id = self.block(cell[0], cell[1], cell[2]);
        match id {
            WIRE => self.meta(cell[0], cell[1], cell[2]) > 0,
            LEVER | BUTTON | 70 | 72 => self.rs_source_on(cell[0], cell[1], cell[2]),
            TORCH_ON => true,
            REPEATER_ON => {
                let m = self.meta(cell[0], cell[1], cell[2]);
                repeater_cells(cell[0], cell[1], cell[2], m).0 == toward
            }
            _ => self.rs_strong(cell[0], cell[1], cell[2]),
        }
    }

    /// `mz.f`: o repetidor recebe energia pela entrada.
    pub(crate) fn rs_repeater_in(&mut self, x: i32, y: i32, z: i32) -> bool {
        let m = self.meta(x, y, z);
        let input = repeater_cells(x, y, z, m).1;
        self.rs_feeds(input, [x, y, z])
    }

    /// `mz.a(Random)` / `mz.a(vizinho)`: agenda ou executa a troca do repetidor.
    pub(crate) fn rs_repeater_tick(&mut self, x: i32, y: i32, z: i32, id: u8) {
        let meta = self.meta(x, y, z);
        let powered = self.rs_repeater_in(x, y, z);
        let delay = [1, 2, 3, 4][((meta & 12) >> 2) as usize] * 2;
        if id == REPEATER_ON && !powered {
            if self.put_block(x, y, z, REPEATER_OFF, Some(meta)) {
                self.notify_neighbors(x, y, z, REPEATER_OFF);
                self.rs_changed(x, y, z);
            }
        } else if id == REPEATER_OFF {
            if self.put_block(x, y, z, REPEATER_ON, Some(meta)) {
                self.notify_neighbors(x, y, z, REPEATER_ON);
                self.rs_changed(x, y, z);
                if !powered {
                    self.schedule_tick(x, y, z, REPEATER_ON, delay);
                }
            }
        }
    }

    pub(crate) fn rs_repeater_neighbor(&mut self, x: i32, y: i32, z: i32, id: u8) {
        if !self.is_normal_cube(x, y - 1, z) {
            self.pop_off(x, y, z);
            return;
        }
        let powered = self.rs_repeater_in(x, y, z);
        let delay = [1, 2, 3, 4][((self.meta(x, y, z) & 12) >> 2) as usize] * 2;
        if (id == REPEATER_ON && !powered) || (id == REPEATER_OFF && powered) {
            self.schedule_tick(x, y, z, id, delay);
        }
    }

    // ------------------------------------------------------------------ pistão

    fn piston_movable(id: u8) -> bool {
        !matches!(id, 7 | 49 | 90 | 23 | 25 | 26 | 54 | 61 | 62 | 33 | 29 | 34 | 36 | 52 | 84 | 116)
    }

    /// `abr.i`: confere se o pistão deve estender ou recolher.
    pub(crate) fn piston_check(&mut self, x: i32, y: i32, z: i32) {
        let id = self.block(x, y, z);
        let meta = self.meta(x, y, z);
        let face = meta & 7;
        let (dx, dy, dz) = face_dir(face);
        let front = [x + dx, y + dy, z + dz];
        let mut powered = false;
        for (sx, sy, sz) in [(-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)] {
            let n = [x + sx, y + sy, z + sz];
            if n == front {
                continue;
            }
            if self.rs_feeds(n, [x, y, z]) {
                powered = true;
            }
        }
        let extended = meta & 8 != 0;
        if powered && !extended {
            // a fila de blocos a empurrar: termina no primeiro espaço livre (ar, líquido, planta, fogo)
            let mut line: Vec<[i32; 3]> = Vec::new();
            let mut cell = front;
            let mut free = false;
            for _ in 0..13 {
                let b = self.block(cell[0], cell[1], cell[2]);
                if b == 0 || (8..=11).contains(&b) || matches!(b, 6 | 31 | 32 | 37 | 38 | 39 | 40 | 51 | 55 | 78) {
                    free = true;
                    break;
                }
                if !Self::piston_movable(b) || line.len() >= 12 {
                    break;
                }
                line.push(cell);
                cell = [cell[0] + dx, cell[1] + dy, cell[2] + dz];
            }
            if !free {
                return;
            }
            for p in line.iter().rev() {
                let b = self.block(p[0], p[1], p[2]);
                let m = self.meta(p[0], p[1], p[2]);
                self.set_block_meta_notify(p[0] + dx, p[1] + dy, p[2] + dz, b, m);
            }
            let head_meta = face | if id == STICKY { 8 } else { 0 };
            self.set_block_meta_notify(front[0], front[1], front[2], HEAD, head_meta);
            self.sounds.push(("tile.piston.out", [x as f64 + 0.5, y as f64 + 0.5, z as f64 + 0.5], 0.5, 0.75 + (x + z) as f32 % 4.0 * 0.05));
            self.set_meta_notify(x, y, z, meta | 8);
        } else if !powered && extended {
            if self.block(front[0], front[1], front[2]) == HEAD {
                self.set_block_notify(front[0], front[1], front[2], 0);
            }
            self.set_meta_notify(x, y, z, meta & 7);
            if id == STICKY {
                let far = [front[0] + dx, front[1] + dy, front[2] + dz];
                let b = self.block(far[0], far[1], far[2]);
                if b != 0 && !(8..=11).contains(&b) && Self::piston_movable(b) {
                    let m = self.meta(far[0], far[1], far[2]);
                    self.set_block_notify(far[0], far[1], far[2], 0);
                    self.set_block_meta_notify(front[0], front[1], front[2], b, m);
                }
            }
        }
    }
}

impl World {
    /// `wx.f`: placas de pressão. A de madeira aperta com qualquer coisa em cima; a de pedra, só com mobs e o jogador.
    pub fn plates_tick(&mut self) {
        let mut cells: HashSet<[i32; 3]> = self.pressed.clone();
        let ents = self.entities.clone();
        for e in &ents {
            for dy in [0, -1] {
                let c = [e[0].floor() as i32, (e[1] + 0.05).floor() as i32 + dy, e[2].floor() as i32];
                if matches!(self.block(c[0], c[1], c[2]), 70 | 72 | 28) {
                    cells.insert(c);
                }
            }
        }
        for c in cells {
            let id = self.block(c[0], c[1], c[2]);
            if id != 70 && id != 72 && id != 28 {
                self.pressed.remove(&c);
                continue;
            }
            let on = ents.iter().any(|e| {
                (match id {
                    72 => true,
                    28 => e[3] == 2.0,
                    _ => e[3] == 0.0,
                })
                    && e[0] > c[0] as f64 + 0.0625
                    && e[0] < c[0] as f64 + 0.9375
                    && e[2] > c[2] as f64 + 0.0625
                    && e[2] < c[2] as f64 + 0.9375
                    && e[1] > c[1] as f64 - 0.2
                    && e[1] < c[1] as f64 + 0.35
            });
            // o trilho detector guarda o estado no bit 8 (e a forma nos 3 primeiros); as placas, no bit 1
            let meta = self.meta(c[0], c[1], c[2]);
            let (was, new) = if id == 28 { (meta & 8 != 0, (meta & 7) | if on { 8 } else { 0 }) } else { (meta & 1 != 0, on as u8) };
            if on != was {
                self.set_meta_notify(c[0], c[1], c[2], new);
            }
            if on {
                self.pressed.insert(c);
            } else {
                self.pressed.remove(&c);
            }
        }
    }
}

impl World {
    /// `afr.f`: o trilho elétrico (27) liga com energia nele ou em outro trilho elétrico energizado a até 8 blocos ao longo do trilho.
    pub(crate) fn rail_power(&mut self, x: i32, y: i32, z: i32) {
        if self.block(x, y, z) != 27 {
            return;
        }
        let meta = self.meta(x, y, z);
        let along_z = matches!(meta & 7, 0 | 4 | 5);
        let mut powered = self.rs_powered(x, y, z, None) || self.rs_powered(x, y + 1, z, None);
        if !powered {
            'search: for sign in [-1, 1] {
                for d in 1..=8 {
                    let (cx, cz) = if along_z { (x, z + sign * d) } else { (x + sign * d, z) };
                    if self.block(cx, y, cz) != 27 {
                        break;
                    }
                    if self.rs_powered(cx, y, cz, None) {
                        powered = true;
                        break 'search;
                    }
                }
            }
        }
        if powered != (meta & 8 != 0) {
            self.set_meta_notify(x, y, z, (meta & 7) | if powered { 8 } else { 0 });
        }
    }
}
