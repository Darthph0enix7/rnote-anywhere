package com.rnote.android.engine

/** Functions of the Rust engine, see engine/crates/ink-android. They throw RuntimeException. */
internal object Native {
    init {
        System.loadLibrary("ink_android")
    }

    /** Read a .rnote file and write it again. */
    @JvmStatic
    external fun rewrite(bytes: ByteArray): ByteArray
}
