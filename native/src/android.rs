// ZPlayer, https://github.com/Huerte/ZPlayer
// Copyright (C) 2026 Huerte. SPDX-License-Identifier: GPL-3.0-or-later

//! The calls that com.sarge.localflix.server.Zsync makes. A panic must not cross into Java, so each one is caught.

use crate::align::{align, Cue};
use crate::listen::Listener;
use jni::objects::{JBooleanArray, JByteArray, JByteBuffer, JClass, JIntArray};
use jni::sys::{jboolean, jint, jlong};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

fn safely<T>(otherwise: T, f: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(f)).ok().flatten().unwrap_or(otherwise)
}

#[no_mangle]
pub extern "system" fn Java_com_sarge_localflix_server_Zsync_open(_: JNIEnv, _: JClass) -> jlong {
    Box::into_raw(Box::new(Listener::new())) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_sarge_localflix_server_Zsync_close(_: JNIEnv, _: JClass, at: jlong) {
    if at != 0 {
        // Made by `open` and closed once.
        drop(unsafe { Box::from_raw(at as *mut Listener) });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_sarge_localflix_server_Zsync_feed(env: JNIEnv, _: JClass, at: jlong, sound: JByteBuffer, offset: jint, size: jint, rate: jint, channels: jint, float: jboolean) -> jboolean {
    safely(0, || {
        let (offset, size) = (usize::try_from(offset).ok()?, usize::try_from(size).ok()?);
        if at == 0 || !(1..=32).contains(&channels) || !(4000..=768_000).contains(&rate) || offset + size > env.get_direct_buffer_capacity(&sound).ok()? {
            return None;
        }
        let start = env.get_direct_buffer_address(&sound).ok()?;
        let bytes = unsafe { std::slice::from_raw_parts(start.add(offset), size) };
        let listener = unsafe { &mut *(at as *mut Listener) };
        if float != 0 {
            listener.feed(bytes.chunks_exact(4).map(|b| f32::from_le_bytes([b[0], b[1], b[2], b[3]])), rate as u32, channels as usize);
        } else {
            listener.feed(bytes.chunks_exact(2).map(|b| i16::from_le_bytes([b[0], b[1]]) as f32 / 32768.0), rate as u32, channels as usize);
        }
        Some(1)
    })
}

/// Hands over the values so far and starts a new list.
#[no_mangle]
pub extern "system" fn Java_com_sarge_localflix_server_Zsync_take<'a>(env: JNIEnv<'a>, _: JClass, at: jlong) -> JByteArray<'a> {
    safely(JByteArray::default(), || {
        let listener = unsafe { (at as *mut Listener).as_mut()? };
        env.byte_array_from_slice(&std::mem::take(&mut listener.levels)).ok()
    })
}

/// Returns certainty in hundredths, number of parts, speed in millionths, then a start and end for each line, both -1
/// for a line that the video doesn't have.
#[no_mangle]
pub extern "system" fn Java_com_sarge_localflix_server_Zsync_align<'a>(env: JNIEnv<'a>, _: JClass, levels: JByteArray, starts: JIntArray, ends: JIntArray, talk: JBooleanArray) -> JIntArray<'a> {
    safely(JIntArray::default(), || {
        let level: Vec<f32> = env.convert_byte_array(&levels).ok()?.iter().map(|b| *b as f32 / 255.0).collect();
        let n = env.get_array_length(&starts).ok()? as usize;
        let (mut a, mut b, mut t) = (vec![0; n], vec![0; n], vec![0u8; n]);
        env.get_int_array_region(&starts, 0, &mut a).ok()?;
        env.get_int_array_region(&ends, 0, &mut b).ok()?;
        env.get_boolean_array_region(&talk, 0, &mut t).ok()?;
        let cues: Vec<Cue> = (0..n).map(|i| Cue { start: a[i] as f64, end: b[i] as f64, talk: t[i] != 0 }).collect();
        let fit = align(&level, &cues)?;
        let mut out = vec![(fit.sure * 100.0) as jint, fit.parts as jint, (fit.ratio * 1e6).round() as jint];
        for l in fit.lines {
            let (a, b) = l.unwrap_or((-1.0, -1.0));
            out.extend([a.round() as jint, b.round() as jint]);
        }
        let array = env.new_int_array(out.len() as jint).ok()?;
        env.set_int_array_region(&array, 0, &out).ok()?;
        Some(array)
    })
}
