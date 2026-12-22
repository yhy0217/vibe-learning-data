package com.faire.misk.jobs

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.core.JobPublishServicePublishJobBlockingServer
import com.faire.misk.core.PublishJobRequest
import com.faire.misk.core.PublishJobResponse
import com.google.gson.Gson
import com.google.gson.JsonParseException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.AWS_INFRA)
internal class JobPublishAction @Inject constructor(
    private val queueConfigs: MutableMap<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val jobPublisher: JobPublisher,
    private val gson: Gson,
) : WebAction,
    JobPublishServicePublishJobBlockingServer {

    @BackendAccess
    @DoNotLogRequest
    override fun PublishJob(request: PublishJobRequest): PublishJobResponse {
        val queueName = requireRequestNotNull(request.queue) { "queue is required" }
        val jobJson = requireRequestNotNull(request.jobJson) { "jobJson is required" }

        val jobClass = queueConfigs.entries.firstOrNull { it.value.queueName == queueName }?.key
            ?: throw notFound(message = "$queueName not found")

        val job = try {
            gson.fromJson(jobJson, jobClass)
        } catch (e: JsonParseException) {
            throw badRequest(message = e.message)
        }

        jobPublisher.publish(job)

        return PublishJobResponse()
    }
}
