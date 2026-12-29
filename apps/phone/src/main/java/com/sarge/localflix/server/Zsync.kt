// From ZPlayer, https://github.com/Huerte/ZPlayer
// Copyright (C) 2026 Huerte. SPDX-License-Identifier: GPL-3.0-or-later

package com.sarge.localflix.server

import java.nio.ByteBuffer

/** The Rust code in the native folder. A listener belongs to one thread at a time. */
internal object Zsync {
    /** False on a phone that can't load it. */
    val ready = runCatching { System.loadLibrary("zsync") }.isSuccess

    @JvmStatic external fun open(): Long
    @JvmStatic external fun close(listener: Long)
    /** [sound] must be a direct buffer. Samples are 16 bit, or 32 bit when [float]. */
    @JvmStatic external fun feed(listener: Long, sound: ByteBuffer, offset: Int, size: Int, rate: Int, channels: Int, float: Boolean): Boolean
    @JvmStatic external fun take(listener: Long): ByteArray?
    @JvmStatic external fun align(levels: ByteArray, starts: IntArray, ends: IntArray, talk: BooleanArray): IntArray?
}
