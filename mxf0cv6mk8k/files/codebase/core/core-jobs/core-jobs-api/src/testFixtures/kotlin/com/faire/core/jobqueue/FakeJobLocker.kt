package com.faire.core.jobqueue

import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.time.Duration

/**
 * A fake implementation of [JobLocker] that can be used in tests to simulate acquiring and not acquiring locks.
 */
@Singleton
class FakeJobLocker @Inject constructor() : JobLocker {
    private val lockRefresher: FakeLockRefresher = FakeLockRefresher()

    var reasonForNotAcquiringLock: String? = null

    override fun getLockAndDoWork(
        lockName: String,
        lockDuration: Duration,
        handleNotAcquired: (String) -> JobRun,
        work: (JobLocker.LockRefresher) -> JobRun,
    ): JobRun {
        return if (reasonForNotAcquiringLock == null) {
            work(lockRefresher)
        } else {
            handleNotAcquired(reasonForNotAcquiringLock!!)
        }
    }
}

private class FakeLockRefresher : JobLocker.LockRefresher {
    override fun refreshLockOrThrow() {}
}
