//! Som do jogo (`ahm`, o SoundManager do 1.0): efeitos por nome com variantes sorteadas ("step.grass" = grass1..grass4), tom e volume,
//! e a música de fundo (`music/` e `newmusic/`) com intervalos de 12.000 a 24.000 tiques. Os arquivos .ogg são do próprio jogador
//! (baixados pelo `tools/assets.ps1` do índice oficial de recursos); sem eles o jogo fica mudo. No Android ainda não há saída de áudio.
use std::{
    collections::HashMap,
    fs,
    path::{Path, PathBuf},
};

use mcr_core::jrandom::JavaRandom;

/// Onde estão os recursos de som: `MCRUST_ASSETS` (a pasta de assets do launcher, com `indexes/` e `objects/`, ou uma pasta com `sound/`
/// e `newsound/`), `.local/assets` (desenvolvimento) ou `mcrust-data/resources`.
fn assets_dir() -> Option<PathBuf> {
    let candidates: Vec<PathBuf> = std::env::var("MCRUST_ASSETS")
        .ok()
        .filter(|v| !v.is_empty())
        .map(PathBuf::from)
        .into_iter()
        .chain([PathBuf::from(".local/assets"), PathBuf::from("mcrust-data/resources")])
        .collect();
    candidates.into_iter().find(|p| p.join("newsound").is_dir() || p.join("sound").is_dir() || p.join("indexes").is_dir())
}

/// Lê um índice de recursos do launcher (`indexes/<id>.json`): nome lógico → arquivo em `objects/<2 primeiros do hash>/<hash>`.
fn read_index(dir: &Path) -> Vec<(String, PathBuf)> {
    let ids: Vec<String> = std::env::var("MCRUST_ASSET_INDEX").ok().filter(|v| !v.is_empty()).into_iter().chain(["pre-1.6".to_string(), "legacy".to_string()]).collect();
    for id in ids {
        let Ok(text) = fs::read_to_string(dir.join("indexes").join(format!("{id}.json"))) else { continue };
        let Ok(json) = serde_json::from_str::<serde_json::Value>(&text) else { continue };
        let Some(objects) = json.get("objects").and_then(|o| o.as_object()) else { continue };
        let mut out = Vec::new();
        for (name, v) in objects {
            if let Some(hash) = v.get("hash").and_then(|h| h.as_str()) {
                if hash.len() > 2 {
                    out.push((name.clone(), dir.join("objects").join(&hash[..2]).join(hash)));
                }
            }
        }
        if !out.is_empty() {
            return out;
        }
    }
    Vec::new()
}

/// `age.a`/`cf.a`: o nome do grupo de um arquivo: "newsound/step/grass1.ogg" → "step.grass".
pub fn group_name(relative: &str) -> Option<String> {
    let rel = relative.strip_prefix("newsound/").or_else(|| relative.strip_prefix("sound/"))?;
    let stem = rel.strip_suffix(".ogg")?;
    Some(stem.replace('/', ".").trim_end_matches(|c: char| c.is_ascii_digit()).to_string())
}

mod backend {
    use std::{collections::HashMap, io::Cursor, path::PathBuf, sync::Arc};

    use rodio::{Decoder, OutputStream, OutputStreamHandle, Sink};

    pub struct Backend {
        _stream: OutputStream,
        handle: OutputStreamHandle,
        cache: HashMap<PathBuf, Arc<[u8]>>,
        music: Option<Sink>,
        record: Option<Sink>,
    }

    impl Backend {
        pub fn new() -> Option<Self> {
            let (stream, handle) = OutputStream::try_default().ok()?;
            Some(Self { _stream: stream, handle, cache: HashMap::new(), music: None, record: None })
        }

        fn source(&mut self, path: &PathBuf) -> Option<Decoder<Cursor<Arc<[u8]>>>> {
            let bytes = match self.cache.get(path) {
                Some(b) => b.clone(),
                None => {
                    let b: Arc<[u8]> = std::fs::read(path).ok()?.into();
                    self.cache.insert(path.clone(), b.clone());
                    b
                }
            };
            Decoder::new(Cursor::new(bytes)).ok()
        }

        /// Toca um efeito e o solta (ele termina sozinho).
        pub fn play(&mut self, path: &PathBuf, volume: f32, pitch: f32) {
            let Some(src) = self.source(path) else { return };
            let Ok(sink) = Sink::try_new(&self.handle) else { return };
            sink.set_volume(volume);
            sink.set_speed(pitch.clamp(0.25, 4.0));
            sink.append(src);
            sink.detach();
        }

        pub fn music_playing(&self) -> bool {
            self.music.as_ref().is_some_and(|s| !s.empty())
        }

        pub fn play_music(&mut self, path: &PathBuf, volume: f32) {
            let Some(src) = self.source(path) else { return };
            let Ok(sink) = Sink::try_new(&self.handle) else { return };
            sink.set_volume(volume);
            sink.append(src);
            self.music = Some(sink);
        }

        /// O disco do jukebox (`streaming/<nome>.ogg`): toca por inteiro e para a música de fundo enquanto dura.
        pub fn play_record(&mut self, path: &PathBuf, volume: f32) {
            self.stop_record();
            let Some(src) = self.source(path) else { return };
            let Ok(sink) = Sink::try_new(&self.handle) else { return };
            sink.set_volume(volume);
            sink.append(src);
            self.record = Some(sink);
        }

        pub fn stop_record(&mut self) {
            if let Some(s) = self.record.take() {
                s.stop();
            }
        }

        pub fn record_playing(&self) -> bool {
            self.record.as_ref().is_some_and(|s| !s.empty())
        }

        pub fn set_music_volume(&mut self, volume: f32) {
            if let Some(s) = &self.music {
                if volume == 0.0 {
                    s.stop();
                } else {
                    s.set_volume(volume);
                }
            }
        }
    }
}

pub struct Audio {
    backend: Option<backend::Backend>,
    groups: HashMap<String, Vec<PathBuf>>,
    music: Vec<PathBuf>,
    /// Os discos de música: `streaming/13.ogg` → `13`.
    records: HashMap<String, PathBuf>,
    rng: JavaRandom,
    /// tiques até a próxima música (`ahm.i`)
    music_delay: i32,
    listener: [f64; 3],
}

fn scan(dir: &Path, base: &Path, out: &mut Vec<(String, PathBuf)>) {
    let Ok(entries) = fs::read_dir(dir) else { return };
    for e in entries.flatten() {
        let p = e.path();
        if p.is_dir() {
            scan(&p, base, out);
        } else if let Ok(rel) = p.strip_prefix(base) {
            out.push((rel.to_string_lossy().replace('\\', "/"), p.clone()));
        }
    }
}

impl Audio {
    pub fn new() -> Self {
        let seed = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos() as i64).unwrap_or(1);
        let mut rng = JavaRandom::new(seed);
        let mut groups: HashMap<String, Vec<PathBuf>> = HashMap::new();
        let mut music = Vec::new();
        let mut records: HashMap<String, PathBuf> = HashMap::new();
        let mut backend = None;
        if let Some(dir) = assets_dir() {
            let mut files = read_index(&dir);
            if files.is_empty() {
                scan(&dir, &dir, &mut files);
            }
            for (rel, path) in files {
                if let Some(name) = rel.strip_prefix("streaming/").and_then(|r| r.strip_suffix(".ogg")) {
                    records.insert(name.to_string(), path);
                } else if rel.starts_with("music/") || rel.starts_with("newmusic/") {
                    music.push(path);
                } else if let Some(name) = group_name(&rel) {
                    groups.entry(name).or_default().push(path);
                }
            }
            for v in groups.values_mut() {
                v.sort();
            }
            music.sort();
            backend = backend::Backend::new();
            log::info!("áudio: {} sons, {} músicas ({})", groups.len(), music.len(), if backend.is_some() { "saída ok" } else { "sem saída de áudio" });
        } else {
            log::warn!("áudio: recursos de som não encontrados (rode tools/assets.ps1): jogo mudo");
        }
        let music_delay = rng.next_int_bound(12000);
        Self { backend, groups, music, records, rng, music_delay, listener: [0.0; 3] }
    }

    pub fn set_listener(&mut self, pos: [f64; 3]) {
        self.listener = pos;
    }

    /// `ahm.b(nome, x, y, z, volume, tom)`: som no mundo; some com a distância (até 16 blocos, mais se o volume passa de 1).
    pub fn play(&mut self, name: &str, volume: f32, pitch: f32, at: Option<[f64; 3]>, sound_option: f32) {
        if sound_option <= 0.0 || volume <= 0.0 {
            return;
        }
        let Some(files) = self.groups.get(name) else { return };
        if files.is_empty() {
            return;
        }
        let path = files[self.rng.next_int_bound(files.len() as i32) as usize].clone();
        let mut gain = volume.min(1.0) * sound_option;
        if let Some(p) = at {
            let d = ((p[0] - self.listener[0]).powi(2) + (p[1] - self.listener[1]).powi(2) + (p[2] - self.listener[2]).powi(2)).sqrt() as f32;
            let reach = 16.0 * volume.max(1.0);
            if d >= reach {
                return;
            }
            gain *= 1.0 - d / reach;
        }
        if let Some(b) = self.backend.as_mut() {
            b.play(&path, gain, pitch);
        }
    }

    /// `ahm.a(nome, volume, tom)`: som de interface (sem posição), a um quarto do volume.
    pub fn play_ui(&mut self, name: &str, volume: f32, pitch: f32, sound_option: f32) {
        self.play(name, volume.min(1.0) * 0.25, pitch, None, sound_option);
    }

    /// `ahm.c()`: um tique da música: espera, sorteia uma faixa e toca quando nada está tocando.
    pub fn tick_music(&mut self, music_option: f32) {
        let Some(b) = self.backend.as_mut() else { return };
        if music_option == 0.0 || b.music_playing() || b.record_playing() {
            return;
        }
        if self.music_delay > 0 {
            self.music_delay -= 1;
            return;
        }
        if self.music.is_empty() {
            return;
        }
        let path = self.music[self.rng.next_int_bound(self.music.len() as i32) as usize].clone();
        self.music_delay = self.rng.next_int_bound(12000) + 12000;
        b.play_music(&path, music_option);
    }

    /// `ry.a(nome, x, y, z)`: toca o disco `name` ("13", "cat"...) ou, com `None`, para o que estiver tocando. Devolve se o arquivo existe.
    pub fn play_record(&mut self, name: Option<&str>, volume: f32) -> bool {
        let Some(b) = self.backend.as_mut() else { return false };
        match name {
            Some(n) => match self.records.get(n) {
                Some(path) => {
                    b.play_record(path, volume);
                    true
                }
                None => false,
            },
            None => {
                b.stop_record();
                true
            }
        }
    }

    pub fn set_music_volume(&mut self, volume: f32) {
        if let Some(b) = self.backend.as_mut() {
            b.set_music_volume(volume);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn file_names_become_sound_groups_like_the_original() {
        assert_eq!(group_name("newsound/step/grass1.ogg").as_deref(), Some("step.grass"));
        assert_eq!(group_name("newsound/random/click.ogg").as_deref(), Some("random.click"));
        assert_eq!(group_name("sound/step/stone4.ogg").as_deref(), Some("step.stone"));
        assert_eq!(group_name("newsound/damage/hurtflesh2.ogg").as_deref(), Some("damage.hurtflesh"));
        assert_eq!(group_name("music/calm1.ogg"), None);
    }
}
