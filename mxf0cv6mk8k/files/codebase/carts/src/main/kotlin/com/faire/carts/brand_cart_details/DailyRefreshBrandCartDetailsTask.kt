package com.faire.carts.brand_cart_details

import app.cash.backfila.client.BackfilaManagementClient
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.createAndStartBackfill
import com.faire.carts.CartSetting.DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.carts.BrandCart.State.CHECKED_OUT
import com.faire.settings.Settings
import com.faire.tasks.Task
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Duration

/**
 * Daily task that refreshes brand cart details for carts that haven't been computed recently.
 *
 * This task runs daily and publishes [ComputeBrandCartDetailsJob] jobs for active brand carts that:
 * 1. Have existing DbBrandCartDetails records
 * 2. Have not been computed since [cartAgeThresholdMinDays] ago (if configured)
 * 3. Have been updated by the retailer within [cartAgeThresholdMaxDays] (if configured)
 *
 * All configuration is read from [DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG] and passed as backfill
 * parameters so the backfill runs with a consistent snapshot of settings.
 */
@Singleton
@TagProductArea(ProductArea.CART)
@NeverNotify
internal class DailyRefreshBrandCartDetailsTask @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val backfilaManagementClient: BackfilaManagementClient,
) : YawnExposedEntityParametrizedBackfill<DbRetailer, RETAILER, DailyRefreshBrandCartDetailsParameters>(), Task {

    override fun doWork() {
        val config = settings.get(DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG)
        if (config.enabled != true) return

        backfilaManagementClient.createAndStartBackfill<DailyRefreshBrandCartDetailsTask>(
            numThreads = 1,
            batchSize = 50,
            parameters = DailyRefreshBrandCartDetailsParameters(
                jobBatchSize = config.jobBatchSize ?: 100,
                cartAgeThresholdMinDays = config.cartAgeThresholdMinDays,
                cartAgeThresholdMaxDays = config.cartAgeThresholdMaxDays,
            ),
        )
    }

    override fun backfill(session: WriteSession, entity: DbRetailer, dryRun: Boolean) = Unit

    override fun runBatch(
        keys: List<Token<RETAILER>>,
        config: BackfillConfig<DailyRefreshBrandCartDetailsParameters>,
    ) {
        val jobBatchSize = config.parameters.jobBatchSize
        val now = clock.currentDateTime()
        val ignoreBrandCartsRecomputedSince = config.parameters.cartAgeThresholdMinDays?.let {
            now.minus(Duration.standardDays(it))
        }
        val cartAgeThresholdCutoff = config.parameters.cartAgeThresholdMaxDays?.let {
            now.minus(Duration.standardDays(it))
        }

        for (retailerToken in keys) {
            var cursor: Token<BRAND>? = null
            do {
                val brandTokens = fetchBrandTokensPage(
                    retailerToken = retailerToken,
                    cursor = cursor,
                    jobBatchSize = jobBatchSize,
                    ignoreBrandCartsRecomputedSince = ignoreBrandCartsRecomputedSince,
                    cartAgeThresholdCutoff = cartAgeThresholdCutoff,
                )
                val brandTokensToPublish = brandTokens.take(jobBatchSize)

                if (brandTokensToPublish.isEmpty()) break

                jobPublisher.publish(
                    SystemComputeBrandCartDetailsJob(
                        retailerToken = retailerToken,
                        brandTokens = brandTokensToPublish.toSet(),
                        recordDiscrepancies = true,
                    ),
                )

                cursor = brandTokens.drop(jobBatchSize).lastOrNull()
            } while (cursor != null)
        }
    }

    private fun fetchBrandTokensPage(
        retailerToken: Token<RETAILER>,
        cursor: Token<BRAND>?,
        jobBatchSize: Int,
        ignoreBrandCartsRecomputedSince: DateTime?,
        cartAgeThresholdCutoff: DateTime?,
    ): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.retailerToken, retailerToken)
                addNotEq(brandCarts.state, CHECKED_OUT)
                addOr(
                    YawnRestrictions.eq(brandCarts.hasPositiveQuantityItem, true),
                    YawnRestrictions.eq(brandCarts.hasActiveRemovalResolution, true),
                )
                if (cartAgeThresholdCutoff != null) {
                    addGt(brandCarts.lastUpdatedByRetailerAt, cartAgeThresholdCutoff)
                }

                val details = join(brandCarts.brandCartDetails)
                if (ignoreBrandCartsRecomputedSince != null) {
                    addLt(details.lastComputedAt, ignoreBrandCartsRecomputedSince)
                }

                if (cursor != null) {
                    addGe(brandCarts.brandToken, cursor)
                }

                orderAsc(brandCarts.brandToken)
                project(brandCarts.brandToken)
            }.distinct().maxResults(jobBatchSize + 1).set()
        }
    }

    override fun criteria(
        session: ReadSession,
        parameters: DailyRefreshBrandCartDetailsParameters,
    ): EntityYawnQueryBuilder<DbRetailer, *> {
        return session.createYawnCriteria(DbRetailerTable) { retailers ->
            addIsNotNull(retailers.ownerUserToken)
        }
    }
}

internal data class DailyRefreshBrandCartDetailsParameters(
    /** Number of brand tokens to include in each [ComputeBrandCartDetailsJob]. */
    val jobBatchSize: Int = 100,
    /** Minimum age threshold in days — brand carts recomputed more recently than this are skipped. */
    val cartAgeThresholdMinDays: Long? = null,
    /** Maximum age threshold in days — brand carts not updated within this duration are skipped. */
    val cartAgeThresholdMaxDays: Long? = null,
)
