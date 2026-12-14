package app.nonnawatch.family.data

import com.google.android.gms.tasks.Task
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Waits for a Google Play services [Task] (Firebase sign-in and saving, ML Kit, location) without
 * blocking: the coroutine sleeps until the task is done, then gets its result or its error. A few
 * lines here instead of one more library.
 */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { waiting ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> waiting.resumeWithException(error)
            task.isCanceled -> waiting.cancel()
            else -> waiting.resume(task.result)
        }
    }
}
