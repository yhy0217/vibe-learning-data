package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.catalogs.web_bridge.api.WebBridgeProductData
import com.faire.catalogs.web_bridge.api.WebBridgeProductDataProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Implementation of [WebBridgeProductDataProvider] that joins data from two DynamoDB tables:
 * - Parser output table (product data from web scraping)
 * - Entity resolution table (match results against existing Faire products)
 *
 * This is the current implementation that will be replaced in the future by a single-table
 * provider once parser and entity resolution data are unified.
 */
@Singleton
@TagProductArea(ProductArea.WEB_BRIDGE)
class JoiningWebBridgeProductDataProvider @Inject internal constructor(
    private val parserDataProvider: WebBridgeParserDataProvider,
    private val entityResolutionDataProvider: WebBridgeEntityResolutionDataProvider,
) : WebBridgeProductDataProvider {

    override fun getProductsForBrand(
        brandToken: Token<BRAND>,
        canonicalCrawlToken: String?,
        entityResolutionCreatedAfter: DateTime?,
    ): List<WebBridgeProductData> {
        // Fetch parser data
        val parserProducts = parserDataProvider.queryByBrandToken(brandToken)
        if (parserProducts.isEmpty()) {
            return listOf()
        }

        // Fetch entity resolution data and index by pageOptionToken
        val entityResolutions = if (entityResolutionCreatedAfter != null) {
            entityResolutionDataProvider.queryByBrandTokenCreatedAfter(
                brandToken,
                entityResolutionCreatedAfter,
            )
        } else {
            entityResolutionDataProvider.queryByBrandToken(brandToken)
        }.associateBy { it.pageOptionToken }

        // Join and filter by canonicalCrawlToken if provided
        return parserProducts
            .filter { parser ->
                canonicalCrawlToken == null || parser.canonicalCrawlToken == canonicalCrawlToken
            }
            .map { parser ->
                WebBridgeProductData.from(
                    brandToken = brandToken,
                    parserData = parser,
                    entityResolution = entityResolutions[parser.sortKey],
                )
            }
    }

    override fun getProductsByPageOptionTokens(
        brandToken: Token<BRAND>,
        pageOptionTokens: List<String>,
    ): List<WebBridgeProductData> {
        if (pageOptionTokens.isEmpty()) {
            return listOf()
        }

        // Fetch parser data for the specified tokens
        val parserProducts = parserDataProvider.queryByBrandTokenAndPageOptionTokens(
            brandToken = brandToken,
            pageOptionTokens = pageOptionTokens,
        ).associateBy { it.sortKey }

        // Fetch entity resolution data for the same tokens
        val entityResolutionKeys = pageOptionTokens.map { pageOptionToken ->
            WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, pageOptionToken)
        }
        val entityResolutions = entityResolutionDataProvider.loadFromDynamo(entityResolutionKeys)

        // Join the data
        return parserProducts.map { (pageOptionToken, parser) ->
            val erKey = WebBridgeEntityResolutionDataProvider.EntityResolutionKey(brandToken, pageOptionToken)
            WebBridgeProductData.from(
                brandToken = brandToken,
                parserData = parser,
                entityResolution = entityResolutions[erKey],
            )
        }
    }
}
