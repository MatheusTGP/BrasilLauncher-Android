//! O localizador de caminhos `rw` (A* sobre uma grade de blocos): anda para os quatro lados, sobe um degrau pulando, cai até 3 blocos,
//! desvia de água e lava (`mo` é o ponto, `zs` a fila de prioridade e `dw` o caminho).
use std::collections::{BinaryHeap, HashMap};

use crate::{
    block_data::{MATERIAL_D, MATERIAL_ID},
    physics::BlockSource,
};

const WATER: u8 = 6;
const LAVA: u8 = 7;

/// `rw.a(ia, x, y, z, mo)`: 1 livre, 0 bloqueado, -1 água, -2 lava, para a caixa `size` com o canto em (x, y, z).
fn passable(world: &dyn BlockSource, x: i32, y: i32, z: i32, size: [i32; 3]) -> i32 {
    for xx in x..x + size[0] {
        for yy in y..y + size[1] {
            for zz in z..z + size[2] {
                let id = world.block_at(xx, yy, zz);
                if id == 0 {
                    continue;
                }
                if id == 64 || id == 71 {
                    // portas: livres só se abertas (`uc.g`: o bit 4 do metadado)
                    if world.meta_at(xx, yy, zz) & 4 == 0 {
                        return 0;
                    }
                    continue;
                }
                if MATERIAL_D[id as usize] {
                    return 0;
                }
                let m = MATERIAL_ID[id as usize];
                if m == WATER {
                    return -1;
                }
                if m == LAVA {
                    return -2;
                }
            }
        }
    }
    1
}

fn step(world: &dyn BlockSource, x: i32, mut y: i32, z: i32, size: [i32; 3], up: i32) -> Option<[i32; 3]> {
    let mut node = (passable(world, x, y, z, size) == 1).then_some([x, y, z]);
    if node.is_none() && up > 0 && passable(world, x, y + up, z, size) == 1 {
        y += up;
        node = Some([x, y, z]);
    }
    if node.is_some() {
        let mut fall = 0;
        let mut r;
        while y > 0 {
            r = passable(world, x, y - 1, z, size);
            if r != 1 {
                if r == -2 {
                    return None;
                }
                break;
            }
            fall += 1;
            if fall >= 4 {
                return None;
            }
            y -= 1;
            if y > 0 {
                node = Some([x, y, z]);
            }
        }
    }
    node
}

fn dist(a: [i32; 3], b: [i32; 3]) -> f32 {
    let (dx, dy, dz) = ((b[0] - a[0]) as f32, (b[1] - a[1]) as f32, (b[2] - a[2]) as f32);
    (dx * dx + dy * dy + dz * dz).sqrt()
}

#[derive(PartialEq)]
struct Open {
    total: f32,
    seq: u32,
    node: [i32; 3],
}

impl Eq for Open {}

impl Ord for Open {
    fn cmp(&self, o: &Self) -> std::cmp::Ordering {
        // menor custo primeiro (o heap é de máximo)
        o.total.partial_cmp(&self.total).unwrap_or(std::cmp::Ordering::Equal).then(o.seq.cmp(&self.seq))
    }
}

impl PartialOrd for Open {
    fn partial_cmp(&self, o: &Self) -> Option<std::cmp::Ordering> {
        Some(self.cmp(o))
    }
}

/// `rw.a(ia, x, y, z, float)`: o caminho do canto `from` (célula) até o ponto `to`, para uma criatura de `width`×`height`, sem sair de
/// `max_dist` blocos do destino. Devolve os pontos (células) do início ao fim, ou `None` se não há.
pub fn find(world: &dyn BlockSource, from: [i32; 3], width: f32, height: f32, to: [f64; 3], max_dist: f32) -> Option<Vec<[i32; 3]>> {
    let size = [(width + 1.0).floor() as i32, (height + 1.0).floor() as i32, (width + 1.0).floor() as i32];
    let target = [(to[0] - width as f64 / 2.0).floor() as i32, to[1].floor() as i32, (to[2] - width as f64 / 2.0).floor() as i32];
    let mut g: HashMap<[i32; 3], f32> = HashMap::new();
    let mut prev: HashMap<[i32; 3], [i32; 3]> = HashMap::new();
    let mut closed: std::collections::HashSet<[i32; 3]> = std::collections::HashSet::new();
    let mut open = BinaryHeap::new();
    let mut seq = 0u32;
    g.insert(from, 0.0);
    open.push(Open { total: dist(from, target), seq, node: from });
    let mut best = from;
    let mut expanded = 0;
    while let Some(Open { node, .. }) = open.pop() {
        if closed.contains(&node) {
            continue;
        }
        if node == target {
            return Some(rebuild(&prev, from, target));
        }
        if dist(node, target) < dist(best, target) {
            best = node;
        }
        closed.insert(node);
        expanded += 1;
        if expanded > 800 {
            break;
        }
        let up = if passable(world, node[0], node[1] + 1, node[2], size) == 1 { 1 } else { 0 };
        for (dx, dz) in [(0, 1), (-1, 0), (1, 0), (0, -1)] {
            let Some(n) = step(world, node[0] + dx, node[1], node[2] + dz, size, up) else { continue };
            if closed.contains(&n) || dist(n, target) >= max_dist {
                continue;
            }
            let cost = g[&node] + dist(node, n);
            if g.get(&n).is_none_or(|old| cost < *old) {
                g.insert(n, cost);
                prev.insert(n, node);
                seq += 1;
                open.push(Open { total: cost + dist(n, target), seq, node: n });
            }
        }
    }
    (best != from).then(|| rebuild(&prev, from, best))
}

fn rebuild(prev: &HashMap<[i32; 3], [i32; 3]>, from: [i32; 3], end: [i32; 3]) -> Vec<[i32; 3]> {
    let mut path = vec![end];
    let mut cur = end;
    while cur != from {
        let Some(p) = prev.get(&cur) else { break };
        cur = *p;
        path.push(cur);
    }
    path.reverse();
    path
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Chão em y = 60 e uma parede de 5 blocos de comprimento em x = 5.
    struct Wall;

    impl BlockSource for Wall {
        fn block_at(&self, x: i32, y: i32, z: i32) -> u8 {
            if y <= 60 || (x == 5 && (-2..=2).contains(&z) && y <= 63) { 1 } else { 0 }
        }
        fn meta_at(&self, _: i32, _: i32, _: i32) -> u8 {
            0
        }
        fn column_loaded(&self, _: i32, _: i32) -> bool {
            true
        }
    }

    #[test]
    fn a_path_goes_around_a_wall() {
        let path = find(&Wall, [0, 61, 0], 0.6, 1.8, [10.5, 61.0, 0.5], 32.0).expect("há caminho");
        assert_eq!(*path.last().unwrap(), [10, 61, 0]);
        assert!(path.iter().any(|p| p[2].abs() >= 3), "devia contornar a parede: {path:?}");
        assert!(path.iter().all(|p| !(p[0] == 5 && p[2].abs() <= 2)));
    }
}
