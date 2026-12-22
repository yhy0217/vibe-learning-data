package com.faire.layout.stores_like_yours

import com.faire.address.TradeZone
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.nux.NuxBrandYouMightLikeByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class DynamoBrandYouMightLikeFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val wireCache = mockk<WireCache>()
    private val googleStoreTypeCache = mockk<RetailerGoogleStoreTypeCache>()
    private val provider = mockk<NuxBrandYouMightLikeByGstTradeZoneDataProvider>()
    private val fetcher = DynamoBrandYouMightLikeFetcher(wireCache, googleStoreTypeCache, provider)

    private val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)

    @Test
    fun `returns the brands of the retailer's store type and trade zone`() {
        val brands = List(3) { Token.generate<BRAND>() }
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key) } returns brands

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Available(brands))
    }

    @Test
    fun `reads the row of the normalized store type when the stored one is not in snake case`() {
        val brands = List(3) { Token.generate<BRAND>() }
        givenRetailer(countryCode = "US", googleStoreType = " Gift  Shop ")
        every { provider.getBrandsYouMightLike(key) } returns brands

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Available(brands))
    }

    @Test
    fun `drops repeated brands keeping the best position`() {
        val first = Token.generate<BRAND>()
        val second = Token.generate<BRAND>()
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key) } returns listOf(first, second, first)

        assertThat(fetcher.brands(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(listOf(first, second)))
    }

    @Test
    fun `keeps only the candidate cap of a long row, in order`() {
        val candidateCap = StoresLikeYoursHubBrandsProducerRecommender.MAX_CANDIDATE_BRANDS
        val longRow = List(candidateCap + 12) { Token.generate<BRAND>() }
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key) } returns longRow

        assertThat(fetcher.brands(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(longRow.take(candidateCap)))
    }

    @Test
    fun `hides the module when there is no row`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key) } returns null

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `hides the module when the row is empty`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key) } returns listOf()

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `hides the module when the retailer has no store type`() {
        givenRetailer(countryCode = "US", googleStoreType = null)

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `reads the United Kingdom trade zone`() {
        val brands = List(2) { Token.generate<BRAND>() }
        givenRetailer(countryCode = "GB", googleStoreType = "gift_shop")
        every { provider.getBrandsYouMightLike(key.copy(tradeZone = TradeZone.EU_GBR_TZ)) } returns brands

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Available(brands))
    }

    @Test
    fun `hides the module when the retailer's country has no trade zone`() {
        givenRetailer(countryCode = "BR", googleStoreType = "gift_shop")

        assertThat(fetcher.brands(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    private fun givenRetailer(countryCode: String, googleStoreType: String?) {
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns googleStoreType
        every {
            wireCache.getEntitiesBatchedString<RETAILER, LayoutRetailer, DbRetailer>(any(), any(), any(), any(), any())
        } returns mapOf(retailerToken.id to LayoutRetailer(token = retailerToken.id, countryCode = countryCode))
    }
}
