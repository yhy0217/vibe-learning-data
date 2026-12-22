package com.faire.catalogs.bulk_products.images

import com.faire.core.executors.FaireExecutors
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private const val EXECUTOR_NAME = "photo-uploads-copier"

/**
 * Copies the photos a mapper job picked for a run, at most [PhotoUploads.MAX_PARALLEL_COPIES] at a time for each
 * call, so one job's copy never waits behind another job's.
 *
 * Each copy is caught on its own: a thrown copy would fail the mapper job, and after three attempts the job would
 * dead-letter and fail the whole run over one photo. An interrupt is not a failure: the job consumer interrupts a job
 * that runs past its 3,600 s execution timeout and redelivers it, so the interrupt ends the copy and is rethrown.
 */
@Singleton
class PhotoUploadsCopier @Inject internal constructor(
    faireExecutors: FaireExecutors,
    private val clock: Clock,
) {
    private val executor = faireExecutors.newVirtualThreadPerTaskExecutor(threadNamePrefix = EXECUTOR_NAME)

    /**
     * Runs [copy] for each of [photos] and starts none at or after [deadline]; copies already started finish.
     *
     * @throws InterruptedException when the calling thread or a copy is interrupted. The copies still running are
     *   cancelled, and no counts are returned because the job attempt is ending.
     */
    fun <T> copyAll(photos: List<T>, deadline: Instant, copy: (T) -> Unit): PhotoCopyCounts {
        val inFlight = Semaphore(PhotoUploads.MAX_PARALLEL_COPIES)
        val copied = AtomicInteger()
        val failed = AtomicInteger()
        val firstFailure = AtomicReference<Exception>()
        val futures = mutableListOf<Future<*>>()
        try {
            for (photo in photos) {
                inFlight.acquire()
                if (!clock.currentInstant().isBefore(deadline)) {
                    inFlight.release()
                    break
                }
                futures += executor.submit {
                    try {
                        copyOne(photo, copy, copied, failed, firstFailure)
                    } finally {
                        inFlight.release()
                    }
                }
            }
            awaitAll(futures)
        } catch (e: InterruptedException) {
            for (future in futures) {
                future.cancel(true)
            }
            throw e
        }
        return PhotoCopyCounts(
            copied = copied.get(),
            failed = failed.get(),
            skippedForTime = photos.size - futures.size,
            firstFailure = firstFailure.get(),
        )
    }

    /**
     * An exception thrown after the thread was interrupted is the interrupt surfacing through the S3 client, not a
     * failed copy, so it is rethrown as an [InterruptedException] instead of being counted.
     */
    private fun <T> copyOne(
        photo: T,
        copy: (T) -> Unit,
        copied: AtomicInteger,
        failed: AtomicInteger,
        firstFailure: AtomicReference<Exception>,
    ) {
        try {
            copy(photo)
            copied.incrementAndGet()
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            if (Thread.interrupted()) throw InterruptedException("Interrupted while copying a photo upload")
            failed.incrementAndGet()
            firstFailure.compareAndSet(null, e)
        }
    }

    private fun awaitAll(futures: List<Future<*>>) {
        for (future in futures) {
            try {
                future.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        }
    }
}

/**
 * How one run's copy ended. Every photo handed to [PhotoUploadsCopier.copyAll] is counted exactly once, as copied,
 * failed or skipped for time, so the mapper's summary line accounts for all of them.
 *
 * @property failed Copies that threw. They are counted rather than thrown because a thrown copy would fail the job,
 *   and after three attempts dead-letter and fail the run.
 * @property skippedForTime Photos never started because the deadline had passed.
 * @property firstFailure The first failed copy's exception, so the summary line can carry one stack trace without
 *   logging every photo; null when nothing failed.
 */
data class PhotoCopyCounts(
    val copied: Int,
    val failed: Int,
    val skippedForTime: Int,
    val firstFailure: Exception? = null,
)
