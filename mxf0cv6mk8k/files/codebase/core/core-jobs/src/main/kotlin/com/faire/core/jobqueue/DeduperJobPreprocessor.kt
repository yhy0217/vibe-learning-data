package com.faire.core.jobqueue

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class DeduperJobPreprocessor<J : MqJob> @Inject internal constructor() : JobsPendingPublishPreprocessor<J> {
    override fun prepublish(jobs: List<JobWithDelay<J>>): List<JobWithDelay<J>> {
        return jobs.distinct()
    }
}
