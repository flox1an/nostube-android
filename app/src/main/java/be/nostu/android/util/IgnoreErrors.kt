package be.nostu.android.util

/** Runs a best-effort [block], intentionally discarding any thrown [Throwable]. */
internal inline fun ignoringErrors(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // Intentionally ignored: callers treat the operation as best-effort.
    }
}
