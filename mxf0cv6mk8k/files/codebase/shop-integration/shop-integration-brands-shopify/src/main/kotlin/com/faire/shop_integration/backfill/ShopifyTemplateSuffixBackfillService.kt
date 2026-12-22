package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductTemplateSuffixClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyProductTemplateSuffix
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductTemplateSuffixPersistor
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

@YawnProjection
internal data class TemplateSuffixBackfillProduct(
    val posProductId: Id<DbPosProduct>,
    val productExternalId: String,
    val posLinkId: Id<DbPosLink>,
    val posLinkToken: Token<RETAILER_POS_LINK>,
)

@Singleton
internal class ShopifyTemplateSuffixBackfillService @Inject constructor(
    private val transactor: Transactor,
    private val posLinkScoping: PosLinkScoping,
    private val templateSuffixClient: ShopifyGraphQLProductTemplateSuffixClient,
    private val templateSuffixPersistor: ShopifyProductTemplateSuffixPersistor,
) {
    fun backfillForProductsInPosLink(
        posLinkToken: Token<RETAILER_POS_LINK>,
        products: List<TemplateSuffixBackfillProduct>,
    ): Int {
        val posCredentials = findPosCredentials(posLinkToken) ?: return 0
        var savedProductCount = 0
        for (productsChunk in products.chunked(ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS)) {
            val templateSuffixes = fetchTemplateSuffixes(posCredentials, posLinkToken, productsChunk) ?: continue
            savedProductCount += saveTemplateSuffixes(productsChunk, templateSuffixes)
        }
        return savedProductCount
    }

    private fun findPosCredentials(posLinkToken: Token<RETAILER_POS_LINK>): PosCredentials? {
        return try {
            posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) { posLinkScoping.posCredentials }
        } catch (e: PosLinkNotFoundException) {
            logger.warn(
                message = "Skipping the template suffix backfill for a link that is no longer active",
                metadata = mapOf("posLinkToken" to posLinkToken),
                throwable = e,
            )
            null
        }
    }

    private fun fetchTemplateSuffixes(
        posCredentials: PosCredentials,
        posLinkToken: Token<RETAILER_POS_LINK>,
        productsChunk: List<TemplateSuffixBackfillProduct>,
    ): List<ShopifyProductTemplateSuffix>? {
        return try {
            templateSuffixClient.getTemplateSuffixes(
                posCredentials = posCredentials,
                productExternalIds = productsChunk.map { product -> product.productExternalId },
            )
        } catch (e: ApiFailureException) {
            logFetchFailure(e, posLinkToken, productsChunk)
            null
        } catch (e: GraphQLError) {
            logFetchFailure(e, posLinkToken, productsChunk)
            null
        }
    }

    private fun logFetchFailure(
        exception: Exception,
        posLinkToken: Token<RETAILER_POS_LINK>,
        productsChunk: List<TemplateSuffixBackfillProduct>,
    ) {
        logger.error(
            throwable = exception,
            message = "Skipping template suffix backfill products that Shopify failed to return",
            metadata = mapOf(
                "posLinkToken" to posLinkToken,
                "productCount" to productsChunk.size,
                "firstProductExternalId" to productsChunk.first().productExternalId,
            ),
        )
    }

    private fun saveTemplateSuffixes(
        productsChunk: List<TemplateSuffixBackfillProduct>,
        templateSuffixes: List<ShopifyProductTemplateSuffix>,
    ): Int {
        val posProductIdByProductExternalId = productsChunk.associate { product ->
            product.productExternalId to product.posProductId
        }
        val templateSuffixByPosProductId = templateSuffixes.mapNotNull { templateSuffix ->
            posProductIdByProductExternalId[templateSuffix.productExternalId]?.let { posProductId ->
                posProductId to templateSuffix.templateSuffix
            }
        }.toMap()
        if (templateSuffixByPosProductId.isEmpty()) return 0

        return transactor.callPrimary { session ->
            val dbPosProducts = session.get<DbPosProduct>(templateSuffixByPosProductId.keys)
            for (dbPosProduct in dbPosProducts) {
                templateSuffixPersistor.saveTemplateSuffix(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    templateSuffix = templateSuffixByPosProductId.getValue(dbPosProduct.id),
                )
            }
            dbPosProducts.size
        }
    }
}
