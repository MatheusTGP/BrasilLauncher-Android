//! Itens soltos no chão: porte de `ih` (EntityItem) e do recolhimento de `vi`. Reaproveita o corpo físico do jogador
//! (`physics::Player`, que é o `ia.b` portado) com a caixa de 0,25 do item e sem degrau.
use mcr_core::{
    inventory::{Inventory, ItemRules, ItemStack},
    jrandom::JavaRandom,
    version::DroppedView,
};

use crate::{
    block_data::{OPAQUE_CUBE, SLIPPERINESS},
    physics::{Aabb, BlockSource, Player},
};

const LAVA: [u8; 2] = [10, 11];
/// `ih.a()`: some depois de 6000 tiques (5 minutos).
const LIFETIME: i32 = 6000;

#[inline]
fn floor(v: f64) -> i32 {
    let i = v as i32;
    if v < i as f64 { i - 1 } else { i }
}

pub struct ItemEntity {
    pub body: Player,
    pub stack: ItemStack,
    /// `ih.b`
    pub age: i32,
    /// `ih.c`: espera antes de poder ser recolhido
    pub pickup_delay: i32,
    /// `ih.d`: giro inicial (rad)
    pub spin: f32,
    /// posição no tique anterior (`p`, `q`, `r`), para interpolar o desenho
    pub prev: [f64; 3],
}

impl ItemEntity {
    /// `ih.<init>(ry, x, y, z, dk)`: caixa de 0,25, olhos a metade da altura, e um empurrão para cima e para os lados.
    fn new(x: f64, y: f64, z: f64, stack: ItemStack, rng: &mut JavaRandom) -> Self {
        let mut body = Player::new(x, y, z);
        body.width = 0.25;
        body.height = 0.25;
        body.eye = 0.25f32 / 2.0f32;
        body.step_height = 0.0;
        body.set_position(x, y, z);
        // o original sorteia com Math.random() (sem semente): usamos o gerador do app
        let spin = (rng.next_double() * std::f64::consts::PI * 2.0) as f32;
        body.yaw = (rng.next_double() * 360.0) as f32;
        body.vx = (rng.next_double() * 0.2f32 as f64 - 0.1f32 as f64) as f32 as f64;
        body.vy = 0.2f32 as f64;
        body.vz = (rng.next_double() * 0.2f32 as f64 - 0.1f32 as f64) as f32 as f64;
        Self { body, stack, age: 0, pickup_delay: 10, spin, prev: [x, y, z] }
    }

    /// `ia.c(x, y, z)`: se o centro está dentro de um bloco sólido, empurra para o lado livre mais perto.
    fn push_out(&mut self, world: &dyn BlockSource, x: f64, y: f64, z: f64, rng: &mut JavaRandom) {
        let (bx, by, bz) = (floor(x), floor(y), floor(z));
        let solid = |dx: i32, dy: i32, dz: i32| OPAQUE_CUBE[world.block_at(bx + dx, by + dy, bz + dz) as usize];
        if !solid(0, 0, 0) {
            return;
        }
        let (fx, fy, fz) = (x - bx as f64, y - by as f64, z - bz as f64);
        let mut best = 9999.0;
        let mut dir = -1i32;
        for (i, (free, dist)) in [
            (!solid(-1, 0, 0), fx),
            (!solid(1, 0, 0), 1.0 - fx),
            (!solid(0, -1, 0), fy),
            (!solid(0, 1, 0), 1.0 - fy),
            (!solid(0, 0, -1), fz),
            (!solid(0, 0, 1), 1.0 - fz),
        ]
        .into_iter()
        .enumerate()
        {
            if free && dist < best {
                best = dist;
                dir = i as i32;
            }
        }
        let push = (rng.next_float() * 0.2f32 + 0.1f32) as f64;
        match dir {
            0 => self.body.vx = -push,
            1 => self.body.vx = push,
            2 => self.body.vy = -push,
            3 => self.body.vy = push,
            4 => self.body.vz = -push,
            5 => self.body.vz = push,
            _ => {}
        }
    }

    /// `ih.a()`: um tique. Devolve `false` quando o item some (idade, vazio).
    fn tick(&mut self, world: &dyn BlockSource, rng: &mut JavaRandom) -> bool {
        if self.pickup_delay > 0 {
            self.pickup_delay -= 1;
        }
        self.prev = [self.body.x, self.body.y, self.body.z];
        self.body.vy -= 0.04f32 as f64;
        let (bx, by, bz) = (floor(self.body.x), floor(self.body.y), floor(self.body.z));
        if LAVA.contains(&world.block_at(bx, by, bz)) {
            // a lava joga o item para cima, de lado (e o original faz "fizz")
            self.body.vy = 0.2f32 as f64;
            self.body.vx = ((rng.next_float() - rng.next_float()) * 0.2f32) as f64;
            self.body.vz = ((rng.next_float() - rng.next_float()) * 0.2f32) as f64;
        }
        let (x, z) = (self.body.x, self.body.z);
        let mid = (self.body.bb.min_y + self.body.bb.max_y) / 2.0;
        self.push_out(world, x, mid, z, rng);
        let (vx, vy, vz) = (self.body.vx, self.body.vy, self.body.vz);
        self.body.move_entity(world, vx, vy, vz);
        let mut friction = 0.98f32;
        if self.body.on_ground {
            friction = 0.58800006f32;
            let below = world.block_at(floor(self.body.x), floor(self.body.bb.min_y) - 1, floor(self.body.z));
            if below > 0 {
                friction = SLIPPERINESS[below as usize] * 0.98f32;
            }
        }
        self.body.vx *= friction as f64;
        self.body.vy *= 0.98f32 as f64;
        self.body.vz *= friction as f64;
        if self.body.on_ground {
            self.body.vy *= -0.5;
        }
        self.age += 1;
        self.age < LIFETIME && self.body.y > -64.0
    }
}

#[derive(Default)]
pub struct Dropped {
    items: Vec<ItemEntity>,
}

impl Dropped {
    /// `yy.a(ry, x, y, z, dk)`: nasce a um ponto sorteado dentro do bloco, com espera de 10 tiques para ser recolhido.
    /// `vi.a(dk, true)`: sai dos olhos para um lado qualquer, com 0,2 para cima (os itens de quem morreu).
    pub fn scatter(&mut self, eye: [f64; 3], stack: ItemStack, rng: &mut JavaRandom) {
        let mut item = ItemEntity::new(eye[0], eye[1] - 0.3f32 as f64, eye[2], stack, rng);
        item.pickup_delay = 40;
        let speed = rng.next_float() * 0.5f32;
        let angle = rng.next_float() * std::f32::consts::PI * 2.0f32;
        item.body.vx = (-crate::terrain::sin(angle) * speed) as f64;
        item.body.vz = (crate::terrain::cos(angle) * speed) as f64;
        item.body.vy = 0.2f32 as f64;
        self.items.push(item);
    }

    /// `vi.a(dk, false)`: o item sai dos olhos do jogador, 0,3 de velocidade para onde ele olha (mais um pouco de ruído).
    pub fn throw(&mut self, eye: [f64; 3], yaw: f32, pitch: f32, stack: ItemStack, rng: &mut JavaRandom) {
        let rad = std::f32::consts::PI / 180.0f32;
        let mut item = ItemEntity::new(eye[0], eye[1] - 0.3f32 as f64, eye[2], stack, rng);
        item.pickup_delay = 40;
        let speed = 0.3f32;
        let (sy, cy) = (crate::terrain::sin(yaw / 180.0f32 * std::f32::consts::PI), crate::terrain::cos(yaw / 180.0f32 * std::f32::consts::PI));
        let (sp, cp) = (crate::terrain::sin(pitch / 180.0f32 * std::f32::consts::PI), crate::terrain::cos(pitch / 180.0f32 * std::f32::consts::PI));
        let _ = rad;
        item.body.vx = (-sy * cp * speed) as f64;
        item.body.vz = (cy * cp * speed) as f64;
        item.body.vy = (-sp * speed + 0.1f32) as f64;
        let angle = rng.next_float() * std::f32::consts::PI * 2.0f32;
        let noise = 0.02f32 * rng.next_float();
        item.body.vx += (angle as f64).cos() * noise as f64;
        item.body.vy += ((rng.next_float() - rng.next_float()) * 0.1f32) as f64;
        item.body.vz += (angle as f64).sin() * noise as f64;
        self.items.push(item);
    }

    /// `ih.<init>` com a velocidade trocada depois (o peixe da vara, `ael.g()`).
    pub fn launch(&mut self, pos: [f64; 3], vel: [f64; 3], stack: ItemStack, rng: &mut JavaRandom) {
        let mut item = ItemEntity::new(pos[0], pos[1], pos[2], stack, rng);
        item.body.vx = vel[0];
        item.body.vy = vel[1];
        item.body.vz = vel[2];
        self.items.push(item);
    }

    pub fn spawn(&mut self, cell: [i32; 3], stack: ItemStack, rng: &mut JavaRandom) {
        let spread = 0.7f32;
        let mut off = |_: usize| rng.next_float() as f64 * spread as f64 + ((1.0f32 - spread) * 0.5f32) as f64;
        let (ox, oy, oz) = (off(0), off(1), off(2));
        let item = ItemEntity::new(cell[0] as f64 + ox, cell[1] as f64 + oy, cell[2] as f64 + oz, stack, rng);
        self.items.push(item);
    }

    pub fn tick(&mut self, world: &dyn BlockSource, rng: &mut JavaRandom) {
        self.items.retain_mut(|item| {
            // item em chunk descarregado fica parado, em vez de cair pelo vazio
            if !world.column_loaded(floor(item.body.x), floor(item.body.z)) {
                return true;
            }
            item.tick(world, rng)
        });
        // `ih.a(ih)`: itens iguais a menos de meio bloco se juntam numa pilha (se cabe)
        let n = self.items.len();
        for i in 0..n {
            for j in (i + 1)..n {
                let (a, b) = (&self.items[i], &self.items[j]);
                if a.stack.count <= 0 || b.stack.count <= 0 || a.stack.id != b.stack.id || a.stack.damage != b.stack.damage {
                    continue;
                }
                if !a.body.bb.grow(0.5, 0.0, 0.5).intersects(&b.body.bb) {
                    continue;
                }
                let sum = a.stack.count + b.stack.count;
                if sum > crate::items::Items.max_stack(a.stack.id) {
                    continue;
                }
                let delay = a.pickup_delay.max(b.pickup_delay);
                let age = a.age.min(b.age);
                let moved = self.items[j].stack.count;
                self.items[j].stack.count = 0;
                self.items[i].stack.count += moved;
                self.items[i].pickup_delay = delay;
                self.items[i].age = age;
            }
        }
        self.items.retain(|i| i.stack.count > 0);
    }

    /// `vi.a()`: a caixa do jogador crescida em (1, 0, 1) recolhe os itens que toca, se a espera acabou e cabe no inventário.
    pub fn collect(&mut self, player_box: [f64; 6], inventory: &mut Inventory, rules: &dyn ItemRules) -> usize {
        let mut taken = 0;
        let zone = Aabb::new(player_box[0], player_box[1], player_box[2], player_box[3], player_box[4], player_box[5]).grow(1.0, 0.0, 1.0);
        self.items.retain_mut(|item| {
            if item.pickup_delay == 0 && zone.intersects(&item.body.bb) {
                if inventory.add(&mut item.stack, rules) {
                    taken += 1;
                }
                return item.stack.count > 0;
            }
            true
        });
        taken
    }

    pub fn views(&self) -> Vec<DroppedView> {
        self.items
            .iter()
            .map(|i| DroppedView { pos: [i.body.x, i.body.y, i.body.z], prev: i.prev, stack: i.stack, age: i.age, spin: i.spin })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Floor;
    impl BlockSource for Floor {
        fn block_at(&self, _x: i32, y: i32, _z: i32) -> u8 {
            if y < 64 { 1 } else { 0 }
        }
        fn meta_at(&self, _x: i32, _y: i32, _z: i32) -> u8 {
            0
        }
        fn column_loaded(&self, _x: i32, _z: i32) -> bool {
            true
        }
    }

    struct Rules;
    impl ItemRules for Rules {
        fn max_stack(&self, _id: u16) -> i32 {
            64
        }
        fn has_subtypes(&self, _id: u16) -> bool {
            false
        }
    }

    #[test]
    fn dropped_item_falls_rests_on_the_floor_and_is_picked_up_after_the_delay() {
        let mut rng = JavaRandom::new(3);
        let mut d = Dropped::default();
        d.spawn([0, 70, 0], ItemStack::new(3, 1, 0), &mut rng);
        let mut inv = Inventory::default();
        let near = [-0.3, 64.0, -0.3, 0.3, 65.8, 0.3];
        // dentro dos 10 tiques de espera nada é recolhido
        d.collect([-100.0, 64.0, -100.0, -99.0, 66.0, -99.0], &mut inv, &Rules);
        for _ in 0..200 {
            d.tick(&Floor, &mut rng);
        }
        let v = d.views();
        assert_eq!(v.len(), 1);
        assert!((v[0].pos[1] - (64.0 + 0.125)).abs() < 0.02, "y = {}", v[0].pos[1]);
        let item_box = [v[0].pos[0] - 0.1, 64.0, v[0].pos[2] - 0.1, v[0].pos[0] + 0.1, 64.3, v[0].pos[2] + 0.1];
        d.collect(item_box, &mut inv, &Rules);
        let _ = near;
        assert!(d.views().is_empty());
        assert_eq!(inv.slots[0], Some(ItemStack::new(3, 1, 0)));
    }
}
