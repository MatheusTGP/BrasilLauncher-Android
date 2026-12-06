//! Os mundos salvos: uma pasta por mundo em `<dados>/saves/<pasta>/` com `info.txt` (nome, semente, modo de jogo, estruturas, última
//! vez jogado), `level.dat` (o jogador, veja `save.rs`) e `chunks/`. Faz o papel de `tq` (SaveFormat) e `rr` (SaveFormatComparator)
//! do original, sem o formato de região.
use std::{fs, path::PathBuf};

use crate::save::Save;

#[derive(Clone, Debug, PartialEq)]
pub struct WorldInfo {
    /// O nome da pasta (`rr.a()`).
    pub folder: String,
    /// O nome mostrado (`rr.b()`).
    pub name: String,
    pub seed: i64,
    /// 0 sobrevivência, 1 criativo, 2 hardcore.
    pub mode: u8,
    /// "Generate Structures" (`yw.c`).
    pub features: bool,
    /// Segundos desde 1970 da última vez que foi aberto.
    pub played: u64,
}

pub const MODE_SURVIVAL: u8 = 0;
pub const MODE_CREATIVE: u8 = 1;
pub const MODE_HARDCORE: u8 = 2;

pub fn root() -> PathBuf {
    Save::base().join("saves")
}

pub fn dir_of(folder: &str) -> PathBuf {
    root().join(folder)
}

fn now() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs())
}

/// Caracteres que o original troca por `_` nos nomes de pasta (`age.b`).
const ILLEGAL: [char; 10] = ['/', '\n', '\r', '\t', '\0', '`', '?', '*', '\\', '<'];

/// `xh.e()`: a pasta de um mundo novo: o nome com os caracteres proibidos trocados por `_`, "World" se ficar vazio, e um `-` a mais
/// enquanto a pasta já existir.
pub fn folder_name(name: &str) -> String {
    let mut f: String = name.trim().chars().map(|c| if ILLEGAL.contains(&c) || matches!(c, '>' | '|' | '"' | ':') { '_' } else { c }).collect();
    if f.trim().is_empty() {
        f = "World".into();
    }
    while dir_of(&f).exists() {
        f.push('-');
    }
    f
}

/// `xh.a(...)`: o texto da semente vira um número: vazio ou zero sorteia, um número vale ele mesmo, outro texto vale o `hashCode` do Java.
pub fn seed_from_text(text: &str, random: i64) -> i64 {
    let t = text.trim();
    if t.is_empty() {
        return random;
    }
    match t.parse::<i64>() {
        Ok(0) => random,
        Ok(n) => n,
        Err(_) => t.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32)) as i64,
    }
}

fn write_info(info: &WorldInfo) {
    let dir = dir_of(&info.folder);
    let _ = fs::create_dir_all(&dir);
    let text = format!("name {}\nseed {}\nmode {}\nfeatures {}\nplayed {}\n", info.name.replace('\n', " "), info.seed, info.mode, info.features as u8, info.played);
    let tmp = dir.join("info.tmp");
    if fs::write(&tmp, text).is_ok() {
        let _ = fs::rename(&tmp, dir.join("info.txt"));
    }
}

fn read_info(folder: &str) -> Option<WorldInfo> {
    let text = fs::read_to_string(dir_of(folder).join("info.txt")).ok()?;
    let mut info = WorldInfo { folder: folder.to_string(), name: folder.to_string(), seed: 0, mode: MODE_SURVIVAL, features: true, played: 0 };
    for l in text.lines() {
        let Some((k, v)) = l.split_once(' ') else { continue };
        match k {
            "name" => info.name = v.to_string(),
            "seed" => info.seed = v.trim().parse().ok()?,
            "mode" => info.mode = v.trim().parse().unwrap_or(0).min(2),
            "features" => info.features = v.trim() != "0",
            "played" => info.played = v.trim().parse().unwrap_or(0),
            _ => {}
        }
    }
    Some(info)
}

/// O mundo salvo pela versão anterior (`<dados>/world`) vira o mundo "World" da lista.
fn migrate_legacy(default_seed: i64) {
    let old = Save::base().join("world");
    if !old.join("level.dat").exists() || dir_of("World").exists() {
        return;
    }
    let seed = Save::load(&old).map_or(default_seed, |s| s.seed);
    let _ = fs::create_dir_all(root());
    if fs::rename(&old, dir_of("World")).is_ok() {
        write_info(&WorldInfo { folder: "World".into(), name: "World".into(), seed, mode: MODE_SURVIVAL, features: true, played: now() });
    }
}

/// `tq.b()`: os mundos salvos, o jogado por último primeiro.
pub fn list(default_seed: i64) -> Vec<WorldInfo> {
    migrate_legacy(default_seed);
    let mut out = Vec::new();
    if let Ok(rd) = fs::read_dir(root()) {
        for e in rd.flatten() {
            if e.path().is_dir() {
                if let Some(info) = read_info(&e.file_name().to_string_lossy()) {
                    out.push(info);
                }
            }
        }
    }
    out.sort_by(|a, b| b.played.cmp(&a.played).then_with(|| a.folder.cmp(&b.folder)));
    out
}

/// Cria o mundo (a pasta e o `info.txt`).
pub fn create(name: &str, seed: i64, mode: u8, features: bool) -> WorldInfo {
    let name = if name.trim().is_empty() { "New World".to_string() } else { name.trim().to_string() };
    let info = WorldInfo { folder: folder_name(&name), name, seed, mode, features, played: now() };
    write_info(&info);
    info
}

/// Marca o mundo como jogado agora.
pub fn touch(folder: &str) {
    if let Some(mut info) = read_info(folder) {
        info.played = now();
        write_info(&info);
    }
}

/// `tq.a(pasta, nome)`: troca o nome mostrado (a pasta continua a mesma).
pub fn rename(folder: &str, name: &str) {
    if let Some(mut info) = read_info(folder) {
        info.name = name.trim().to_string();
        write_info(&info);
    }
}

/// `tq.b(pasta)`: apaga o mundo todo.
pub fn delete(folder: &str) {
    if !folder.is_empty() && !folder.contains(['/', '\\']) && folder != ".." {
        let _ = fs::remove_dir_all(dir_of(folder));
    }
}

/// "dd/mm/aaaa hh:mm" (UTC) de um instante.
pub fn date_text(secs: u64) -> String {
    let z = (secs / 86400) as i64 + 719468;
    let era = z.div_euclid(146097);
    let doe = z.rem_euclid(146097);
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = yoe + era * 400 + i64::from(month <= 2);
    let (h, m) = ((secs % 86400) / 3600, (secs % 3600) / 60);
    format!("{day:02}/{month:02}/{year} {h:02}:{m:02}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn seeds_follow_the_original_rules() {
        assert_eq!(seed_from_text("", 99), 99);
        assert_eq!(seed_from_text("0", 99), 99);
        assert_eq!(seed_from_text("12345", 99), 12345);
        assert_eq!(seed_from_text("-7", 99), -7);
        // "hello".hashCode() do Java
        assert_eq!(seed_from_text("hello", 99), 99162322);
    }

    #[test]
    fn dates_are_formatted_in_utc() {
        assert_eq!(date_text(0), "01/01/1970 00:00");
        assert_eq!(date_text(1_000_000_000), "09/09/2001 01:46");
    }
}
