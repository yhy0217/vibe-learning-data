package com.faire.catalogs.products.service

import com.faire.api.requireRequest
import com.faire.catalogs.category_tree.service.ProductFaireCategoryPathResolver
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.proto.GetProductFaireCategoryPathsRequest
import com.faire.catalogs.proto.GetProductFaireCategoryPathsResponse
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_PRODUCT_TOKENS = 100

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductFaireCategoryPathService @Inject constructor(
    private val transactor: Transactor,
    private val catalogProductFetcher: CatalogProductFetcher,
) {
    fun getProductFaireCategoryPaths(
        request: GetProductFaireCategoryPathsRequest,
    ): GetProductFaireCategoryPathsResponse {
        val productTokens = request.productTokens.map { it.toToken<PRODUCT>() }
        requireRequest(productTokens.size <= MAX_PRODUCT_TOKENS) {
            "At most $MAX_PRODUCT_TOKENS product tokens are accepted."
        }

        if (productTokens.isEmpty()) {
            return GetProductFaireCategoryPathsResponse(paths = listOf())
        }

        return transactor.callReplicaReadOnly { session ->
            val productsByToken = catalogProductFetcher.findByTokensAndAssociate(session, productTokens)
            val taxonomyTypePaths = resolveTaxonomyTypePaths(
                session = session,
                taxonomyTypeTokens = productsByToken.values.mapNotNullToSet { it.taxonomyTypeToken },
            )

            GetProductFaireCategoryPathsResponse(
                paths = productTokens.map { productToken ->
                    val taxonomyTypeToken = productsByToken[productToken]?.taxonomyTypeToken
                    GetProductFaireCategoryPathsResponse.ProductFaireCategoryPath(
                        productToken = productToken.id,
                        faireCategoryPath = taxonomyTypeToken?.let { taxonomyTypePaths[it] },
                    )
                },
            )
        }
    }

    private fun resolveTaxonomyTypePaths(
        session: ReadSession,
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, String> {
        return taxonomyTypeTokens.mapNotNull { taxonomyTypeToken ->
            val path = ProductFaireCategoryPathResolver.resolveForTaxonomyType(session, taxonomyTypeToken)
                ?.formatFaireCategoryPath()
            path?.let { taxonomyTypeToken to it }
        }.toMap()
    }
}
