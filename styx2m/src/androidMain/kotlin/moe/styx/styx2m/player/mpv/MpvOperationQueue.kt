package moe.styx.styx2m.player.mpv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import moe.styx.common.util.Log
import kotlin.time.Duration.Companion.milliseconds

/**
 * Serializes blocking native [com.edde746.mpv.MpvPlayer] operations off the Android main thread.
 */
internal class MpvOperationQueue(
    private val defaultTimeoutMs: Long = 15_000L
) {
    private class Operation<T>(
        val timeoutMs: Long,
        val block: suspend () -> T,
        val deferred: CompletableDeferred<T> = CompletableDeferred()
    )

    private val lock = Any()
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<Operation<*>>(Channel.UNLIMITED)
    private var closed = false

    init {
        workerScope.launch {
            try {
                for (op in channel) {
                    executeOperation(op)
                }
            } finally {
                workerScope.cancel()
            }
        }
    }

    private suspend fun <T> executeOperation(op: Operation<T>) {
        if (op.deferred.isCancelled) return
        try {
            val result = withTimeout(op.timeoutMs.milliseconds) { op.block() }
            op.deferred.complete(result)
        } catch (error: Throwable) {
            op.deferred.completeExceptionally(error)
        }
    }

    fun launch(
        name: String,
        timeoutMs: Long = defaultTimeoutMs,
        onError: ((Throwable) -> Unit)? = null,
        block: suspend () -> Unit
    ) {
        val op = Operation(timeoutMs, block)
        val accepted = synchronized(lock) {
            if (closed) false else channel.trySend(op).isSuccess
        }
        if (!accepted) {
            op.deferred.cancel(CancellationException("MPV operation queue closed"))
            return
        }
        op.deferred.invokeOnCompletion { cause ->
            if (cause != null && cause !is CancellationException) {
                if (onError != null) {
                    onError(cause)
                } else {
                    Log.w("MPV") { "MPV operation '$name' failed: ${cause.message}" }
                }
            }
        }
    }

    suspend fun <T> run(
        timeoutMs: Long = defaultTimeoutMs,
        block: suspend () -> T
    ): T {
        val op = Operation(timeoutMs, block)
        val accepted = synchronized(lock) {
            if (closed) false else channel.trySend(op).isSuccess
        }
        if (!accepted) {
            throw CancellationException("MPV operation queue closed")
        }
        return op.deferred.await()
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            channel.close()
        }
    }
}
