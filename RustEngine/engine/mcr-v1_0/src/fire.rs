//! O fogo (`wj`, BlockFire): queima em ciclos de 40 tiques, envelhece (metadado 0 a 15), pega nos blocos inflamáveis em volta e se
//! apaga sem combustível ou na chuva.
use crate::{block_data::OPAQUE_CUBE, world::World};

pub const FIRE: u8 = 51;
const NETHERRACK: u8 = 87;
const TNT: u8 = 46;

/// `wj.a[id]` (incentivo) e `wj.cb[id]` (facilidade de pegar fogo), de `wj.x_()`.
fn flammability(id: u8) -> (i32, i32) {
    match id {
        5 | 85 | 53 => (5, 20),
        17 => (5, 5),
        18 => (30, 60),
        47 => (30, 20),
        46 => (15, 100),
        31 => (60, 100),
        35 => (30, 60),
        106 => (15, 100),
        _ => (0, 0),
    }
}

impl World {
    /// `ry.g(x, y, z)`: cubo sólido e opaco.
    fn normal_cube(&mut self, x: i32, y: i32, z: i32) -> bool {
        let id = self.block(x, y, z);
        id != 0 && OPAQUE_CUBE[id as usize]
    }

    /// `wj.c(kq, x, y, z)`: o bloco incentiva o fogo.
    fn fire_flammable(&mut self, x: i32, y: i32, z: i32) -> bool {
        flammability(self.block(x, y, z)).0 > 0
    }

    /// `wj.g`: algum dos seis vizinhos pega fogo.
    fn fire_neighbor_flammable(&mut self, x: i32, y: i32, z: i32) -> bool {
        [(1, 0, 0), (-1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)].into_iter().any(|(dx, dy, dz)| self.fire_flammable(x + dx, y + dy, z + dz))
    }

    /// `wj.h`: o maior incentivo entre os vizinhos de uma célula de ar.
    fn fire_encouragement(&mut self, x: i32, y: i32, z: i32) -> i32 {
        if self.block(x, y, z) != 0 {
            return 0;
        }
        [(1, 0, 0), (-1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)].into_iter().map(|(dx, dy, dz)| flammability(self.block(x + dx, y + dy, z + dz)).0).max().unwrap_or(0)
    }

    /// `ry.w(x, y, z)`: chove sobre a célula (chuva forte e a célula vê o céu).
    pub(crate) fn rain_at(&mut self, x: i32, y: i32, z: i32) -> bool {
        self.weather.rain > 0.2 && y >= self.rain_height(x, z) && self.terrain.temperature_at(x, z) > 0.15f32
    }

    fn raining_hard(&self) -> bool {
        self.weather.rain > 0.2
    }

    /// `wj.a(ry, x, y, z, Random)`: um tique do fogo.
    pub(crate) fn fire_tick(&mut self, x: i32, y: i32, z: i32) {
        let on_fuel = self.block(x, y - 1, z) == NETHERRACK;
        if !(self.normal_cube(x, y - 1, z) || self.fire_neighbor_flammable(x, y, z)) {
            self.set_block_notify(x, y, z, 0);
        }
        let wet = self.rain_at(x, y, z) || self.rain_at(x - 1, y, z) || self.rain_at(x + 1, y, z) || self.rain_at(x, y, z - 1) || self.rain_at(x, y, z + 1);
        if !(on_fuel || !self.raining_hard() || !wet) {
            self.set_block_notify(x, y, z, 0);
            return;
        }
        if self.block(x, y, z) != FIRE {
            return;
        }
        let age = self.meta(x, y, z) as i32;
        if age < 15 {
            let next = age + self.rng.next_int_bound(3) / 2;
            self.set_meta_quiet_pub(x, y, z, next as u8);
        }
        self.schedule_tick(x, y, z, FIRE, 40);
        if !on_fuel && !self.fire_neighbor_flammable(x, y, z) {
            if !self.normal_cube(x, y - 1, z) || age > 3 {
                self.set_block_notify(x, y, z, 0);
            }
        } else if !on_fuel && !self.fire_flammable(x, y - 1, z) && age == 15 && self.rng.next_int_bound(4) == 0 {
            self.set_block_notify(x, y, z, 0);
        } else {
            self.fire_catch(x + 1, y, z, 300, age);
            self.fire_catch(x - 1, y, z, 300, age);
            self.fire_catch(x, y - 1, z, 250, age);
            self.fire_catch(x, y + 1, z, 250, age);
            self.fire_catch(x, y, z - 1, 300, age);
            self.fire_catch(x, y, z + 1, 300, age);
            for nx in x - 1..=x + 1 {
                for nz in z - 1..=z + 1 {
                    for ny in y - 1..=y + 4 {
                        if nx == x && ny == y && nz == z {
                            continue;
                        }
                        let mut chance = 100;
                        if ny > y + 1 {
                            chance += (ny - (y + 1)) * 100;
                        }
                        let enc = self.fire_encouragement(nx, ny, nz);
                        if enc > 0 {
                            let n = (enc + 40) / (age + 30);
                            // as quatro condições de chuva do original (a segunda usa `z` do centro: reproduzido)
                            if n > 0 && self.rng.next_int_bound(chance) <= n && (!self.raining_hard() || !self.rain_at(nx, ny, nz)) && !self.rain_at(nx - 1, ny, z) && !self.rain_at(nx + 1, ny, nz) && !self.rain_at(nx, ny, nz - 1) && !self.rain_at(nx, ny, nz + 1) {
                                let fresh = (age + self.rng.next_int_bound(5) / 4).min(15);
                                self.set_block_meta_notify(nx, ny, nz, FIRE, fresh as u8);
                            }
                        }
                    }
                }
            }
        }
    }

    /// `wj.a(ry, x, y, z, int, Random, int)`: tenta incendiar (ou queimar até virar nada) o bloco vizinho.
    fn fire_catch(&mut self, x: i32, y: i32, z: i32, chance: i32, age: i32) {
        let id = self.block(x, y, z);
        let ease = flammability(id).1;
        if self.rng.next_int_bound(chance) < ease {
            if self.rng.next_int_bound(age + 10) < 5 && !self.rain_at(x, y, z) {
                let fresh = (age + self.rng.next_int_bound(5) / 4).min(15);
                self.set_block_meta_notify(x, y, z, FIRE, fresh as u8);
            } else {
                self.set_block_notify(x, y, z, 0);
            }
            if id == TNT {
                // `yy.am.e(ry, x, y, z, 1)`: a dinamite pega fogo e vira dinamite acesa
                self.primed.push([x, y, z]);
            }
        }
    }

    /// `wj.a(ry, x, y, z)`: o fogo foi colocado.
    pub(crate) fn fire_added(&mut self, x: i32, y: i32, z: i32) {
        if !self.normal_cube(x, y - 1, z) && !self.fire_neighbor_flammable(x, y, z) {
            self.set_block_notify(x, y, z, 0);
        } else {
            self.schedule_tick(x, y, z, FIRE, 40);
        }
    }

    /// `wj.a(ry, x, y, z, int)`: um vizinho mudou; sem apoio nem combustível, o fogo apaga.
    pub(crate) fn fire_neighbor(&mut self, x: i32, y: i32, z: i32) {
        if !self.normal_cube(x, y - 1, z) && !self.fire_neighbor_flammable(x, y, z) {
            self.set_block_notify(x, y, z, 0);
        }
    }
}
