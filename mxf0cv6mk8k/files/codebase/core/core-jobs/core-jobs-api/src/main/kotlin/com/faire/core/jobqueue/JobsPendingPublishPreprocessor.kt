package com.faire.core.jobqueue

interface JobsPendingPublishPreprocessor<J : MqJob> {
    /**
     * Called just before publishing a list of jobs for a single queue.
     *
     * The returned list of jobs will be published instead of the original.
     *
     * Example use case: combine all jobs published during a transaction for a specific queue
     */
    fun prepublish(jobs: List<JobWithDelay<J>>): List<JobWithDelay<J>>
}
