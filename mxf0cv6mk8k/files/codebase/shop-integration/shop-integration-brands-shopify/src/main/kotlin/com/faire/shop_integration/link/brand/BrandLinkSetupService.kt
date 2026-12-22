package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.syncpos.SyncIntegrationLinkProvider
import jakarta.inject.Inject

private const val DEFAULT_FAIRE_CATEGORY_NAME = "Faire"
private const val ORDER_MATCH_CLONE_BATCH_SIZE = 50

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

internal class BrandLinkSetupService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler,
    private val brandOrderMatchFactory: DbFaireBrandOrderMatch.Factory,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val syncIntegrationLinkProvider: SyncIntegrationLinkProvider,
) {

    fun markInitialSetupStarted() {
        transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).advanceSetupStage(BrandLinkSetupStage.STARTED)
        }
    }

    fun markInitialSetupCompleted() {
        transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).advanceSetupStage(BrandLinkSetupStage.COMPLETED)
        }
    }

    fun pullInitialDataFromPos() {
        val shouldExecuteStep = transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).advanceSetupStage(BrandLinkSetupStage.PULLING_FROM_POS)
        }
        if (!shouldExecuteStep) {
            return
        }

        logger.info { "Pulling initial data from ${brandLinkScoping.posType}" }
        syncIntegrationLinkProvider.getLink(brandLinkScoping.posLinkToken).initialSetup(DEFAULT_FAIRE_CATEGORY_NAME)
    }

    fun pullInitialDataFromFaireAndCopyOrderMatchesToNewLink(brandToken: Token<BRAND>, newBrandLinkId: Id<DbBrandLink>) {
        val shouldExecuteStep = transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).advanceSetupStage(BrandLinkSetupStage.PULLING_FROM_FAIRE)
        }
        if (!shouldExecuteStep) {
            return
        }

        logger.info { "Pulling initial data from Faire." }
        faireBrandProductPullerJobHandler.handleInTokenScope(FaireBrandProductPullerJob(brandToken))
        logger.info { "Copying order matches to the new brand link" }

        val brandOrderIdsToClone = transactor.callPrimaryReadOnly { session ->
            // Get brand orders for this brand that don't have a brand order match for the new brand link
            val allBrandOrderIdsForBrand = FaireBrandOrderQueries.findOrderIdsByBrandToken(session, brandToken)
            val brandOrderIdsForNewLink = FaireBrandOrderQueries.findOrderIdsWithMatchForBrandLink(session, newBrandLinkId)
            allBrandOrderIdsForBrand - brandOrderIdsForNewLink
        }

        for (brandOrderIdChunk in brandOrderIdsToClone.chunked(ORDER_MATCH_CLONE_BATCH_SIZE)) {
            transactor.callPrimary { session ->
                val dbBrandLink = session.load(newBrandLinkId)
                for (brandOrderId in brandOrderIdChunk) {
                    val dbFaireBrandOrder = session.load(brandOrderId)
                    brandOrderMatchFactory.create(session, dbFaireBrandOrder, dbBrandLink, maxRetries = 0)
                }
            }
        }
    }

    fun runAutomaticSkuProductMatcher() {
        transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).advanceSetupStage(BrandLinkSetupStage.MATCHING)
        }
        /**
         * automatic_sku_matching setting is always TRUE for Shopify sales channel App,
         * We don't run sku matching for Non-sales-channel brands
         */
        if (brandLinkScoping.posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
            return
        }

        /**
         * We are explicitly using SKU-based matching for setting up Shopify Sales Channel brands because
         * at the time this runs, we don't have product image hashes required for entity-resolution based matching.
         */
        brandProductOptionMatcher.runAutomaticSkuMatcher(brandLinkScoping.brandLinkId)
    }

    /**
     * Unconditionally fails the setup. Only for a caller that holds the setup lock and therefore
     * owns the run it is failing.
     *
     * `FAILED` is the only stage retry and admin reset can recover from, so the owning run must be
     * able to reach it from any stage — including `COMPLETED`, which is committed before the final
     * transaction moves the link to `LINKED`.
     */
    fun markInitialSetupFailed() {
        transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).markSetupStageFailed()
        }
    }

    /**
     * Fails the setup only when the link has not already finished, returning whether it did.
     *
     * For callers that cannot prove they own the setup — today, only the dead-letter path. See
     * [BrandLinkSetupFailureGuard].
     */
    fun tryMarkInitialSetupFailed(): Boolean {
        return transactor.callPrimary { session ->
            session.load(brandLinkScoping.brandLinkId).tryMarkSetupStageFailed()
        }
    }
}
