package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState.LINKED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLinkTable
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductTemplateSuffixClient
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@NeverNotify
internal class ShopifyPosLinkTemplateSuffixBackfill @Inject constructor(
    private val transactor: Transactor,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val backfillService: ShopifyTemplateSuffixBackfillService,
) : YawnParameterizedBackfill<DbPosLink, ShopifyPosLinkTemplateSuffixBackfill.Params>() {
    data class Params(
        @Description("Comma-separated POS link tokens. Restricts the run to those links; empty means every link.")
        val posLinkTokens: String = "",
    ) {
        fun posLinkTokenList(): List<Token<RETAILER_POS_LINK>> {
            return posLinkTokens.split(",").mapNotNull { token ->
                token.trim().takeIf { trimmedToken -> trimmedToken.isNotEmpty() }?.toToken<RETAILER_POS_LINK>()
            }
        }
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosLink, *> {
        val posLinkTokens = config.parameters.posLinkTokenList()
        require(config.parameters.posLinkTokens.isEmpty() || posLinkTokens.isNotEmpty()) {
            "posLinkTokens must list at least one token, or be empty to run for every link"
        }

        return session.createYawnCriteria(DbPosLinkTable) { posLinks ->
            addEq(posLinks.linkState, LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            if (posLinkTokens.isNotEmpty()) {
                addIn(posLinks.token, posLinkTokens)
            }
        }
    }

    override fun runBatch(keys: List<Id<DbPosLink>>, config: BackfillConfig<Params>) {
        for (posLinkId in keys) {
            if (!productPullConfigurationProvider.shouldSyncTemplateSuffix(posLinkId)) {
                logger.info(
                    message = "Template suffix backfill skipped a link with template suffix sync disabled",
                    metadata = mapOf("posLinkId" to posLinkId),
                )
                continue
            }
            backfillProductsOfPosLink(posLinkId = posLinkId, dryRun = config.dryRun)
        }
    }

    override fun backfill(session: WriteSession, entity: DbPosLink, config: BackfillConfig<Params>) {
        error("ShopifyPosLinkTemplateSuffixBackfill processes POS links in runBatch")
    }

    private fun backfillProductsOfPosLink(posLinkId: Id<DbPosLink>, dryRun: Boolean) {
        var afterProductExternalId: String? = null
        do {
            val productsPage = transactor.callPrimaryReadOnly { session ->
                ShopifyTemplateSuffixBackfillQueries.findBackfillProductsPageForPosLink(
                    session = session,
                    posLinkId = posLinkId,
                    afterProductExternalId = afterProductExternalId,
                    maxResults = ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS,
                )
            }
            if (productsPage.isNotEmpty()) {
                if (dryRun) {
                    logger.info(
                        message = "Backfill dry run would fetch template suffix for products",
                        metadata = mapOf(
                            "posLinkToken" to productsPage.first().posLinkToken,
                            "firstProductExternalId" to productsPage.first().productExternalId,
                            "productCount" to productsPage.size,
                        ),
                    )
                } else {
                    val savedProductCount = backfillService.backfillForProductsInPosLink(
                        posLinkToken = productsPage.first().posLinkToken,
                        products = productsPage,
                    )
                    logger.info(
                        message = "Backfill fetched and saved template suffix for products",
                        metadata = mapOf(
                            "posLinkToken" to productsPage.first().posLinkToken,
                            "firstProductExternalId" to productsPage.first().productExternalId,
                            "fetchedProductCount" to productsPage.size,
                            "savedProductCount" to savedProductCount,
                        ),
                    )
                }
            }
            afterProductExternalId = productsPage.lastOrNull()?.productExternalId
        } while (productsPage.size == ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS)
    }
}
