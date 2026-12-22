package com.faire.layout.stores_like_yours

import com.faire.address.TradeZone
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxTopReorderedProductsByGstTradeZoneDataProvider
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class DynamoTopReorderedProductsFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val wireCache = mockk<WireCache>()
    private val googleStoreTypeCache = mockk<RetailerGoogleStoreTypeCache>()
    private val provider = mockk<NuxTopReorderedProductsByGstTradeZoneDataProvider>()
    private val fetcher = DynamoTopReorderedProductsFetcher(wireCache, googleStoreTypeCache, provider)

    private val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)

    @Test
    fun `returns the reordered products of the retailer's store type and trade zone`() {
        val products = List(2) { Token.generate<PRODUCT>() }
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopReorderedProducts(key) } returns products

        assertThat(fetcher.topReorderedProducts(retailerToken, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `reads the row of the normalized store type when the stored one is not in snake case`() {
        val products = List(2) { Token.generate<PRODUCT>() }
        givenRetailer(countryCode = "US", googleStoreType = " Gift  Shop ")
        every { provider.getTopReorderedProducts(key) } returns products

        assertThat(fetcher.topReorderedProducts(retailerToken, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `hides the module when there is no row`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopReorderedProducts(key) } returns null

        assertThat(
            fetcher.topReorderedProducts(retailerToken, limit = LIMIT),
        ).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `keeps only the given limit of a long row, in order`() {
        val limit = 5
        val products = List(limit + 14) { Token.generate<PRODUCT>() }
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopReorderedProducts(key) } returns products

        assertThat(fetcher.topReorderedProducts(retailerToken, limit = limit)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                StoresLikeYoursStoreTypeProducts("gift_shop", products.take(limit)),
            ),
        )
    }

    @Test
    fun `hides the module when the row is empty`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopReorderedProducts(key) } returns listOf()

        assertThat(
            fetcher.topReorderedProducts(retailerToken, limit = LIMIT),
        ).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `hides the module when the retailer has no store type`() {
        givenRetailer(countryCode = "US", googleStoreType = null)

        assertThat(
            fetcher.topReorderedProducts(retailerToken, limit = LIMIT),
        ).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `reads the United Kingdom trade zone`() {
        val products = List(2) { Token.generate<PRODUCT>() }
        givenRetailer(countryCode = "GB", googleStoreType = "gift_shop")
        every { provider.getTopReorderedProducts(key.copy(tradeZone = TradeZone.EU_GBR_TZ)) } returns products

        assertThat(fetcher.topReorderedProducts(retailerToken, limit = LIMIT)).isEqualTo(
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products)),
        )
    }

    @Test
    fun `hides the module when the retailer's country has no trade zone`() {
        givenRetailer(countryCode = "BR", googleStoreType = "gift_shop")

        assertThat(
            fetcher.topReorderedProducts(retailerToken, limit = LIMIT),
        ).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    private fun givenRetailer(countryCode: String, googleStoreType: String?) {
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns googleStoreType
        every {
            wireCache.getEntitiesBatchedString<RETAILER, LayoutRetailer, DbRetailer>(any(), any(), any(), any(), any())
        } returns mapOf(retailerToken.id to LayoutRetailer(token = retailerToken.id, countryCode = countryCode))
    }
}
