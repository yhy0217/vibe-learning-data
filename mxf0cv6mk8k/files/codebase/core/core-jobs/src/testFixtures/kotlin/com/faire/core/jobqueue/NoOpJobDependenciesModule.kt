package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.WriteModeAdjudicator

/**
 * Provides no-op implementation of WriteModeAdjudicator required by RealJobPublisher.
 * Tests that need real WriteModeAdjudicator should not install this module and instead
 * use FairePersistenceTestRule or install WriteModeAdjudicatorModule directly.
 *
 * Note: SessionDataProvider is always provided by AmazonSqsTestModule since no test framework provides it.
 */
object NoOpJobDependenciesModule : KAbstractModule() {
    override fun configure() {
        bind(WriteModeAdjudicator::class.java).to(NoOpWriteModeAdjudicator::class.java)
    }
}
