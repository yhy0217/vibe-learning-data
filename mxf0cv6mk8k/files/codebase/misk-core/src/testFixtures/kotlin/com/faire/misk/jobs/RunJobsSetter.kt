package com.faire.misk.jobs

import com.faire.core.inject.getInstance
import com.faire.jobqueue.TestJobPublisher
import com.faire.test.RunJobs
import com.google.inject.Injector
import jakarta.inject.Inject
import misk.testing.retrieve
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

class RunJobsSetter @Inject constructor() : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        val runJobsAnnotation = context.testMethod.get().getAnnotation(RunJobs::class.java)
        val injector = context.retrieve<Injector>("injector")
        injector.getInstance<TestJobPublisher>().runJobs(
            shouldRunJobs = runJobsAnnotation != null,
            optInJobCategories = runJobsAnnotation?.optInJobCategories?.toList() ?: listOf(),
        )
    }
}
