package com.faire.test.shop_integration.jobs

import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import kotlin.time.Duration

internal class FakeLosingJobLocker(private val delegate: JobLocker) : JobLocker by delegate {
    override fun getLockAndDoWork(
        lockName: String,
        lockDuration: Duration,
        handleNotAcquired: (String) -> JobRun,
        work: (JobLocker.LockRefresher) -> JobRun,
    ): JobRun {
        delegate.getLockAndDoWork(lockName, lockDuration, handleNotAcquired, work)
        return JobRun.abort("Lock was lost after executing work")
    }
}
