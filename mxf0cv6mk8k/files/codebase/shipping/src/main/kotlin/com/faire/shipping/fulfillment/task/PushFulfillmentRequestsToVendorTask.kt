package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val JOB_BATCH_SIZE = 100

/**
 * Scheduled task that finds fulfillment requests ready to push to vendor and publishes jobs.
 *
 * A request is ready when its startFulfillmentAt timestamp is in the past and it hasn't
 * been pushed yet (pushStatus = NOT_PUSHED).
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PushFulfillmentRequestsToVendorTask @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val pushCandidates: FulfillmentRequestPushCandidates,
) : Task {
    override fun doWork() {
        val now = clock.currentDateTime()

        val fulfillmentRequestTokens = transactor.callReplicaReadOnly { session ->
            pushCandidates.findTokens(session, now)
        }

        if (fulfillmentRequestTokens.isEmpty()) {
            return
        }

        val jobs = fulfillmentRequestTokens.map { PushFulfillmentRequestToVendorJob(it) }
        jobs.chunked(JOB_BATCH_SIZE).forEach { batch ->
            jobPublisher.publishInBatch(batch)
        }

        logger.info(
            "Published fulfillment request push to vendor jobs",
            mapOf("totalRequests" to fulfillmentRequestTokens.size),
        )
    }
}

internal fun interface FulfillmentRequestPushCandidates {
    fun findTokens(session: ReadSession, now: DateTime): List<Token<FULFILLMENT_REQUEST>>
}
