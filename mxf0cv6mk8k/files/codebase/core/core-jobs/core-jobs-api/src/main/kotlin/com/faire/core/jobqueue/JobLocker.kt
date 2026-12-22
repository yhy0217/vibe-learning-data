package com.faire.core.jobqueue

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * A JobLocker is a mechanism to ensure that only one instance of a job is running at a time.
 * This is useful for jobs that are not idempotent and should not be run concurrently.
 *
 * The JobLocker is responsible for acquiring a lock, doing some work, and releasing the lock.
 *
 * The work is done in a lambda that takes a [LockRefresher] as an argument which can be used to refresh the lock as
 * needed to prevent it from expiring if the work may take longer than the lock duration parameter.
 *
 * If a previous job is still running, the [handleNotAcquired] function is called to determine the job result. This
 * could also happen if a previous job was killed before it could release the lock.
 */
interface JobLocker {
    fun getLockAndDoWork(
        lockName: String,
        lockDuration: Duration = DEFAULT_LOCK_DURATION,
        handleNotAcquired: (String) -> JobRun = ::handleNotAcquired,
        work: (LockRefresher) -> JobRun,
    ): JobRun

    /**
     * Provides a function to refresh the lock for this job.
     * Call it between long-running operations to prevent the lock from expiring and do not catch the thrown exception to
     * respect losing the lock.
     */
    fun interface LockRefresher {
        fun refreshLockOrThrow()
    }

    companion object {
        val DEFAULT_LOCK_DURATION: Duration = 10.minutes

        fun handleNotAcquired(reason: String): JobRun {
            return JobRun.skip(reason)
        }
    }
}
