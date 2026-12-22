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
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@NeverNotify
internal class ShopifyPosProductTemplateSuffixBackfill @Inject constructor(
    private val transactor: Transactor,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val backfillService: ShopifyTemplateSuffixBackfillService,
) : YawnParameterizedBackfill<DbPosProduct, ShopifyPosProductTemplateSuffixBackfill.Params>() {
    data class Params(
        @Description("Comma-separated POS link tokens. Restricts the run to those links' products; empty means every link.")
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
    ): EntityYawnQueryBuilder<DbPosProduct, *> {
        val posLinkTokens = config.parameters.posLinkTokenList()
        require(config.parameters.posLinkTokens.isEmpty() || posLinkTokens.isNotEmpty()) {
            "posLinkTokens must list at least one token, or be empty to run for every link"
        }

        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            val posLinks = join(posProducts.pos_link)
            addEq(posLinks.linkState, LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            if (posLinkTokens.isNotEmpty()) {
                addIn(posLinks.token, posLinkTokens)
            }
            addNotExists(
                ShopifyTemplateSuffixBackfillQueries.storedTemplateSuffixSubquery(
                    scope = this,
                    posProducts = posProducts,
                ),
            )
        }
    }

    override fun runBatch(keys: List<Id<DbPosProduct>>, config: BackfillConfig<Params>) {
        val productsByPosLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifyTemplateSuffixBackfillQueries.findBackfillProducts(session = session, posProductIds = keys)
        }.groupBy { product -> product.posLinkToken }
        for ((posLinkToken, products) in productsByPosLinkToken) {
            if (!productPullConfigurationProvider.shouldSyncTemplateSuffix(products.first().posLinkId)) {
                logger.info(
                    message = "Template suffix backfill skipped products of a link with template suffix sync disabled",
                    metadata = mapOf("posLinkToken" to posLinkToken, "productCount" to products.size),
                )
                continue
            }
            if (config.dryRun) {
                logger.info(
                    message = "Backfill dry run would fetch template suffix for products",
                    metadata = mapOf(
                        "posLinkToken" to posLinkToken,
                        "firstProductExternalId" to products.first().productExternalId,
                        "productCount" to products.size,
                    ),
                )
                continue
            }
            val savedProductCount = backfillService.backfillForProductsInPosLink(
                posLinkToken = posLinkToken,
                products = products,
            )
            logger.info(
                message = "Backfill fetched and saved template suffix for products",
                metadata = mapOf(
                    "posLinkToken" to posLinkToken,
                    "firstProductExternalId" to products.first().productExternalId,
                    "fetchedProductCount" to products.size,
                    "savedProductCount" to savedProductCount,
                ),
            )
        }
    }

    override fun backfill(session: WriteSession, entity: DbPosProduct, config: BackfillConfig<Params>) {
        error("ShopifyPosProductTemplateSuffixBackfill processes POS products in runBatch")
    }
}
