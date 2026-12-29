// ZPlayer, https://github.com/Huerte/ZPlayer
// Copyright (C) 2026 Huerte. SPDX-License-Identifier: GPL-3.0-or-later

//! Fits subtitle lines to the speech in a video, even when scenes were cut from or added to the video.
//!
//! The lines are laid along the video in one or more parts, each with its own shift. A line scores well when there is
//! speech while it shows and quiet around it. Starting another part costs [`JUMP`], so one needs real evidence. Time
//! only moves forward: a later line never lands before an earlier one, which is what separates a cut from chance.
//! Lines whose scene is missing are left out.

/// Length of one speech value.
pub const FRAME_MS: f64 = 16.0;

/// A subtitle line in milliseconds. Lines without spoken words, such as [door closes], follow along but don't count.
#[derive(Clone, Copy, Debug)]
pub struct Cue {
    pub start: f64,
    pub end: f64,
    pub talk: bool,
}

pub struct Fit {
    /// The new start and end of each line, or `None` when the video no longer has its scene.
    pub lines: Vec<Option<(f64, f64)>>,
    /// How much the subtitle had to be stretched, for videos that run at another speed.
    pub ratio: f64,
    pub parts: usize,
    /// How much better the fit is than the same lines played backwards. Around 1 means it belongs to another video.
    pub sure: f64,
}

// Scores are in seconds of clear speech. Accuracy barely changes when any of these is halved or doubled.
const JUMP: f32 = 6.0;
const GAP: f32 = 0.8;
const GAP_MS: f64 = 2000.0;
/// The most one line can cost, so a few wrong ones don't matter.
const FLOOR: f32 = -0.5;
const DROP: f32 = 0.1;
/// Per second of video skipped by a jump.
const SKIP: f32 = 0.04;
/// Lines are timed to appear just before the detector is certain that someone speaks.
const LEAD_MS: f64 = 70.0;
/// Frames in one step of the search. The exact shift is found afterwards.
const STEP: usize = 8;

/// Speeds a video may have been converted between: 23.976, 24 and 25 pictures a second.
const RATIOS: [f64; 7] = [1.0, 25.0 / 23.976, 23.976 / 25.0, 25.0 / 24.0, 24.0 / 25.0, 24.0 / 23.976, 23.976 / 24.0];

/// Running total of speech above the average, which gives the speech between any two moments in one subtraction.
struct Speech(Vec<f32>);

impl Speech {
    fn new(level: &[f32]) -> Speech {
        let n = level.len();
        // Averaged over 9 frames, because single frames are jumpy.
        let mut before = vec![0f64; n + 1];
        for i in 0..n {
            before[i + 1] = before[i] + level[i] as f64;
        }
        let mean = before[n] / n.max(1) as f64;
        let mut sum = Vec::with_capacity(n + 1);
        let mut total = 0f64;
        sum.push(0.0);
        for i in 0..n {
            let (a, b) = (i.saturating_sub(4), (i + 5).min(n));
            total += (before[b] - before[a]) / (b - a) as f64 - mean;
            sum.push((total * FRAME_MS / 1000.0) as f32);
        }
        Speech(sum)
    }
    fn at(&self, frame: i64) -> f32 {
        self.0[frame.clamp(0, self.0.len() as i64 - 1) as usize]
    }
    fn between(&self, a: i64, b: i64) -> f32 {
        self.at(b) - self.at(a)
    }
}

/// A line in frames, with the quiet it should have on both sides.
#[derive(Clone, Copy)]
struct Line {
    start: i64,
    end: i64,
    quiet_from: i64,
    quiet_to: i64,
    talk: bool,
}

fn lines(cues: &[Cue], ratio: f64) -> Vec<Line> {
    let frame = |ms: f64| (ms * ratio / FRAME_MS).round() as i64;
    (0..cues.len())
        .map(|i| {
            let c = cues[i];
            let before = if i > 0 { ((c.start - cues[i - 1].end) / 2.0).clamp(0.0, GAP_MS) } else { GAP_MS };
            let after = if i + 1 < cues.len() { ((cues[i + 1].start - c.end) / 2.0).clamp(0.0, GAP_MS) } else { GAP_MS };
            Line { start: frame(c.start), end: frame(c.end), quiet_from: frame(c.start - before), quiet_to: frame(c.end + after), talk: c.talk }
        })
        .collect()
}

fn rate(speech: &Speech, l: &Line, shift: i64) -> f32 {
    if !l.talk {
        return 0.0;
    }
    let (a, b) = (l.start + shift, l.end + shift);
    (speech.between(a, b) - GAP * (speech.between(l.quiet_from + shift, a) + speech.between(b, l.quiet_to + shift))).max(FLOOR)
}

/// The running total at every search step, padded so that each shifted view of it is a plain slice.
struct Grid {
    sum: Vec<f32>,
    pad: usize,
    n: usize,
    step: i64,
}

impl Grid {
    fn new(speech: &Speech, step: usize, longest: i64) -> Grid {
        let pad = longest as usize / step + 4;
        let n = (speech.0.len() - 1) / step + 1;
        Grid { sum: (0..n + 2 * pad).map(|k| speech.at((k as i64 - pad as i64) * step as i64)).collect(), pad, n, step: step as i64 }
    }
    fn row(&self, frames: i64) -> &[f32] {
        let i = (self.pad as i64 + (frames as f64 / self.step as f64).round() as i64) as usize;
        &self.sum[i..i + self.n]
    }
    fn skip(&self) -> f32 {
        SKIP * (self.step as f64 * FRAME_MS / 1000.0) as f32
    }
    /// Steps until the next line may begin. A little less than the length, since lines often linger.
    fn length(&self, l: &Line) -> usize {
        (((l.end - l.start - 25).max(1) / self.step).max(1) as usize).min(self.n)
    }
}

/// The part that ends with line `last`, which starts at step `at`. `first` is the part's first line.
#[derive(Clone, Copy)]
struct End {
    last: u32,
    first: u32,
    at: u32,
}
const NOTHING: End = End { last: u32::MAX, first: 0, at: 0 };

/// Goes through the lines in order. `placed[v]` is the best score with the current line starting at step v, and
/// `done[v]` the best with the lines so far finished by step v. With `ends`, also notes how each was reached.
fn search(grid: &Grid, lines: &[Line], mut ends: Option<&mut Vec<End>>) -> Vec<f32> {
    let n = grid.n;
    let skip = grid.skip();
    let mut done = vec![0f32; n];
    let mut placed = vec![f32::MIN; n];
    let mut next = placed.clone();
    let track = if ends.is_some() { n } else { 0 };
    let mut first = vec![0u32; track];
    let mut next_first = first.clone();
    let mut before = 0i64;
    if let Some(e) = ends.as_deref_mut() {
        e.clear();
        e.resize(n, NOTHING);
    }
    for (i, l) in lines.iter().enumerate() {
        let at = l.start / grid.step;
        let step = ((at - before).max(0) as usize).min(n);
        before = at.max(before);
        for v in 0..step {
            next[v] = done[v] - JUMP;
        }
        for ((x, go_on), fresh) in next[step..].iter_mut().zip(&placed[..n - step]).zip(&done[step..]) {
            let fresh = fresh - JUMP;
            *x = if *go_on >= fresh { *go_on } else { fresh };
        }
        if track > 0 {
            next_first[..step].fill(i as u32);
            for v in step..n {
                next_first[v] = if i > 0 && placed[v - step] >= done[v] - JUMP { first[v - step] } else { i as u32 };
            }
        }
        if l.talk {
            let rows = grid.row(l.quiet_from - l.start).iter().zip(grid.row(0)).zip(grid.row(l.end - l.start)).zip(grid.row(l.quiet_to - l.start));
            for (x, (((qa, a), b), qb)) in next.iter_mut().zip(rows) {
                let r = b - a - GAP * (a - qa + qb - b);
                *x += if r > FLOOR { r } else { FLOOR };
            }
        }
        let length = grid.length(l);
        if let Some(ends) = ends.as_deref_mut() {
            let mut run = f32::MIN;
            let mut by = NOTHING;
            for v in 0..n {
                let mut x = done[v] - DROP;
                let mut hit = false;
                if v >= length && next[v - length] > x {
                    x = next[v - length];
                    hit = true;
                }
                run -= skip;
                if x >= run {
                    run = x;
                    by = if hit { End { last: i as u32, first: next_first[v - length], at: (v - length) as u32 } } else { ends[v] };
                }
                done[v] = run;
                ends[v] = by;
            }
            std::mem::swap(&mut first, &mut next_first);
        } else {
            for x in done[..length].iter_mut() {
                *x -= DROP;
            }
            for (d, x) in done[length..].iter_mut().zip(&next[..n - length]) {
                let left_out = *d - DROP;
                *d = if *x > left_out { *x } else { left_out };
            }
            let mut run = f32::MIN;
            for d in done.iter_mut() {
                run = (run - skip).max(*d);
                *d = run;
            }
        }
        std::mem::swap(&mut placed, &mut next);
    }
    done
}

fn top(v: &[f32]) -> usize {
    (0..v.len()).max_by(|a, b| v[*a].total_cmp(&v[*b])).unwrap_or(0)
}

struct Part {
    from: usize,
    to: usize,
    shift: i64,
}

/// `level` is how likely speech is in each frame, from 0 to 1. The cues are sorted by start.
pub fn align(level: &[f32], cues: &[Cue]) -> Option<Fit> {
    if level.len() < 2000 || cues.iter().filter(|c| c.talk).count() < 5 {
        return None;
    }
    let speech = Speech::new(level);
    let longest = cues.iter().map(|c| c.end - c.start).fold(0.0, f64::max) * 1.05 / FRAME_MS + 2.0 * GAP_MS / FRAME_MS;
    let coarse = Grid::new(&speech, STEP * 2, longest as i64);
    let score = |lines: &[Line]| {
        let done = search(&coarse, lines, None);
        done[top(&done)]
    };

    // The speed first. Two at a time, because playback goes on meanwhile.
    let mut by_ratio = [f32::MIN; RATIOS.len()];
    std::thread::scope(|s| {
        for (half, out) in by_ratio.chunks_mut(4).enumerate() {
            let score = &score;
            s.spawn(move || {
                for (k, o) in out.iter_mut().enumerate() {
                    let ratio = RATIOS[half * 4 + k];
                    *o = score(&lines(cues, ratio)) + if ratio == 1.0 { JUMP } else { 0.0 };
                }
            });
        }
    });
    let ratio = RATIOS[top(&by_ratio)];
    let all = lines(cues, ratio);

    // The parts, from the last to the first.
    let grid = Grid::new(&speech, STEP, longest as i64);
    let step = grid.step;
    let mut ends = Vec::new();
    let mut parts: Vec<Part> = Vec::new();
    let mut left = all.len();
    let mut v = usize::MAX;
    let mut best = 0f32;
    while left > 0 {
        let done = search(&grid, &all[..left], Some(&mut ends));
        if v == usize::MAX {
            v = top(&done);
            best = done[v];
        }
        let end = ends[v];
        if end.last == u32::MAX {
            break;
        }
        let (from, last) = (end.first as usize, end.last as usize);
        let at = end.at as i64 - (all[last].start / step - all[from].start / step);
        parts.push(Part { from, to: last + 1, shift: at * step - all[from].start });
        left = from;
        v = at.max(0) as usize;
    }
    parts.reverse();

    let end = cues.iter().map(|c| c.end).fold(0.0, f64::max);
    let mut backwards: Vec<Cue> = cues.iter().map(|c| Cue { start: end - c.end, end: end - c.start, talk: c.talk }).collect();
    backwards.sort_by(|a, b| a.start.total_cmp(&b.start));
    let chance = score(&lines(&backwards, ratio)).max(1.0);

    let mut out = vec![None; cues.len()];
    for p in &parts {
        let mine = &all[p.from..p.to];
        let total = |shift: i64| mine.iter().map(|l| rate(&speech, l, shift)).sum::<f32>();
        let reach = STEP as i64 * 2;
        let tries: Vec<f32> = (-reach..=reach).map(|d| total(p.shift + d)).collect();
        let shift = (p.shift - reach + top(&tries) as i64) as f64 * FRAME_MS - LEAD_MS;
        for i in p.from..p.to {
            let (a, b) = (cues[i].start * ratio + shift, cues[i].end * ratio + shift);
            if b > 0.0 {
                out[i] = Some((a.max(0.0), b));
            }
        }
    }
    Some(Fit { lines: out, ratio, parts: parts.len(), sure: (best / chance) as f64 })
}
