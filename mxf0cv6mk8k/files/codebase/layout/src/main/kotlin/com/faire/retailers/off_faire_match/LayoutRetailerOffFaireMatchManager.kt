package com.faire.retailers.off_faire_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.Urls.tryToParseAsHttpUrl
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_OFF_FAIRE_MATCH
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@TagProductArea(RETAILER_OFF_FAIRE_MATCH)
@Singleton
internal class LayoutRetailerOffFaireMatchManager @Inject constructor(
    private val transactor: Transactor,
    private val offFaireProductEmbeddingMatchingDynamoDataProvider: OffFaireProductEmbeddingMatchingDynamoDataProvider,
    private val blockedScraperDomainService: BlockedScraperDomainService,
) : RetailerOffFaireMatchManager {
    override fun getVectorSearchMatchedFaireProducts(
        retailerToken: Token<RETAILER>,
        fetchLimit: Int,
    ): List<Token<PRODUCT>> {
        val urls = listOfNotNull(
            getRetailerWebsiteUrl(retailerToken),
            getRetailerMatchedBusinessUrl(retailerToken),
        ).filterNot { blockedScraperDomainService.isBlockedDomain(it.toString()) }
        if (urls.isEmpty()) return listOf()
        return offFaireProductEmbeddingMatchingDynamoDataProvider.getMatchedProductTokens(
            urls = urls,
            limit = fetchLimit,
        )
    }

    override fun getBrandTokensByProductTokens(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        if (productTokens.isEmpty()) return mapOf()
        return transactor.callReplicaReadOnly { session ->
            ProductsQueries.getBrandTokensByProductTokens(session, productTokens)
        }
    }

    private fun getRetailerWebsiteUrl(retailerToken: Token<RETAILER>): HttpUrl? {
        return transactor.callReplicaReadOnly { session ->
            RetailerQueries.getRetailerWebsiteUrl(session, retailerToken)
        }?.tryToParseAsHttpUrl()
            ?.takeIf { it.username.isEmpty() && OffFaireRootEntityTokenResolver.hasRecognizedPublicSuffix(it.host) }
    }

    private fun getRetailerMatchedBusinessUrl(retailerToken: Token<RETAILER>): HttpUrl? {
        val retailerUrl = transactor.callReplicaReadOnly { session ->
            RetailerQueries.getRetailerMatchedBusinessUrl(session, retailerToken)
        }
        return retailerUrl?.tryToParseAsHttpUrl()
    }
}
