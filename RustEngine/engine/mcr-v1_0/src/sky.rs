//! O céu do 1.0: ângulo do sol (`k.a(long, float)`), cor do céu (`ry.a(ia, float)` + `sr.a(float)`), cor da névoa (`k.b`), brilho do nascer
//! do sol (`k.a(float, float)`), escurecimento da luz do céu (`ry.a(float)`), brilho das estrelas (`ry.h`). Sem chuva nem trovão por enquanto.
use mcr_core::version::SkyState;

use crate::terrain::cos;

/// `k.a(long time, float partial)`: o ângulo do sol.
pub fn celestial_angle(time: i64, partial: f32) -> f32 {
    let t = (time % 24000) as i32;
    let mut a = (t as f32 + partial) / 24000.0f32 - 0.25f32;
    if a < 0.0 {
        a += 1.0;
    }
    if a > 1.0 {
        a -= 1.0;
    }
    let b = a;
    let a = 1.0f32 - ((((a as f64) * std::f64::consts::PI).cos() + 1.0) / 2.0) as f32;
    b + (a - b) / 3.0f32
}

/// `me.b(angle * 2π) * 2 + 0.5`, preso entre 0 e 1: 1 de dia, 0 à noite.
fn day_factor(angle: f32) -> f32 {
    (cos(angle * (std::f32::consts::PI * 2.0f32)) * 2.0f32 + 0.5f32).clamp(0.0, 1.0)
}

/// `java.awt.Color.getHSBColor` (h, s, b em 0..1).
fn hsb(h: f32, s: f32, b: f32) -> [f32; 3] {
    if s == 0.0 {
        return [b, b, b];
    }
    let h6 = (h - h.floor()) * 6.0;
    let f = h6 - h6.floor();
    let p = b * (1.0 - s);
    let q = b * (1.0 - s * f);
    let t = b * (1.0 - s * (1.0 - f));
    match h6 as i32 {
        0 => [b, t, p],
        1 => [q, b, p],
        2 => [p, b, t],
        3 => [p, q, b],
        4 => [t, p, b],
        _ => [b, p, q],
    }
}

/// `sr.a(float)`: a cor do céu de um bioma com essa temperatura (já ajustada pela altura).
pub fn biome_sky_color(temperature: f32) -> [f32; 3] {
    let t = (temperature / 3.0f32).clamp(-1.0, 1.0);
    hsb(0.62222224f32 - t * 0.05f32, 0.5f32 + t * 0.1f32, 1.0)
}

/// O céu para `time` (tiques) e `partial`, num bioma de `temperature` (0,8 = planície).
pub fn state(time: i64, partial: f32, temperature: f32) -> SkyState {
    state_weather(time, partial, temperature, 0.0, 0.0)
}

/// O céu com chuva e tempestade (`rain`, `thunder` de 0 a 1): `ry.a(float)` escurece a luz do céu, e as cores do céu, da névoa e das nuvens
/// puxam para o cinza (`ry.a(ia, float)`, `adt.c`, `ry.d`).
pub fn state_weather(time: i64, partial: f32, temperature: f32, rain: f32, thunder: f32) -> SkyState {
    let angle = celestial_angle(time, partial);
    let day = day_factor(angle);
    let base = biome_sky_color(temperature);
    let sky_color = [base[0] * day, base[1] * day, base[2] * day];
    // `k.b`: névoa
    let fog_color = [0.7529412f32 * (day * 0.94f32 + 0.06f32), 0.84705883f32 * (day * 0.94f32 + 0.06f32), 1.0f32 * (day * 0.91f32 + 0.09f32)];
    // `ry.a(float)`: quanto a luz do céu perde
    let v = 1.0f32 - (cos(angle * (std::f32::consts::PI * 2.0f32)) * 2.0f32 + 0.5f32).clamp(0.0, 1.0);
    let v = 1.0f32 - v;
    let v = v * (1.0f32 - rain * 5.0f32 / 16.0f32) * (1.0f32 - thunder * 5.0f32 / 16.0f32);
    let sky_subtract = ((1.0f32 - v) * 11.0f32) as i32;
    // `ry.h`
    let s = (1.0f32 - (cos(angle * (std::f32::consts::PI * 2.0f32)) * 2.0f32 + 0.75f32)).clamp(0.0, 1.0);
    let star_brightness = s * s * 0.5f32 * (1.0f32 - rain);
    // `k.a(float, float)`: o brilho do horizonte ao nascer e pôr do sol
    let c = cos(angle * (std::f32::consts::PI * 2.0f32));
    let sunrise = if (-0.4f32..=0.4f32).contains(&c) {
        let v6 = c / 0.4f32 * 0.5f32 + 0.5f32;
        let mut v7 = 1.0f32 - (1.0f32 - crate::terrain::sin(v6 * std::f32::consts::PI)) * 0.99f32;
        v7 *= v7;
        Some([v6 * 0.3f32 + 0.7f32, v6 * v6 * 0.7f32 + 0.2f32, 0.2f32, v7])
    } else {
        None
    };
    let gray = |c: [f32; 3], rain: f32, thunder: f32, k: f32| {
        let mut c = c;
        for (strength, dark) in [(rain, 0.6f32), (thunder, 0.2f32)] {
            if strength > 0.0 {
                let g = (c[0] * 0.3f32 + c[1] * 0.59f32 + c[2] * 0.11f32) * dark;
                let f = 1.0f32 - strength * k;
                c = [c[0] * f + g * (1.0 - f), c[1] * f + g * (1.0 - f), c[2] * f + g * (1.0 - f)];
            }
        }
        c
    };
    let sky_color = gray(sky_color, rain, thunder, 0.75);
    let fog_color = gray(fog_color, rain, thunder, 0.75);
    let cloud_color = gray([day * 0.9f32 + 0.1f32, day * 0.9f32 + 0.1f32, day * 0.85f32 + 0.15f32], rain, thunder, 0.95);
    SkyState { celestial_angle: angle, sky_color, fog_color, sky_subtract, star_brightness, sunrise, moon_phase: ((time / 24000) % 8) as i32, cloud_color, cloud_height: 108.0 }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn noon_is_bright_and_midnight_is_dark() {
        let noon = state(6000, 0.0, 0.8);
        assert_eq!(noon.sky_subtract, 0);
        assert!(noon.sky_color[2] > 0.9);
        let midnight = state(18000, 0.0, 0.8);
        assert_eq!(midnight.sky_subtract, 11);
        assert!(midnight.sky_color[2] < 0.01);
        assert!(midnight.star_brightness > 0.4 && noon.star_brightness == 0.0);
    }

    #[test]
    fn the_sun_crosses_the_horizon_at_6000_and_18000_ticks_away() {
        // 0 = nascer do sol: ângulo ~0,78; o brilho do horizonte aparece perto de 0 e de 12000
        assert!(state(0, 0.0, 0.8).sunrise.is_some());
        assert!(state(12000, 0.0, 0.8).sunrise.is_some());
        assert!(state(6000, 0.0, 0.8).sunrise.is_none());
        assert!((celestial_angle(6000, 0.0) - 0.0).abs() < 1e-6);
        assert!((celestial_angle(18000, 0.0) - 0.5).abs() < 1e-6);
    }
}

/// `ry.b(1.0)`: o brilho do sol, de 0,2 (noite) a 1,0 (dia).
pub fn sun_brightness(angle: f32) -> f32 {
    let v = (1.0f32 - (cos(angle * (std::f32::consts::PI * 2.0f32)) * 2.0f32 + 0.2f32)).clamp(0.0, 1.0);
    (1.0f32 - v) * 0.8f32 + 0.2f32
}

/// O mapa de luz do 1.0 (`adt.e()`): 256 cores RGBA, `[céu * 16 + bloco]`. `gamma` é o brilho das opções (0 a 1) e `flicker` a
/// oscilação das tochas (`adt.e`, perto de 0).
pub fn lightmap(angle: f32, gamma: f32, flicker: f32) -> Vec<[f32; 4]> {
    // k.f[]: a curva de claridade do overworld
    let mut curve = [0.0f32; 16];
    for (i, c) in curve.iter_mut().enumerate() {
        let v = 1.0f32 - i as f32 / 15.0f32;
        *c = (1.0f32 - v) / (v * 3.0f32 + 1.0f32);
    }
    let sun = sun_brightness(angle);
    let mut out = Vec::with_capacity(256);
    for i in 0..256usize {
        let v3 = sun * 0.95f32 + 0.05f32;
        let v4 = curve[i / 16] * v3;
        let v5 = curve[i % 16] * (flicker * 0.1f32 + 1.5f32);
        let v6 = v4 * (sun * 0.65f32 + 0.35f32);
        let v7 = v6;
        let v8 = v4;
        let v10 = v5 * ((v5 * 0.6f32 + 0.4f32) * 0.6f32 + 0.4f32);
        let v11 = v5 * (v5 * v5 * 0.6f32 + 0.4f32);
        let mut ch = [v6 + v5, v7 + v10, v8 + v11].map(|c| c * 0.96f32 + 0.03f32);
        for c in ch.iter_mut() {
            if *c > 1.0 {
                *c = 1.0;
            }
            let inv = 1.0f32 - *c;
            let curved = 1.0f32 - inv * inv * inv * inv;
            *c = (*c * (1.0f32 - gamma) + curved * gamma) * 0.96f32 + 0.03f32;
            *c = c.clamp(0.0, 1.0);
        }
        out.push([ch[0], ch[1], ch[2], 1.0]);
    }
    out
}

#[cfg(test)]
mod lightmap_tests {
    use super::*;

    #[test]
    fn full_sky_light_is_bright_at_noon_and_dark_at_midnight_and_torches_stay_warm() {
        let noon = lightmap(celestial_angle(6000, 0.0), 0.0, 0.0);
        let night = lightmap(celestial_angle(18000, 0.0), 0.0, 0.0);
        let at = |m: &Vec<[f32; 4]>, sky: usize, blk: usize| m[sky * 16 + blk];
        assert!(at(&noon, 15, 0)[0] > 0.9);
        assert!(at(&night, 15, 0)[0] < 0.2);
        // a luz de bloco não depende da hora e é mais quente (mais vermelha que azul)
        let t = at(&night, 0, 8);
        assert!(t[0] > t[2]);
        assert_eq!(at(&night, 0, 8), at(&noon, 0, 8));
        assert!(at(&noon, 0, 0)[0] < 0.1);
    }
}
