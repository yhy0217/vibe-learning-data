package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule

/**
 * Overrides [TestJobProcessor] to [SynchronousTestJobProcessor], for test classes that must not
 * let any job run on [ExecutorTestJobProcessor]'s background thread pool.
 *
 * Install via `addOverrideModules(TestSynchronousJobProcessorModule)` on a test's
 * [com.faire.test.FaireBackendTestRule.Builder]. This matters for classes whose injector is
 * cached across test methods (the default, or explicitly via a shared-injector annotation) and
 * that also bind a job handler doing real DB writes: [ExecutorTestJobProcessor] is a `@Singleton`
 * that outlives an individual test method under that caching, so a job enqueued by one method can
 * still be running on its pool when the next method's scenario setup starts, racing that setup's
 * own database state. Forcing [SynchronousTestJobProcessor] removes the pool entirely, so job
 * handling always completes on the calling thread before the publishing call returns.
 */
object TestSynchronousJobProcessorModule : KAbstractModule() {
    override fun configure() {
        bind<TestJobProcessor>().to<SynchronousTestJobProcessor>()
    }
}
