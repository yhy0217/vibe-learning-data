package com.faire.core.jobqueue

/**
 * Used in tests to process a [MqJob].
 */
interface TestJobProcessor {
    /**
     * Called to run [job] on [handlerProvider] if configured to do so via the [@RunJobs] annotation or manually set flag.
     */
    fun <T : MqJob> processJob(job: T, handlerProvider: JobHandlerProvider<T>)
}
