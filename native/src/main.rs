// SPDX-License-Identifier: GPL-3.0-or-later

//! `zsync <cues>`: the sound arrives on stdin as 16 kHz mono 16-bit PCM. Each line of the cues file is
//! `start end talk` in milliseconds. Prints certainty in hundredths and the number of parts, then a new
//! `start end` for each cue, both -1 for a line that the video doesn't have.

use std::io::{Read, Write};
use zsync::align::{align, Cue};
use zsync::listen::Listener;

fn main() {
    if let Err(e) = run() {
        eprintln!("{e}");
        std::process::exit(1);
    }
}

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let path = std::env::args().nth(1).ok_or("usage: zsync <cues file>")?;
    let mut cues = Vec::new();
    for line in std::fs::read_to_string(path)?.lines() {
        let mut v = line.split_whitespace().map(str::parse::<f64>);
        match (v.next(), v.next(), v.next()) {
            (Some(start), Some(end), Some(talk)) => cues.push(Cue { start: start?, end: end?, talk: talk? != 0.0 }),
            _ => return Err("bad cue line".into()),
        }
    }

    let mut listener = Listener::new();
    let mut input = std::io::stdin().lock();
    let mut buffer = vec![0u8; 1 << 16];
    let mut kept = 0;
    loop {
        let n = input.read(&mut buffer[kept..])?;
        if n == 0 {
            break;
        }
        // A read may end in the middle of a sample. The rest waits for the next one.
        let whole = (kept + n) / 2 * 2;
        listener.feed(buffer[..whole].chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]]) as f32 / 32768.0), 16_000, 1);
        buffer.copy_within(whole..kept + n, 0);
        kept = kept + n - whole;
    }

    let level: Vec<f32> = listener.levels.iter().map(|b| *b as f32 / 255.0).collect();
    let fit = align(&level, &cues).ok_or("too little speech or too few lines")?;
    let mut out = std::io::stdout().lock();
    writeln!(out, "{} {}", (fit.sure * 100.0) as i64, fit.parts)?;
    for l in fit.lines {
        let (a, b) = l.unwrap_or((-1.0, -1.0));
        writeln!(out, "{} {}", a.round() as i64, b.round() as i64)?;
    }
    Ok(())
}
