// ZPlayer, https://github.com/Huerte/ZPlayer
// Copyright (C) 2026 Huerte. SPDX-License-Identifier: GPL-3.0-or-later

//! A made-up film with the faults real ones have: speech without a line, lines the detector misses, and noise.

use zsync::align::{align, Cue, Fit, FRAME_MS};

struct Dice(u64);
impl Dice {
    fn roll(&mut self) -> f64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 >> 11) as f64 / (1u64 << 53) as f64
    }
}

const FRAME: f64 = FRAME_MS / 1000.0;

fn film(seed: u64, minutes: f64) -> (Vec<f32>, Vec<Cue>) {
    let mut d = Dice(seed * 7919 + 17);
    let n = (minutes * 60.0 / FRAME) as usize;
    let mut sound: Vec<f32> = (0..n).map(|_| (d.roll() * 0.35) as f32).collect();
    let mut cues = vec![];
    let mut t = 40.0;
    while t < minutes * 60.0 - 60.0 {
        let length = 0.8 + d.roll() * 3.0;
        let (heard, written) = (d.roll() > 0.12, d.roll() > 0.1);
        if heard {
            for f in &mut sound[(t / FRAME) as usize..((t + length * 0.9) / FRAME) as usize] {
                *f = (0.6 + d.roll() * 0.4) as f32;
            }
        }
        if written {
            cues.push(Cue { start: (t + 0.07 - 0.1 + d.roll() * 0.2) * 1000.0, end: (t + length) * 1000.0, talk: true });
        }
        t += length + if d.roll() < 0.12 { 10.0 + d.roll() * 40.0 } else { 0.1 + d.roll() * 3.0 };
    }
    (sound, cues)
}

/// Removes parts of the sound, given as start and length in seconds, and returns where each line belongs now.
fn cut(sound: &[f32], cues: &[Cue], cuts: &[(f64, f64)]) -> (Vec<f32>, Vec<Option<f64>>) {
    let gone = |s: f64| cuts.iter().any(|(a, l)| s >= *a && s < a + l);
    let kept = sound.iter().enumerate().filter(|(i, _)| !gone(*i as f64 * FRAME)).map(|(_, s)| *s).collect();
    let truth = cues.iter().map(|c| {
        let (a, b) = (c.start / 1000.0, c.end / 1000.0);
        if cuts.iter().any(|(x, l)| b > *x && a < x + l) { None } else { Some(c.start - cuts.iter().filter(|(x, _)| *x <= a).map(|(_, l)| l * 1000.0).sum::<f64>()) }
    });
    (kept, truth.collect())
}

fn right(fit: &Fit, truth: &[Option<f64>]) -> f64 {
    let known: Vec<_> = truth.iter().zip(&fit.lines).filter_map(|(t, l)| t.map(|t| (t, l))).collect();
    known.iter().filter(|(t, l)| l.is_some_and(|l| (l.0 - t).abs() < 300.0)).count() as f64 / known.len() as f64
}

#[test]
fn a_late_subtitle_moves_as_a_whole() {
    let (sound, cues) = film(1, 90.0);
    let late: Vec<Cue> = cues.iter().map(|c| Cue { start: c.start + 43_000.0, end: c.end + 43_000.0, ..*c }).collect();
    let fit = align(&sound, &late).unwrap();
    assert_eq!((fit.parts, fit.ratio), (1, 1.0));
    assert!(fit.sure > 2.0, "{}", fit.sure);
    assert!(right(&fit, &cues.iter().map(|c| Some(c.start)).collect::<Vec<_>>()) > 0.99);
}

#[test]
fn a_missing_intro_and_missing_scenes() {
    for seed in 2..6 {
        let (sound, cues) = film(seed, 95.0);
        let (sound, truth) = cut(&sound, &cues, &[(0.0, 95.0), (1500.0, 40.0), (3100.0, 210.0), (4400.0, 75.0)]);
        let fit = align(&sound, &cues).unwrap();
        assert!(right(&fit, &truth) > 0.98, "film {seed}: {}", right(&fit, &truth));
        assert_eq!(fit.parts, 4, "film {seed}");
        let shown: Vec<f64> = fit.lines.iter().flatten().map(|l| l.0).collect();
        assert!(shown.windows(2).all(|w| w[1] >= w[0] - 500.0), "lines stay in order");
    }
}

#[test]
fn an_added_scene() {
    let (sound, cues) = film(7, 80.0);
    let at = (2400.0 / FRAME) as usize;
    let extra = film(8, 6.0).0;
    let longer: Vec<f32> = sound[..at].iter().chain(&extra).chain(&sound[at..]).copied().collect();
    let added = extra.len() as f64 * FRAME_MS;
    let fit = align(&longer, &cues).unwrap();
    let truth: Vec<_> = cues.iter().map(|c| if c.end < 2_400_000.0 { Some(c.start) } else if c.start > 2_400_000.0 { Some(c.start + added) } else { None }).collect();
    assert!(right(&fit, &truth) > 0.98, "{}", right(&fit, &truth));
}

#[test]
fn another_speed_with_a_cut() {
    let (sound, cues) = film(9, 95.0);
    let (sound, truth) = cut(&sound, &cues, &[(2000.0, 120.0)]);
    let slow: Vec<Cue> = cues.iter().map(|c| Cue { start: c.start * 25.0 / 23.976, end: c.end * 25.0 / 23.976, ..*c }).collect();
    let fit = align(&sound, &slow).unwrap();
    assert!((fit.ratio - 23.976 / 25.0).abs() < 1e-9);
    assert!(right(&fit, &truth) > 0.98, "{}", right(&fit, &truth));
}

#[test]
fn the_wrong_subtitle_is_noticed() {
    for seed in 10..14 {
        let fit = align(&film(seed, 90.0).0, &film(seed + 50, 90.0).1).unwrap();
        assert!(fit.sure < 1.4, "film {seed}: {}", fit.sure);
    }
}

#[test]
fn too_little_to_go_by() {
    let (sound, cues) = film(20, 10.0);
    assert!(align(&sound, &cues[..3]).is_none());
    assert!(align(&[], &cues).is_none());
    assert!(align(&vec![0.0; 100_000], &cues).unwrap().sure < 1.4);
}
