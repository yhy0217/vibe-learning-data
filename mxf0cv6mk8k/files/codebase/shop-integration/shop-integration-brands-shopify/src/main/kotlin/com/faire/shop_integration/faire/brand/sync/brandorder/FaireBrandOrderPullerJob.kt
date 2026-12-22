package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.loopPagesByCursor
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandOrderPersistor
import com.faire.shop_integration.faire.brand.order_match.BrandOrderMatcher
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.ORDER
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PULL
import com.faire.shop_integration.util.maxOfNullable
import com.faire.shop_integration.util.toBasicIso8601
import com.faire.syncjobs.jobs.SyncJob
import com.faire.syncjobs.jobs.SyncJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

internal data class FaireBrandOrderPullerJob(
    override val identifierToken: Token<BRAND>,
    override val syncAll: Boolean = false,
) : SyncJob<BRAND>

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class FaireBrandOrderPullerJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val timestampIteratorManager: TimestampIteratorManager,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val faireBrandOrderPersistor: FaireBrandOrderPersistor,
    private val clock: Clock,
    private val brandLinkScoping: BrandLinkScoping,
    private val brandOrderMatcher: BrandOrderMatcher,
    private val faireBrandOrderPullerService: FaireBrandOrderPullerService,
    @Named("faireBrandOrderPullerPageSize") private val pageSize: Long,
) : SyncJobHandler<BRAND, FaireBrandOrderPullerJob>(
    syncConfig = FaireBrandOrderPullerConfig,
) {
    override fun handleSyncJob(job: FaireBrandOrderPullerJob, lockRefresher: JobLocker.LockRefresher): JobRun {
        val brandToken = brandLinkScoping.faireBrandToken

        val syncStartedAt = clock.currentInstant()
        val updatedAtMin = if (job.syncAll) {
            getInitialSyncTime()
        } else {
            maxOfNullable(timestampIteratorManager.getNextMinTime(job, syncConfig.uniqueIdentifierName), getInitialSyncTime())
        }
        val brandContactedAtMinString = syncStartedAt
            .minus(FaireBrandOrderPullerConfig.FAIRE_BRAND_ORDER_PULL_BRAND_CONTACTED_AT_HISTORY)
            .toBasicIso8601()

        getBrandOrdersWithCursorPagination(
            brandToken = brandToken,
            updatedAtMinString = updatedAtMin?.toBasicIso8601(),
            brandContactedAtMinString = brandContactedAtMinString,
            job = job,
            lockRefresher = lockRefresher,
        )
        brandOrderMatcher.matchAllExistingOrdersForBrand(
            updatedAfter = syncStartedAt.minus(FaireBrandOrderPullerConfig.FAIRE_BRAND_ORDER_PULL_HISTORY),
        )

        return JobRun.done()
    }

    private fun getInitialSyncTime(): Instant {
        return clock.currentInstant().minus(FaireBrandOrderPullerConfig.FAIRE_BRAND_ORDER_PULL_HISTORY)
    }

    private fun getBrandOrdersWithCursorPagination(
        brandToken: Token<BRAND>,
        updatedAtMinString: String?,
        brandContactedAtMinString: String?,
        job: FaireBrandOrderPullerJob,
        lockRefresher: JobLocker.LockRefresher,
    ) {
        loopPagesByCursor(runAfterEachPage = lockRefresher::refreshLockOrThrow) { cursor ->
            val response = try {
                brandFaireInternalClient.getBrandOrdersForBrandWithCursor(
                    requestedLimit = if (cursor == null) pageSize.toInt() else null,
                    cursorString = cursor,
                    brandToken = brandToken,
                    createdAtMin = null,
                    updatedAtMin = if (cursor == null) updatedAtMinString else null,
                    brandContactedAtMin = if (cursor == null) brandContactedAtMinString else null,
                )
            } catch (e: ApiFailureException) {
                return@loopPagesByCursor null
            }

            val orders = response.brandOrders

            emitBrandOrdersMetrics(orders.size)
            faireBrandOrderPullerService.pullMissingProductsInOrders(orders)

            // Use chunks to strike balance between moving timestamp iterator forward every order and every page
            for (orderChunk in orders.chunked(10)) {
                val maxUpdatedAt = orderChunk.mapNotNull { order ->
                    transactor.callPrimary { session ->
                        faireBrandOrderPersistor.saveBrandOrder(session, brandToken, order)?.faire_updated_at
                    }
                }.maxOrNull()
                if (maxUpdatedAt != null) {
                    timestampIteratorManager.setForwardWithLag(job, syncConfig.uniqueIdentifierName, maxUpdatedAt)
                } else {
                    logger.error {
                        "Unable to get maxUpdatedAt when persisting product chunk" +
                            "[brandToken=$brandToken] " +
                            "[orderTokens=${orderChunk.map { it.token }}]"
                    }
                }
            }

            response.nextPageCursor
        }
    }

    private fun emitBrandOrdersMetrics(ordersSize: Int) {
        SynchronizationMetric.record(
            value = ordersSize,
            labels = SynchronizationMetric.getSyncLabelsForFaire(
                dataStream = ORDER,
                direction = PULL,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = brandLinkScoping.posSource,
            ),
        )
    }
}
