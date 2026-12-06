//! Trabalho pesado fora da thread do jogo: gerar chunks e montar as malhas. A thread principal só pede (barato) e recolhe o resultado
//! pronto; assim andar para terreno novo e mexer em blocos não trava os quadros, que era o que mais pesava no celular.
use std::{
    collections::{HashMap, HashSet, VecDeque},
    sync::{
        mpsc::{channel, Receiver, Sender},
        Arc, Mutex,
    },
    thread,
};

use mcr_core::{
    assets::Atlas,
    block::BlockRegistry,
    chunk::Chunk,
    mesh::{mesh_chunk, ChunkMesh},
    version::ChunkGenerator,
    world::World,
};

/// Quantas threads de malha: uma a menos que os núcleos, entre 1 e 3.
fn mesh_threads() -> usize {
    thread::available_parallelism().map_or(2, |n| n.get().saturating_sub(1)).clamp(1, 3)
}

struct MeshJob {
    key: (i32, i32),
    version: u64,
    snapshot: World,
}

struct MeshDone {
    key: (i32, i32),
    version: u64,
    mesh: ChunkMesh,
}

/// As malhas dos chunks: pede com [`MeshPool::request`] e recolhe com [`MeshPool::take`].
pub struct MeshPool {
    jobs: Sender<MeshJob>,
    done: Receiver<MeshDone>,
    /// A versão de cada chunk em andamento: o resultado só vale se o chunk não mudou desde o pedido.
    inflight: HashMap<(i32, i32), u64>,
    ready: VecDeque<MeshDone>,
}

impl MeshPool {
    pub fn new(registry: BlockRegistry, atlas: Atlas, smooth: bool) -> Self {
        let (jobs, rx) = channel::<MeshJob>();
        let (tx, done) = channel::<MeshDone>();
        let rx = Arc::new(Mutex::new(rx));
        let shared = Arc::new((registry, atlas));
        for _ in 0..mesh_threads() {
            let (rx, tx, shared) = (rx.clone(), tx.clone(), shared.clone());
            thread::Builder::new()
                .name("malha".into())
                .spawn(move || loop {
                    let job = { rx.lock().unwrap().recv() };
                    let Ok(job) = job else { break };
                    let mesh = mesh_chunk(&job.snapshot, job.key.0, job.key.1, &shared.0, &shared.1, smooth);
                    if tx.send(MeshDone { key: job.key, version: job.version, mesh }).is_err() {
                        break;
                    }
                })
                .ok();
        }
        Self { jobs, done, inflight: HashMap::new(), ready: VecDeque::new() }
    }

    /// Há um pedido deste chunk nesta versão em andamento.
    pub fn busy(&self, key: (i32, i32), version: u64) -> bool {
        self.inflight.get(&key) == Some(&version)
    }

    pub fn inflight(&self) -> usize {
        self.inflight.len()
    }

    pub fn request(&mut self, key: (i32, i32), version: u64, world: &World) {
        self.inflight.insert(key, version);
        let _ = self.jobs.send(MeshJob { key, version, snapshot: world.snapshot(key.0, key.1) });
    }

    /// Até `max` malhas prontas e ainda válidas (`current(key)` é a versão atual do chunk).
    pub fn take(&mut self, max: usize, current: &dyn Fn((i32, i32)) -> u64) -> Vec<((i32, i32), ChunkMesh)> {
        while let Ok(d) = self.done.try_recv() {
            self.ready.push_back(d);
        }
        let mut out = Vec::new();
        while out.len() < max {
            let Some(d) = self.ready.pop_front() else { break };
            if self.inflight.get(&d.key) == Some(&d.version) {
                self.inflight.remove(&d.key);
            }
            if d.version == current(d.key) {
                out.push((d.key, d.mesh));
            }
        }
        out
    }
}

/// A geração de chunks numa thread só (o gerador da versão é um mundo único atrás de um cadeado).
pub struct GenPool {
    jobs: Sender<(i32, i32)>,
    done: Receiver<(i32, i32, Chunk, Option<Vec<u8>>)>,
    pending: HashSet<(i32, i32)>,
}

impl GenPool {
    pub fn new(generator: Arc<dyn ChunkGenerator>) -> Self {
        let (jobs, rx) = channel::<(i32, i32)>();
        let (tx, done) = channel::<(i32, i32, Chunk, Option<Vec<u8>>)>();
        thread::Builder::new()
            .name("gerador".into())
            .spawn(move || {
                while let Ok((cx, cz)) = rx.recv() {
                    let chunk = generator.generate(cx, cz);
                    let climate = generator.climate(cx, cz);
                    if tx.send((cx, cz, chunk, climate)).is_err() {
                        break;
                    }
                }
            })
            .ok();
        Self { jobs, done, pending: HashSet::new() }
    }

    pub fn pending(&self) -> usize {
        self.pending.len()
    }

    pub fn request(&mut self, cx: i32, cz: i32) {
        if self.pending.insert((cx, cz)) {
            let _ = self.jobs.send((cx, cz));
        }
    }

    pub fn is_pending(&self, cx: i32, cz: i32) -> bool {
        self.pending.contains(&(cx, cz))
    }

    /// Os chunks que terminaram de ser gerados.
    pub fn take(&mut self) -> Vec<(i32, i32, Chunk, Option<Vec<u8>>)> {
        let mut out = Vec::new();
        while let Ok((cx, cz, chunk, climate)) = self.done.try_recv() {
            self.pending.remove(&(cx, cz));
            out.push((cx, cz, chunk, climate));
        }
        out
    }
}
