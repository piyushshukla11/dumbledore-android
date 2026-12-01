package dev.dumbledore.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/** Follows a request until it finishes, emitting each change (new events, an approval to answer, the answer). */
fun DumbledoreClient.watchJob(
    jobId: String,
    pollMs: Long = 1_000,
    maxMs: Long = 10 * 60_000,
): Flow<JobView> = flow {
    var waited = 0L
    while (waited <= maxMs) {
        val view = job(jobId)
        emit(view)
        if (view.isFinished) return@flow
        delay(pollMs)
        waited += pollMs
    }
    throw ApiException(408, "Gave up waiting for the answer")
}.distinctUntilChanged()
