//! A tabela de seno do jogo (`me.a`) usa `Math.sin` do Java; o Rust usa o seno da plataforma. Confere as 65536 entradas, bit a bit.
use mcr_v1_0::terrain::sin_table_bits;

#[test]
fn sin_table_matches_original() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/sin_table.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let text = text.trim();
    let expected: Vec<u32> = (0..text.len() / 8).map(|i| u32::from_str_radix(&text[i * 8..i * 8 + 8], 16).unwrap()).collect();
    let ours: Vec<u32> = sin_table_bits().collect();
    assert_eq!(ours.len(), expected.len());
    let diffs: Vec<usize> = ours.iter().zip(&expected).enumerate().filter(|(_, (a, b))| a != b).map(|(i, _)| i).collect();
    assert!(diffs.is_empty(), "{} entradas diferentes, a primeira é a {}", diffs.len(), diffs[0]);
    eprintln!("tabela de seno: 65536 entradas idênticas ao original");
}
