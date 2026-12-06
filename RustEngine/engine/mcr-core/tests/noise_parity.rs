//! Paridade do ruído com as classes originais do Minecraft 1.0.
//! Os casos vêm de `.local/fixtures/noise.txt`, gerado por `oracle/NoiseOracle.java` rodando o jar original (veja
//! tools/oracle.ps1). Sem o arquivo (o jar não faz parte do repositório) o teste é ignorado.
use mcr_core::{jrandom::JavaRandom, noise::OctaveNoise};

#[test]
fn octave_noise_matches_original_bit_for_bit() {
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.local/fixtures/noise.txt");
    let Ok(text) = std::fs::read_to_string(&path) else {
        eprintln!("sem {} — gere com tools/oracle.ps1; teste ignorado", path.display());
        return;
    };
    let mut cases = 0;
    for line in text.lines() {
        let f: Vec<&str> = line.split(' ').collect();
        let (kind, seed, octaves): (&str, i64, usize) = (f[0], f[1].parse().unwrap(), f[2].parse().unwrap());
        let noise = OctaveNoise::new(&mut JavaRandom::new(seed), octaves);
        let (got, expected_start) = if kind == "3d" {
            let n: Vec<i32> = f[3..6].iter().map(|s| s.parse().unwrap()).collect();
            let s: Vec<usize> = f[6..9].iter().map(|s| s.parse().unwrap()).collect();
            let sc: Vec<f64> = f[9..12].iter().map(|s| s.parse().unwrap()).collect();
            (noise.fill3(n[0], n[1], n[2], s[0], s[1], s[2], sc[0], sc[1], sc[2]), 12)
        } else {
            let n: Vec<i32> = f[3..5].iter().map(|s| s.parse().unwrap()).collect();
            let s: Vec<usize> = f[5..7].iter().map(|s| s.parse().unwrap()).collect();
            let sc: Vec<f64> = f[7..9].iter().map(|s| s.parse().unwrap()).collect();
            (noise.fill2(n[0], n[1], s[0], s[1], sc[0], sc[1]), 10)
        };
        let expected: Vec<u64> = f[expected_start..].iter().map(|h| u64::from_str_radix(h, 16).unwrap()).collect();
        assert_eq!(got.len(), expected.len(), "tamanho: {line:.60}");
        for (i, (g, e)) in got.iter().zip(&expected).enumerate() {
            assert_eq!(g.to_bits(), *e, "caso '{}' valor {i}: {g} != {}", &line[..line.len().min(60)], f64::from_bits(*e));
        }
        cases += 1;
    }
    assert!(cases > 0);
    eprintln!("{cases} casos idênticos ao jogo original");
}
