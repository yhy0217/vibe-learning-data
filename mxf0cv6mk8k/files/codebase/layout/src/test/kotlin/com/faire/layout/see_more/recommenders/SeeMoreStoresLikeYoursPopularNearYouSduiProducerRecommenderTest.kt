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
import com.faire.layout.stores_like_yours.DynamoPopularNearYouFetcher
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleResult
import com.faire.layout.stores_like_yours.StoresLikeYoursStoreTypeProducts
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = 100

@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommenderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val products = List(3) { Token.generate<PRODUCT>() }
    private val layoutRetailer = LayoutRetailer(token = retailerToken.id)
    private val context = mockk<LayoutCompilerContext> {
        every { layoutCompiler } returns null
        every { retailer } returns layoutRetailer
    }
    private val data = SeeMoreSduiData(
        recommenderClassName = SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommender::class.simpleName!!,
        onClickEventName = OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU,
        recoveryKeys = products.map { ProductForEnrichment(token = it) },
    )
    private val dataResolver = mockk<StoresLikeYoursSeeMoreDataResolver> {
        every { treatedRetailer(context) } returns sessionData
        every { candidateLimit(context) } returns LIMIT
        every {
            resolve(any(), OnClickEventNames.SEE_MORE_STORES_LIKE_YOURS_POPULAR_NEAR_YOU, products, retailerToken, context)
        } returns data
    }
    private val fetcher = mockk<DynamoPopularNearYouFetcher> {
        every { popularNearYou(layoutRetailer, LIMIT) } returns StoresLikeYoursModuleResult.Available(
            StoresLikeYoursStoreTypeProducts(googleStoreType = "gift_shop", products = products),
        )
    }
    private val recommender = SeeMoreStoresLikeYoursPopularNearYouSduiProducerRecommender(
        dataResolver = dataResolver,
        popularNearYouFetcher = fetcher,
    )

    @Test
    fun `produces nothing when the retailer is not in treatment`() {
        every { dataResolver.treatedRetailer(context) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when the retailer is unknown to the layout service`() {
        every { context.retailer } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces nothing when the retailer has no products`() {
        every { fetcher.popularNearYou(layoutRetailer, LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces the products read up to the candidate limit`() {
        assertThat(recommender.produces(context)).isEqualTo(data)
    }
}
