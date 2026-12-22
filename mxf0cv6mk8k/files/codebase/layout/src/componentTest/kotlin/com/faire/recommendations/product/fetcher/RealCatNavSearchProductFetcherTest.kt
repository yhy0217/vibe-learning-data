package com.faire.recommendations.product.fetcher

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.migrating.ProductCarouselFetcher
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.fetcher.CatNavSearchProductFetcher
import com.faire.search.FakeSearchServiceClientModule
import com.faire.test.FaireTestRule
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RealCatNavSearchProductFetcherTest {
    private val productCarouselFetcherStub = mockk<ProductCarouselFetcher>()
    private val productCarouselFetcherProvider = Provider<ProductCarouselFetcher> { productCarouselFetcherStub }

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeSearchServiceClientModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ProductCarouselFetcher>().toProvider(productCarouselFetcherProvider)
                    bindTypeLiteral<CatNavSearchProductFetcher.Factory>()
                        .to<RealCatNavSearchProductFetcher.Factory>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var catNavSearchProductFetcherFactory: CatNavSearchProductFetcher.Factory

    @Before
    fun setUp() {
        val products = List(5) { "p_$it".toToken<PRODUCT>() }

        // Mock the ProductCarouselFetcher to return products
        every {
            productCarouselFetcherStub.catnavSearchProductTokens(
                pathIdentifier = "home_living",
                filterKeys = listOf(),
                retailerToken = any(),
            )
        } returns products
    }

    @Test
    fun `can get cat nav search results`() {
        val retailerToken = "r_123".toToken<RETAILER>()

        val fetcher = catNavSearchProductFetcherFactory.create(
            audience = getTestRecommenderRetailer(retailerToken),
            data = CatNavSearchProductFetcher.CatNavSearchProductFetcherData(
                categoryPathIdentifier = "home_living",
            ),
        )

        val result = fetcher.fetchDataSource("test")

        assertThat(result).hasSize(5)
    }

    private fun getTestRecommenderRetailer(retailerToken: Token<RETAILER>): RecommenderRetailer {
        return RecommenderRetailer(
            token = retailerToken,
            name = "Test",
            identityConfirmed = true,
            country = Country.USA,
            lastOrderAt = DateTime(),
            activeCartToken = null,
            bestAddress = null,
            isOnlineOnly = false,
            isSocialSeller = false,
            isReseller = true,
            stateForInsider = null,
            latestMembershipVersion = null,
            latestMembershipState = null,
            latestMembershipFreeShippingAll = false,
            createdAt = DateTime(),
            isFaireEmployeeRetailer = false,
        )
    }
}
