//! Forma dos trilhos: porte fiel de `aiq` (a lógica que liga um trilho aos vizinhos) e dos ganchos de `afr` (`onBlockAdded` e
//! `onNeighborBlockChange`). Os trilhos colocados pelas minas e pelo jogador passam por aqui, como no original.
use crate::world::World;

const RAIL: u8 = 66;
const POWERED: u8 = 27;
const DETECTOR: u8 = 28;

/// `afr.e(id)`
pub fn is_rail_id(id: u8) -> bool {
    matches!(id, RAIL | POWERED | DETECTOR)
}

/// `aiq`: um trilho e as duas células a que ele quer se ligar.
#[derive(Clone)]
struct Rail {
    x: i32,
    y: i32,
    z: i32,
    /// `aiq.f`: trilho elétrico ou detector (sem curvas; o bit 8 é o "ligado").
    straight_only: bool,
    conns: Vec<[i32; 3]>,
}

impl World {
    /// `afr.g(ry, x, y, z)`
    fn is_rail(&mut self, x: i32, y: i32, z: i32) -> bool {
        is_rail_id(self.block(x, y, z))
    }

    /// `new aiq(afr, ry, x, y, z)`
    fn rail(&mut self, x: i32, y: i32, z: i32) -> Rail {
        let id = self.block(x, y, z);
        let mut meta = self.meta(x, y, z);
        let straight_only = id == POWERED || id == DETECTOR;
        if straight_only {
            meta &= !8;
        }
        let mut r = Rail { x, y, z, straight_only, conns: Vec::new() };
        r.set_shape(meta);
        r
    }

    /// `aiq.a(am)`: o trilho na célula, um acima ou um abaixo.
    fn rail_near(&mut self, p: [i32; 3]) -> Option<Rail> {
        if self.is_rail(p[0], p[1], p[2]) {
            Some(self.rail(p[0], p[1], p[2]))
        } else if self.is_rail(p[0], p[1] + 1, p[2]) {
            Some(self.rail(p[0], p[1] + 1, p[2]))
        } else if self.is_rail(p[0], p[1] - 1, p[2]) {
            Some(self.rail(p[0], p[1] - 1, p[2]))
        } else {
            None
        }
    }

    /// `aiq.a()`: mantém só as ligações com trilhos que também apontam para este.
    fn rail_refresh(&mut self, r: &mut Rail) {
        let mut i = 0;
        while i < r.conns.len() {
            match self.rail_near(r.conns[i]) {
                Some(o) if o.points_to(r) => {
                    r.conns[i] = [o.x, o.y, o.z];
                    i += 1;
                }
                _ => {
                    r.conns.remove(i);
                }
            }
        }
    }

    /// `aiq.a(int, int, int)`: há trilho na célula, acima ou abaixo.
    fn rail_any(&mut self, x: i32, y: i32, z: i32) -> bool {
        self.is_rail(x, y, z) || self.is_rail(x, y + 1, z) || self.is_rail(x, y - 1, z)
    }

    /// `aiq.b()`: quantos dos quatro lados têm trilho.
    fn rail_count(&mut self, r: &Rail) -> i32 {
        let mut n = 0;
        for (dx, dz) in [(0, -1), (0, 1), (-1, 0), (1, 0)] {
            if self.rail_any(r.x + dx, r.y, r.z + dz) {
                n += 1;
            }
        }
        n
    }

    /// `aiq.d(aiq)`: este trilho passa a se ligar também a `o` e grava a forma nova.
    fn rail_connect(&mut self, r: &mut Rail, o: &Rail) {
        r.conns.push([o.x, o.y, o.z]);
        let n = r.has_xz(r.x, r.z - 1);
        let s = r.has_xz(r.x, r.z + 1);
        let wst = r.has_xz(r.x - 1, r.z);
        let e = r.has_xz(r.x + 1, r.z);
        let mut shape: i32 = -1;
        if n || s {
            shape = 0;
        }
        if wst || e {
            shape = 1;
        }
        if !r.straight_only {
            if s && e && !n && !wst {
                shape = 6;
            }
            if s && wst && !n && !e {
                shape = 7;
            }
            if n && wst && !s && !e {
                shape = 8;
            }
            if n && e && !s && !wst {
                shape = 9;
            }
        }
        shape = self.rail_slope(r, shape);
        if shape < 0 {
            shape = 0;
        }
        let mut meta = shape as u8;
        if r.straight_only {
            meta |= self.meta(r.x, r.y, r.z) & 8;
        }
        self.set_meta_notify(r.x, r.y, r.z, meta);
    }

    /// Retas que sobem: 0 vira 4/5 e 1 vira 2/3 com trilho um acima na ponta.
    fn rail_slope(&mut self, r: &Rail, mut shape: i32) -> i32 {
        if shape == 0 {
            if self.is_rail(r.x, r.y + 1, r.z - 1) {
                shape = 4;
            }
            if self.is_rail(r.x, r.y + 1, r.z + 1) {
                shape = 5;
            }
        }
        if shape == 1 {
            if self.is_rail(r.x + 1, r.y + 1, r.z) {
                shape = 2;
            }
            if self.is_rail(r.x - 1, r.y + 1, r.z) {
                shape = 3;
            }
        }
        shape
    }

    /// `aiq.c(int, int, int)`: o trilho daquela célula aceita se ligar a `r`.
    fn rail_accepts(&mut self, r: &Rail, x: i32, y: i32, z: i32) -> bool {
        let Some(mut o) = self.rail_near([x, y, z]) else { return false };
        self.rail_refresh(&mut o);
        o.can_take(r)
    }

    /// `aiq.a(boolean energizado, boolean forçar)`: escolhe a forma pelos vizinhos, grava e avisa os trilhos ligados.
    fn rail_update(&mut self, mut r: Rail, powered: bool, force: bool) {
        let (x, y, z) = (r.x, r.y, r.z);
        let n = self.rail_accepts(&r, x, y, z - 1);
        let s = self.rail_accepts(&r, x, y, z + 1);
        let wst = self.rail_accepts(&r, x - 1, y, z);
        let e = self.rail_accepts(&r, x + 1, y, z);
        let mut shape: i32 = -1;
        if (n || s) && !wst && !e {
            shape = 0;
        }
        if (wst || e) && !n && !s {
            shape = 1;
        }
        if !r.straight_only {
            if s && e && !n && !wst {
                shape = 6;
            }
            if s && wst && !n && !e {
                shape = 7;
            }
            if n && wst && !s && !e {
                shape = 8;
            }
            if n && e && !s && !wst {
                shape = 9;
            }
        }
        if shape == -1 {
            if n || s {
                shape = 0;
            }
            if wst || e {
                shape = 1;
            }
            if !r.straight_only {
                if powered {
                    if s && e {
                        shape = 6;
                    }
                    if wst && s {
                        shape = 7;
                    }
                    if e && n {
                        shape = 9;
                    }
                    if n && wst {
                        shape = 8;
                    }
                } else {
                    if n && wst {
                        shape = 8;
                    }
                    if e && n {
                        shape = 9;
                    }
                    if wst && s {
                        shape = 7;
                    }
                    if s && e {
                        shape = 6;
                    }
                }
            }
        }
        shape = self.rail_slope(&r, shape);
        if shape < 0 {
            shape = 0;
        }
        r.set_shape(shape as u8);
        let mut meta = shape as u8;
        if r.straight_only {
            meta |= self.meta(x, y, z) & 8;
        }
        if force || self.meta(x, y, z) != meta {
            self.set_meta_notify(x, y, z, meta);
            for i in 0..r.conns.len() {
                if let Some(mut o) = self.rail_near(r.conns[i]) {
                    self.rail_refresh(&mut o);
                    if o.can_take(&r) {
                        self.rail_connect(&mut o, &r);
                    }
                }
            }
        }
    }

    /// `afr.a(ry, x, y, z)` (onBlockAdded) → `afr.a(ry, x, y, z, true)`
    pub(crate) fn rail_added(&mut self, x: i32, y: i32, z: i32) {
        let r = self.rail(x, y, z);
        let powered = self.rs_powered(x, y, z, None);
        self.rail_update(r, powered, true);
    }

    /// `afr.a(ry, x, y, z, vizinho)` (onNeighborBlockChange): sem apoio o trilho cai; o comum refaz a curva quando uma fonte
    /// de energia muda ao lado de um cruzamento de 3 trilhos. Devolve se o trilho continua lá.
    pub(crate) fn rail_neighbor(&mut self, x: i32, y: i32, z: i32, id: u8, changed: u8) -> bool {
        let meta = self.meta(x, y, z);
        let shape = if id != RAIL { meta & 7 } else { meta };
        let lost = !self.is_normal_cube(x, y - 1, z)
            || (shape == 2 && !self.is_normal_cube(x + 1, y, z))
            || (shape == 3 && !self.is_normal_cube(x - 1, y, z))
            || (shape == 4 && !self.is_normal_cube(x, y, z - 1))
            || (shape == 5 && !self.is_normal_cube(x, y, z + 1));
        if lost {
            self.pop_off(x, y, z);
            return false;
        }
        if id == RAIL && provides_power(changed) {
            let r = self.rail(x, y, z);
            if self.rail_count(&r) == 3 {
                let powered = self.rs_powered(x, y, z, None);
                self.rail_update(r, powered, false);
            }
        }
        true
    }
}

/// `yy.g()` (canProvidePower).
fn provides_power(id: u8) -> bool {
    matches!(id, 28 | 55 | 69 | 70 | 72 | 75 | 76 | 77 | 93 | 94)
}

impl Rail {
    /// `aiq.a(int)`: as duas células de cada forma.
    fn set_shape(&mut self, shape: u8) {
        let (x, y, z) = (self.x, self.y, self.z);
        self.conns = match shape {
            0 => vec![[x, y, z - 1], [x, y, z + 1]],
            1 => vec![[x - 1, y, z], [x + 1, y, z]],
            2 => vec![[x - 1, y, z], [x + 1, y + 1, z]],
            3 => vec![[x - 1, y + 1, z], [x + 1, y, z]],
            4 => vec![[x, y + 1, z - 1], [x, y, z + 1]],
            5 => vec![[x, y, z - 1], [x, y + 1, z + 1]],
            6 => vec![[x + 1, y, z], [x, y, z + 1]],
            7 => vec![[x - 1, y, z], [x, y, z + 1]],
            8 => vec![[x - 1, y, z], [x, y, z - 1]],
            9 => vec![[x + 1, y, z], [x, y, z - 1]],
            _ => Vec::new(),
        };
    }

    /// `aiq.b(aiq)`: uma das ligações cai na coluna de `o`.
    fn points_to(&self, o: &Rail) -> bool {
        self.conns.iter().any(|c| c[0] == o.x && c[2] == o.z)
    }

    /// `aiq.b(int, int, int)`
    fn has_xz(&self, x: i32, z: i32) -> bool {
        self.conns.iter().any(|c| c[0] == x && c[2] == z)
    }

    /// `aiq.c(aiq)`: ainda há lugar para ligar `o` (ou já está ligado).
    fn can_take(&self, o: &Rail) -> bool {
        self.points_to(o) || self.conns.len() != 2
    }
}
