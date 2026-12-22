package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider

/**
 * Provides a no-op SessionDataProvider for job tests.
 * Use this module when using FairePersistenceTestRule with AmazonSqsTestModule(installNoOpJobDependencies = false).
 *
 * FairePersistenceTestRule provides WriteModeAdjudicator but not SessionDataProvider,
 * so this module fills that gap for job tests that need both.
 */
object TestSessionDataProviderForJobsModule : KAbstractModule() {
    override fun configure() {
        bind(SessionDataProvider::class.java).to(NoOpSessionDataProvider::class.java)
    }
}
