package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.jobqueue.JobPublisher
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.order.FaireOrderEventListener
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class FaireBrandOrderUpdateListener @Inject internal constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val randoms: Randoms,
    private val settings: Settings,
) : FaireOrderEventListener {
    override fun onShippingCostUpdated(session: WriteSession, brandOrderToken: Token<BRAND_ORDER>) {
        val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, brandOrderToken)
            ?: return
        if (!settings.get(dbOrder.brand_token, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)) {
            return
        }
        val brandToken = dbOrder.brand_token
        val orderToken = dbOrder.token
        session.addPostCommitTask {
            runUpdateBrandOrderJob(brandToken, orderToken, splitBrandOrderToken = null)
        }
    }

    override fun onBrandOrderSubmitted(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderEdited(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderSplit(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderBrandContacted(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderProcessing(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderShipped(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderDelivered(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderIssueReportApproved(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    override fun onBrandOrderCanceled(session: WriteSession, brandOrder: BrandOrderEvent) {
        runUpdateBrandOrderJob(brandOrder.brandToken, brandOrder.token, brandOrder.splitBrandOrderToken)
    }

    private fun runUpdateBrandOrderJob(
        brandToken: Token<BRAND>,
        brandOrderToken: Token<BRAND_ORDER>,
        splitBrandOrderToken: Token<BRAND_ORDER>?,
    ) {
        val brandLinkToken = transactor.callReplicaReadOnly { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)
        }
        if (brandLinkToken != null) {
            val jitter = Duration.ofMillis(randoms.nextLong(1000L))
            jobPublisher.publish(
                job = PullSingleFaireBrandOrderJob(brandToken, brandOrderToken, splitBrandOrderToken),
                delay = jitter,
            )
        }
    }
}
