package com.qomarhsn.pdfshelf.core.common

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** How much memory the system wants back (Android's trim levels, without the Android dependency). */
enum class MemoryLevel {
    /** Nothing asked; the app is in the foreground and healthy. */
    NONE,

    /** The app's UI left the screen: pixel caches are pure waste until the user returns. */
    UI_HIDDEN,

    /** The device is short on memory while the app is in the foreground. */
    RUNNING_LOW,

    /** The device is critically short; the process is a likely kill target. */
    RUNNING_CRITICAL,

    /** The app moved to the background (LRU list); survive, do not thrive. */
    BACKGROUND,

    /** The process is about to be killed if it does not release everything non-essential. */
    COMPLETE,
    ;

    companion object {
        /**
         * Maps a `ComponentCallbacks2.onTrimMemory` level. Values are Android's constants
         * (RUNNING_MODERATE 5, RUNNING_LOW 10, RUNNING_CRITICAL 15, UI_HIDDEN 20, BACKGROUND 40,
         * MODERATE 60, COMPLETE 80); unknown values map to the nearest known band.
         */
        fun fromTrimLevel(level: Int): MemoryLevel = when {
            level >= 80 -> COMPLETE
            level >= 40 -> BACKGROUND
            level == 20 -> UI_HIDDEN
            level >= 15 -> RUNNING_CRITICAL
            level >= 10 -> RUNNING_LOW
            else -> NONE
        }
    }
}

/**
 * Process-wide memory pressure signal (M8): the Application publishes the system's trim level
 * here and whoever holds pixel caches (the reader's page and tile caches) drops them, so a
 * device that is running low gets its memory back without a crash. Caches re-render on demand.
 */
object MemoryPressure {

    private val _levels = MutableSharedFlow<MemoryLevel>(extraBufferCapacity = 16)

    /** Latest trim levels, for cache owners. Nothing is replayed: a late subscriber only needs the future. */
    val levels: SharedFlow<MemoryLevel> = _levels.asSharedFlow()

    fun publish(level: MemoryLevel) {
        _levels.tryEmit(level)
    }
}
