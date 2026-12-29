// ZPlayer, https://github.com/Huerte/ZPlayer
// Copyright (C) 2026 Huerte. SPDX-License-Identifier: GPL-3.0-or-later

//! Turns decoded sound of any kind into one speech value per 16 milliseconds.

const RATE: u32 = 16_000;
const FRAME: usize = 256;
/// Positions between two samples that have their own filter.
const PHASES: usize = 160;

/// Changes the sample rate, with a filter that keeps high sounds from folding into the voice range.
struct Resampler {
    rate: u32,
    step: f64,
    /// Where the next output sample lies in `kept`.
    at: f64,
    kept: Vec<f32>,
    half: usize,
    filters: Vec<f32>,
}

impl Resampler {
    fn new(rate: u32) -> Resampler {
        let step = rate as f64 / RATE as f64;
        let cut = 0.94 / step.max(1.0);
        let half = (8.0 * step.max(1.0)).ceil() as usize;
        let mut filters = Vec::with_capacity((PHASES + 1) * half * 2);
        for p in 0..=PHASES {
            let from = filters.len();
            for k in 0..half * 2 {
                let x = k as f64 - (half as f64 - 1.0) - p as f64 / PHASES as f64;
                let a = std::f64::consts::PI * x * cut;
                let sinc = if a.abs() < 1e-9 { 1.0 } else { a.sin() / a };
                let window = 0.5 + 0.5 * (std::f64::consts::PI * (x / half as f64).clamp(-1.0, 1.0)).cos();
                filters.push((sinc * window) as f32);
            }
            let total: f32 = filters[from..].iter().sum();
            filters[from..].iter_mut().for_each(|f| *f /= total);
        }
        Resampler { rate, step, at: half as f64 - 1.0, kept: vec![0.0; half - 1], half, filters }
    }

    fn run(&mut self, input: &[f32], out: &mut Vec<f32>) {
        if self.rate == RATE {
            out.extend_from_slice(input);
            return;
        }
        self.kept.extend_from_slice(input);
        let width = self.half * 2;
        loop {
            let i = self.at as usize;
            if i + self.half >= self.kept.len() {
                break;
            }
            let p = ((self.at - i as f64) * PHASES as f64).round() as usize;
            let from = i + 1 - self.half;
            out.push(self.kept[from..from + width].iter().zip(&self.filters[p * width..(p + 1) * width]).map(|(a, b)| a * b).sum());
            self.at += self.step;
        }
        let used = (self.at as usize + 1).saturating_sub(self.half).min(self.kept.len());
        self.kept.drain(..used);
        self.at -= used as f64;
    }
}

pub struct Listener {
    detector: earshot::Detector,
    resampler: Resampler,
    mono: Vec<f32>,
    ready: Vec<f32>,
    /// Speech from 0 to 255 in each frame so far.
    pub levels: Vec<u8>,
}

impl Listener {
    pub fn new() -> Listener {
        Listener { detector: Default::default(), resampler: Resampler::new(RATE), mono: Vec::new(), ready: Vec::new(), levels: Vec::new() }
    }

    pub fn feed(&mut self, samples: impl Iterator<Item = f32>, rate: u32, channels: usize) {
        if rate != self.resampler.rate {
            self.resampler = Resampler::new(rate);
        }
        self.mono.clear();
        let mut one = [0f32; 32];
        let mut c = 0;
        for s in samples {
            one[c] = s;
            c += 1;
            if c == channels {
                c = 0;
                // Surround sound keeps the voices in the third channel, the centre.
                self.mono.push(match channels {
                    1 => one[0],
                    2 => (one[0] + one[1]) * 0.5,
                    3 | 5.. => (one[2] + (one[0] + one[1]) * 0.3) / 1.6,
                    _ => one[..channels].iter().sum::<f32>() / channels as f32,
                });
            }
        }
        self.resampler.run(&self.mono, &mut self.ready);
        let mut frames = self.ready.chunks_exact(FRAME);
        for f in &mut frames {
            let mut clean = [0f32; FRAME];
            clean.iter_mut().zip(f).for_each(|(a, b)| *a = if b.is_finite() { b.clamp(-1.0, 1.0) } else { 0.0 });
            self.levels.push((self.detector.predict(&clean[..]).as_f32() * 255.0) as u8);
        }
        let used = self.ready.len() - frames.remainder().len();
        self.ready.drain(..used);
    }
}

impl Default for Listener {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// How loud a tone comes out of the resampler.
    fn tone(rate: u32, hz: f64) -> f32 {
        let mut r = Resampler::new(rate);
        let input: Vec<f32> = (0..rate).map(|i| (i as f64 * hz * std::f64::consts::TAU / rate as f64).sin() as f32).collect();
        let mut out = Vec::new();
        input.chunks(1000).for_each(|c| r.run(c, &mut out));
        assert!((out.len() as i64 - RATE as i64).abs() < 20, "{} samples from {rate} Hz", out.len());
        out[1000..15000].iter().fold(0.0, |m, x| m.max(x.abs()))
    }

    #[test]
    fn keeps_voices_and_blocks_what_would_fold_back() {
        for rate in [22_050, 32_000, 44_100, 48_000, 96_000] {
            assert!((tone(rate, 1000.0) - 1.0).abs() < 0.03, "{rate}: {}", tone(rate, 1000.0));
        }
        assert!(tone(48_000, 11_000.0) < 0.05);
        assert!((tone(8_000, 1000.0) - 1.0).abs() < 0.03);
    }

    #[test]
    fn one_value_for_every_frame() {
        let mut l = Listener::new();
        for _ in 0..100 {
            l.feed(std::iter::repeat(0.0).take(960 * 6), 48_000, 6);
        }
        assert!((l.levels.len() as i64 - 125).abs() <= 1);
        assert!(l.levels.iter().all(|x| *x < 128), "silence isn't speech");
    }
}
