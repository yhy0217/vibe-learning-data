package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.ModuleReorg
import com.faire.shop_integration.ModuleReorgTarget
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

private const val SHOPIFY_REQUESTS_PER_SECOND_LIMIT = 2L

@ModuleReorg(ModuleReorgTarget.SHOP_INTEGRATION_SHOPIFY_COMMON)
internal data class ValidateShopifyDbPosProductsJob(
    override val identifierToken: Token<RETAILER_POS_LINK>,
) : TokenContextJob<RETAILER_POS_LINK>

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
@ModuleReorg(ModuleReorgTarget.SHOP_INTEGRATION_SHOPIFY_COMMON)
internal class ValidateShopifyDbPosProductsJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val posLinkScoping: PosLinkScoping,
    private val shopifyDbPosProductValidator: ShopifyDbPosProductValidator,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ValidateShopifyDbPosProductsJob>() {
    override fun handleInTokenScope(job: ValidateShopifyDbPosProductsJob): JobRun {
        val dbPosProductIds = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findActiveIdsToImportByPosLink(session, posLinkScoping.posLinkId)
        }
        for ((index, dbPosProductId) in dbPosProductIds.withIndex()) {
            shopifyDbPosProductValidator.validateAndPostProductResourceFeedback(
                posLinkToken = posLinkScoping.posLinkToken,
                dbPosProductId = dbPosProductId,
                delaySeconds = index / SHOPIFY_REQUESTS_PER_SECOND_LIMIT,
            )
        }
        logger.info("Validating ${dbPosProductIds.size} Shopify pos products for ${posLinkScoping.posLinkToken}")

        return JobRun.done()
    }
}
