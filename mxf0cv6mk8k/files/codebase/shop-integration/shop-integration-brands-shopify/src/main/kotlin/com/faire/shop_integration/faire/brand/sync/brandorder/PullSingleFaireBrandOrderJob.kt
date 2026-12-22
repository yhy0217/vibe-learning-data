package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandOrderPersistor
import com.faire.shop_integration.faire.brand.order_match.BrandOrderMatcher
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.ORDER
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PULL
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.time.Duration.Companion.seconds

private val SYNCHRONIZE_LOCK_DURATION_MAX = 16.seconds

/**
 * Publish this job when a specific order must be synchronized from Faire. This generally should be published when we
 * receive an event that the order has changed.
 */
internal data class PullSingleFaireBrandOrderJob(
    override val identifierToken: Token<BRAND>,
    val brandOrderToken: Token<BRAND_ORDER>,
    val splitBrandOrderToken: Token<BRAND_ORDER>?,
) : TokenContextJob<BRAND> {
    @VisibleForTesting
    val lockName: String = "${javaClass.simpleName}::$identifierToken::$brandOrderToken"
}

@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
@Singleton
internal class PullSingleFaireBrandOrderJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val faireBrandOrderPersistor: FaireBrandOrderPersistor,
    private val faireBrandOrderPullerService: FaireBrandOrderPullerService,
    private val jobPublisher: JobPublisher,
    private val brandOrderMatcher: BrandOrderMatcher,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobLocker: JobLocker,
) : TokenScopedJobHandler<BRAND, PullSingleFaireBrandOrderJob>() {

    override fun handleInTokenScope(job: PullSingleFaireBrandOrderJob): JobRun {
        return jobLocker.getLockAndDoWork(job.lockName, SYNCHRONIZE_LOCK_DURATION_MAX) {
            handleAfterAcquiringLock(job)
        }
    }

    private fun handleAfterAcquiringLock(job: PullSingleFaireBrandOrderJob): JobRun {
        val externalOrder = brandFaireInternalClient.getBrandOrder(job.brandOrderToken).brandOrder
        val splitOrder = job.splitBrandOrderToken?.let { brandFaireInternalClient.getBrandOrder(it).brandOrder }
        val brandToken = brandLinkScoping.faireBrandToken

        publishInventoryResyncJobsForCanceledOrders(listOfNotNull(externalOrder, splitOrder), brandToken)

        // Orders with null brandContactedAt should not be pulled, as saveBrandOrder will fail
        if (externalOrder?.brandContactedAt == null) {
            return JobRun.skip()
        }

        val orderMatches = mutableListOf<Id<DbFaireBrandOrderMatch>>()

        emitSingleBrandOrdersMetrics()
        faireBrandOrderPullerService.pullMissingProductsInOrders(listOfNotNull(externalOrder, splitOrder))

        // Persist and match orders
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            val dbBrandOrder = faireBrandOrderPersistor.saveBrandOrder(session, brandToken, externalOrder)

            if (dbBrandOrder != null) {
                orderMatches.add(brandOrderMatcher.createIfMissing(session, dbBrandOrder, dbBrandLink).id)
            }

            splitOrder?.let { internalBrandOrder ->
                val dbBrandOrderSplit = faireBrandOrderPersistor.saveBrandOrder(session, brandToken, internalBrandOrder)

                if (dbBrandOrderSplit != null) {
                    orderMatches.add(brandOrderMatcher.createIfMissing(session, dbBrandOrderSplit, dbBrandLink).id)
                }
            }
        }

        val brandLinkToken = brandLinkScoping.brandLinkToken

        // Publish event jobs indicating that matches have been changed
        jobPublisher.publishInBatch(
            orderMatches.map { FaireBrandOrderMatchChangedEventJob(brandLinkToken, it) },
        )

        return JobRun.done()
    }

    private fun publishInventoryResyncJobsForCanceledOrders(
        orders: List<InternalBrandOrder>,
        brandToken: Token<BRAND>,
    ) {
        val resyncJobs = orders
            .filter { it.isCanceledBeforeProcessing() }
            .map { order ->
                ResyncFaireBrandInventoryOnOrderCancellationJob(
                    identifierToken = brandToken,
                    brandOrderToken = order.token!!.toToken(),
                    faireProductOptionTokens = order.items.mapNotNull { it.productOptionToken?.toToken() },
                )
            }

        if (resyncJobs.isNotEmpty()) {
            jobPublisher.publishInBatch(resyncJobs)
        }
    }

    private fun InternalBrandOrder.isCanceledBeforeProcessing(): Boolean {
        return this.state == BrandOrder.State.CANCELED && this.processingAt == null
    }

    private fun emitSingleBrandOrdersMetrics() {
        SynchronizationMetric.increment(
            labels = SynchronizationMetric.getSyncLabelsForFaire(
                dataStream = ORDER,
                direction = PULL,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = brandLinkScoping.posSource,
            ),
        )
    }
}
