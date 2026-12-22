package com.faire.core.jobqueue

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class JobsPendingPublishPreprocessorProvider @Inject constructor(
    queuePreprocessors: MutableMap<Class<out MqJob>, Set<JobsPendingPublishPreprocessor<out MqJob>>>,
) {
    private val queuePreprocessors by lazy {
        queuePreprocessors.mapValues { (_, preprocessors) ->
            if (preprocessors.size == 1) {
                preprocessors.single()
            } else {
                FoldingPreprocessor(preprocessors)
            }
        }
    }

    fun <J : MqJob> get(jobClass: Class<out J>): JobsPendingPublishPreprocessor<J> {
        val preprocessor = queuePreprocessors.getOrElse(jobClass) { NoopPreprocessor }
        @Suppress("UNCHECKED_CAST")
        return preprocessor as JobsPendingPublishPreprocessor<J>
    }

    private class FoldingPreprocessor(
        preprocessors: Set<JobsPendingPublishPreprocessor<out MqJob>>,
    ) : JobsPendingPublishPreprocessor<MqJob> {
        @Suppress("UNCHECKED_CAST")
        private val preprocessors = preprocessors as Set<JobsPendingPublishPreprocessor<MqJob>>
        override fun prepublish(jobs: List<JobWithDelay<MqJob>>): List<JobWithDelay<MqJob>> {
            return preprocessors.fold(jobs) { acc, preprocessor -> preprocessor.prepublish(acc) }
        }
    }

    private object NoopPreprocessor : JobsPendingPublishPreprocessor<MqJob> {
        override fun prepublish(jobs: List<JobWithDelay<MqJob>>): List<JobWithDelay<MqJob>> = jobs
    }
}
