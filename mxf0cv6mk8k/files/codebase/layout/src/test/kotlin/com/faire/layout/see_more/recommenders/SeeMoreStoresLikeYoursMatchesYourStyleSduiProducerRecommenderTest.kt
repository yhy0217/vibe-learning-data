package com.faire.layout.see_more.recommenders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleResult
import com.faire.layout.stores_like_yours.StoresLikeYoursProductsFetcher
import com.faire.layout_compiler.LayoutCompilerContext
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = 100

@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class SeeMoreStoresLikeYoursMatchesYourStyleSduiProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val products = List(3) { Token.generate<PRODUCT>() }
    private val context = mockk<LayoutCompilerContext> {
        every { layoutCompiler } returns null
    }
    private val data = SeeMoreSduiData(
        recommenderClassName = SeeMoreStoresLikeYoursMatchesYourStyleSduiProducerRecommender::class.simpleName!!,
        onClickEventName = OnClickEventNames.SEE_MORE_PRODUCTS_YOU_MIGHT_KNOW,
        recoveryKeys = products.map { ProductForEnrichment(token = it) },
    )
    private val dataResolver = mockk<StoresLikeYoursSeeMoreDataResolver> {
        every { treatedRetailer(context) } returns sessionData
        every { candidateLimit(context) } returns LIMIT
        every {
            resolve(any(), OnClickEventNames.SEE_MORE_PRODUCTS_YOU_MIGHT_KNOW, products, retailerToken, context)
        } returns data
    }
    private val fetcher = mockk<StoresLikeYoursProductsFetcher> {
        every { products(retailerToken, LIMIT) } returns StoresLikeYoursModuleResult.Available(products)
    }
    private val recommender = SeeMoreStoresLikeYoursMatchesYourStyleSduiProducerRecommender(
        dataResolver = dataResolver,
        productsFetcher = fetcher,
    )

    @Test
    fun `produces nothing when the retailer is not in treatment`() {
        every { dataResolver.treatedRetailer(context) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when the retailer has no products`() {
        every { fetcher.products(retailerToken, LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces the products read up to the candidate limit`() {
        assertThat(recommender.produces(context)).isEqualTo(data)
    }
}
