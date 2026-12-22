package com.faire.core.jobqueue

import com.faire.cluster.lock.LockAcquisitionResult
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration

@Singleton
internal class RealJobLocker @Inject private constructor(
    private val clock: Clock,
    private val refreshableGlobalLock: RefreshableGlobalLock,
) : JobLocker {
    override fun getLockAndDoWork(
        lockName: String,
        lockDuration: Duration,
        handleNotAcquired: (String) -> JobRun,
        work: (JobLocker.LockRefresher) -> JobRun,
    ): JobRun {
        val lockAcquisitionTimedResult = clock.timeAction {
            refreshableGlobalLock.tryAcquire(
                lockName = lockName,
                lockDuration = lockDuration,
                runnable = { lockRefresher -> work(RealLockRefresher(lockRefresher)) },
            )
        }

        val duration = lockAcquisitionTimedResult.duration
        return when (val lockAcquisitionResult = lockAcquisitionTimedResult.result) {
            is LockAcquisitionResult.Held -> lockAcquisitionResult.runnableResult
            is LockAcquisitionResult.NotAcquired -> handleNotAcquired("Unable to acquire lock $lockName")
            is LockAcquisitionResult.Expired -> JobRun.abort(
                "Lock for $lockName expired after ${duration.toMillis()} millis. " +
                    "Consider increasing the lock hold duration above $lockDuration",
            )
            is LockAcquisitionResult.Taken -> JobRun.abort(
                "Lock for $lockName was lost after ${duration.toMillis()} millis.",
            )
        }
    }

    private class RealLockRefresher(
        private val globalLockRefresher: RefreshableGlobalLock.LockRefresher,
    ) : JobLocker.LockRefresher {
        override fun refreshLockOrThrow() {
            globalLockRefresher.refreshLockOrThrow()
        }
    }
}
