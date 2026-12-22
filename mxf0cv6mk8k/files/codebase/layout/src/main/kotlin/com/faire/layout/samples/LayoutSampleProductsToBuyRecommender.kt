package com.faire.layout.samples

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.DbSampleRequestProductTable
import com.faire.layout.persistence.DbSampleRequestTable
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Category
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.samples.SampleProductsToBuyRecommender
import com.faire.samples.SampleProductsToBuyRecommender.SampleProduct
import com.faire.samples.SampleRequestEvent
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutSampleProductsToBuyRecommender @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : SampleProductsToBuyRecommender {

    override fun suggestProductsToBuy(
        retailerToken: Token<RETAILER>,
        maxProducts: Int,
        minProducts: Int,
        category: Category?,
    ): List<SampleProduct>? {
        val productAndBrandTokenList = transactor.callReplicaReadOnly { session ->
            // Step 1: Get recently delivered (last 30 days) and not-disliked sample requests.
            val deliveredSinceDateTime = clock.currentDateTime().withTimeAtStartOfDay().minusDays(30)
            val sampleRequestsToBrandToken = session.createYawnProjectedCriteria(DbSampleRequestTable) { sampleRequests ->
                addEq(sampleRequests.retailerToken, retailerToken)
                addEq(sampleRequests.state, SampleRequestEvent.State.DELIVERED)
                addGe(sampleRequests.deliveredAt, deliveredSinceDateTime)
                addOr(
                    isNull(sampleRequests.lovedIt),
                    eq(sampleRequests.lovedIt, true),
                )
                project(
                    LayoutSampleProductsToBuyRecommender_SampleRequestTokenWithBrandTokenProjection.create(
                        token = sampleRequests.token,
                        brandToken = sampleRequests.brandToken,
                    ),
                )
            }.list()

            if (sampleRequestsToBrandToken.isEmpty()) return@callReplicaReadOnly listOf()

            // Step 2: Filter out brands the retailer has already ordered from.
            val filteredSampleRequestTokens = filterOrderedFromBrands(
                session = session,
                retailerToken = retailerToken,
                tokensToBrandTokens = sampleRequestsToBrandToken,
            ).map { it.token }

            if (filteredSampleRequestTokens.isEmpty()) return@callReplicaReadOnly listOf()

            // Step 3: Optionally resolve taxonomy type tokens for category filtering.
            val taxonomyTypeTokens = category?.let { cat ->
                TaxonomyQueries.getTypesByCategoryPathIdentifiers(
                    session = session,
                    categoryPathIdentifiers = listOf(cat.pathIdentifier!!),
                ).map { it.token }
            }

            // Step 4: Get confirmed, published, for-sale products from the filtered sample requests.
            session.createYawnProjectedCriteria(DbSampleRequestProductTable) { sampleRequestProducts ->
                val products = join(sampleRequestProducts.product)
                val sampleRequests = join(sampleRequestProducts.sampleRequest)
                addIn(sampleRequests.token, filteredSampleRequestTokens)
                addEq(sampleRequestProducts.confirmed, true)
                addEq(products.lifecycleState, LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                if (!taxonomyTypeTokens.isNullOrEmpty()) {
                    val taxonomyType = join(products.taxonomyType)
                    addIn(taxonomyType.token, taxonomyTypeTokens)
                }
                project(
                    LayoutSampleProductsToBuyRecommender_ProductTokenWithBrandTokenProjection.create(
                        brandToken = products.brandToken,
                        token = products.token,
                    ),
                )
            }.maxResults(maxProducts).list()
        }

        if (productAndBrandTokenList.size < minProducts) {
            return null
        }
        return productAndBrandTokenList.map { SampleProduct(token = it.token, brandToken = it.brandToken) }
    }

    override fun filterProductsFromOrderedBrands(
        retailerToken: Token<RETAILER>,
        productTokens: List<Token<PRODUCT>>,
        maxProducts: Int,
        minProducts: Int,
    ): List<SampleProduct>? {
        val filteredProductAndBrandTokens = transactor.callReplicaReadOnly { session ->
            val productTokensToBrandTokens = session.createYawnProjectedCriteria(DbProductTable) { products ->
                addIn(products.token, productTokens)
                addEq(products.lifecycleState, LifecycleState.PUBLISHED)
                addEq(products.state, Product.State.FOR_SALE)
                project(
                    LayoutSampleProductsToBuyRecommender_ProductTokenWithBrandTokenProjection.create(
                        brandToken = YawnProjections.groupBy(products.brandToken),
                        token = YawnProjections.groupBy(products.token),
                    ),
                )
            }.list()

            filterOrderedFromBrands(
                session = session,
                retailerToken = retailerToken,
                tokensToBrandTokens = productTokensToBrandTokens,
            )
        }

        if (filteredProductAndBrandTokens.size < minProducts) {
            return null
        }
        return filteredProductAndBrandTokens.asSequence()
            .take(maxProducts)
            .map { SampleProduct(token = it.token, brandToken = it.brandToken) }
            .toList()
    }

    private fun <T : WithBrandToken> filterOrderedFromBrands(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        tokensToBrandTokens: List<T>,
    ): List<T> {
        val candidateBrandTokens = tokensToBrandTokens.map { it.brandToken }
        val orderedBrandTokens = session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
            addEq(brandOrders.retailerToken, retailerToken)
            addIn(brandOrders.brandToken, candidateBrandTokens)
            project(brandOrders.brandToken)
        }.set()

        return tokensToBrandTokens.filter { it.brandToken !in orderedBrandTokens }
    }

    private interface WithBrandToken {
        val brandToken: Token<BRAND>
    }

    @YawnProjection
    data class SampleRequestTokenWithBrandToken(
        override val brandToken: Token<BRAND>,
        val token: Token<SAMPLE_REQUEST>,
    ) : WithBrandToken

    @YawnProjection
    data class ProductTokenWithBrandToken(
        override val brandToken: Token<BRAND>,
        val token: Token<PRODUCT>,
    ) : WithBrandToken
}
