package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.nux.NuxPopularNearYouByGstLocationDataProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class DynamoPopularNearYouFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val googleStoreTypeCache = mockk<RetailerGoogleStoreTypeCache>()
    private val provider = mockk<NuxPopularNearYouByGstLocationDataProvider>()
    private val fetcher = DynamoPopularNearYouFetcher(googleStoreTypeCache, provider)

    private val products = List(2) { Token.generate<PRODUCT>() }
    private val sanFrancisco = LayoutRetailer(
        token = retailerToken.id,
        countryCode = "USA",
        shippingCountryCode = "USA",
        shippingStateOrProvince = "USA_CA",
        shippingCity = "San Francisco",
    )

    @Test
    fun `reads the city, state and country of the shipping address, most specific first`() {
        givenStoreType("gift_shop")
        every {
            provider.getPopularNearYou("gift_shop", listOf("san_francisco/ca/usa", "ca/usa", "usa"))
        } returns products

        assertThat(fetcher.popularNearYou(sanFrancisco, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `reads the row of the normalized store type when the stored one is not in snake case`() {
        givenStoreType(" Gift  Shop ")
        every {
            provider.getPopularNearYou("gift_shop", listOf("san_francisco/ca/usa", "ca/usa", "usa"))
        } returns products

        assertThat(fetcher.popularNearYou(sanFrancisco, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `reads only the country when the shipping address has no city or state`() {
        givenStoreType("gift_shop")
        every { provider.getPopularNearYou("gift_shop", listOf("usa")) } returns products

        val retailer = sanFrancisco.copy(shippingStateOrProvince = null, shippingCity = null)

        assertThat(fetcher.popularNearYou(retailer, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `falls back to the retailer's country alone when there is no shipping country`() {
        givenStoreType("gift_shop")
        every { provider.getPopularNearYou("gift_shop", listOf("usa")) } returns products

        val retailer = LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
            shippingStateOrProvince = "USA_CA",
            shippingCity = "San Francisco",
        )

        assertThat(fetcher.popularNearYou(retailer, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `hides the module when no level has a row`() {
        givenStoreType("gift_shop")
        every { provider.getPopularNearYou("gift_shop", any()) } returns null

        assertThat(fetcher.popularNearYou(sanFrancisco, limit = LIMIT)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `keeps only the given limit of a long row, in order`() {
        val limit = 5
        val longRow = List(limit + 14) { Token.generate<PRODUCT>() }
        givenStoreType("gift_shop")
        every { provider.getPopularNearYou("gift_shop", any()) } returns longRow

        assertThat(fetcher.popularNearYou(sanFrancisco, limit = limit)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                StoresLikeYoursStoreTypeProducts("gift_shop", longRow.take(limit)),
            ),
        )
    }

    @Test
    fun `hides the module without reading the table when the retailer has no store type`() {
        givenStoreType(null)

        assertThat(fetcher.popularNearYou(sanFrancisco, limit = LIMIT)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
        verify(exactly = 0) { provider.getPopularNearYou(any(), any()) }
    }

    @Test
    fun `hides the module when the retailer has no token or country`() {
        assertThat(
            fetcher.popularNearYou(LayoutRetailer(countryCode = "USA"), limit = LIMIT),
        ).isEqualTo(StoresLikeYoursModuleResult.Hidden)

        givenStoreType("gift_shop")
        assertThat(fetcher.popularNearYou(LayoutRetailer(token = retailerToken.id), limit = LIMIT))
            .isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    private fun givenStoreType(googleStoreType: String?) {
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns googleStoreType
    }
}
