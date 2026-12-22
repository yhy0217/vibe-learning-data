package com.faire.core.jobqueue.amazonsqs

import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Runs [AmazonSqsInitializer.tagQueues] to tag all SQS queues with the relevant service and environment names.
 *
 * These tags are used to help understand our AWS bills and don't have any effect on our services.
 */
@Singleton
@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsTaggerTask @Inject constructor(
    private val amazonSqsInitializer: AmazonSqsInitializer,
    private val env: Env,
    private val serviceName: ServiceName,
) : Task {
    override fun doWork() {
        amazonSqsInitializer.tagQueues(env.name, serviceName.serviceName)
    }
}
