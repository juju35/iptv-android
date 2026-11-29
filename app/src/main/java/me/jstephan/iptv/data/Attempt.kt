package me.jstephan.iptv.data

import kotlin.coroutines.cancellation.CancellationException

/** [runCatching] for coroutines: a cancellation is passed on, not taken for a failure. */
inline fun <T> attempt(block: () -> T): Result<T> = runCatching(block).onFailure { if (it is CancellationException) throw it }
