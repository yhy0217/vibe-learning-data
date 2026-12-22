package com.faire.shop_integration.shopify_sales_channel

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.catalog.sync.ShopIntegrationCatalogSyncConsts.GET_FAIRE_PRODUCTS_MINIMUM_LIMIT
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.getProductsForBrandWithCursor
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class ShopifyProductNotPublishedOnFaireResourceFeedbackGenerator @Inject internal constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val catalogsServiceClient: CatalogsServiceClient,
) : ShopifyProductResourceFeedbackGenerator {
    override fun generate(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): List<String> {
        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForPosLink(posLinkToken)) {
            return listOf()
        }

        // feedback for multiple matches will be handled by another feedback generator
        // TODO(FD-235167): refer to the other feedback generator when it is implemented
        val faireProductToken = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            ).singleOrNull()
        } ?: return listOf()

        if (!isConfirmedNotPublishedOnFaire(faireProductToken)) {
            return listOf()
        }

        val localeKey = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findByToken(session, posLinkToken).getLocaleKey()
        }
        return listOf(
            stringTranslator.get(
                localeKey,
                key = "retailers_pos.shopify_product_feedback.product_not_published_on_faire",
            ),
        )
    }

    private fun isConfirmedNotPublishedOnFaire(faireProductToken: Token<PRODUCT>): Boolean {
        val (brandToken, mirrorLifecycleState) = transactor.callPrimaryReadOnly { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
            dbFaireProduct.brand_token to dbFaireProduct.lifecycle_state2
        }
        if (mirrorLifecycleState == Product.LifecycleState.PUBLISHED) {
            return false
        }

        val authoritativeLifecycleState = fetchAuthoritativeLifecycleState(brandToken, faireProductToken)
            ?: return false

        if (authoritativeLifecycleState != mirrorLifecycleState) {
            healMirrorLifecycleState(faireProductToken, authoritativeLifecycleState)
        }

        return authoritativeLifecycleState != Product.LifecycleState.PUBLISHED
    }

    private fun healMirrorLifecycleState(
        faireProductToken: Token<PRODUCT>,
        authoritativeLifecycleState: Product.LifecycleState,
    ) {
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, faireProductToken)
            if (dbFaireProduct.lifecycle_state2 != authoritativeLifecycleState) {
                dbFaireProduct.lifecycle_state2 = authoritativeLifecycleState
                session.update(dbFaireProduct)
            }
        }
    }

    private fun fetchAuthoritativeLifecycleState(
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
    ): Product.LifecycleState? {
        return try {
            catalogsServiceClient.getProductsForBrandWithCursor(
                brandToken = brandToken.id,
                limit = GET_FAIRE_PRODUCTS_MINIMUM_LIMIT,
                productTokens = setOf(faireProductToken.id),
                includeDeleted = true,
            ).products.singleOrNull { it.token == faireProductToken.id }?.lifecycleState
        } catch (e: ApiFailureException) {
            logger.logFailure(e, metadata = mapOf(LogMetadataKeys.PRODUCT_TOKEN to faireProductToken.id)) {
                "Failed to fetch authoritative product lifecycle state"
            }
            null
        }
    }
}
