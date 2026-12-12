package app.milaffat.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Kör [block] på huvudtråden. Används i LaunchedEffect som läser något på en annan tråd
 * och sedan sätter Compose-tillstånd: tillståndet sätts då alltid på huvudtråden.
 */
suspend fun onMain(block: suspend CoroutineScope.() -> Unit) = withContext(Dispatchers.Main.immediate, block)
