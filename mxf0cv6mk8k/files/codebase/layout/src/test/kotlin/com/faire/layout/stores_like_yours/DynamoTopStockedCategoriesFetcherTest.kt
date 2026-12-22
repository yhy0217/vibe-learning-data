package com.faire.layout.stores_like_yours

import com.faire.address.TradeZone
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.nux.NuxGoogleStoreTypeTradeZoneKey
import com.faire.retailers.nux.NuxTopStockedCategoriesByGstTradeZoneDataProvider
import com.faire.retailers.nux.NuxTopStockedCategory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class DynamoTopStockedCategoriesFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val wireCache = mockk<WireCache>()
    private val googleStoreTypeCache = mockk<RetailerGoogleStoreTypeCache>()
    private val provider = mockk<NuxTopStockedCategoriesByGstTradeZoneDataProvider>()
    private val fetcher = DynamoTopStockedCategoriesFetcher(wireCache, googleStoreTypeCache, provider)

    private val key = NuxGoogleStoreTypeTradeZoneKey(googleStoreType = "gift_shop", tradeZone = TradeZone.NA_TZ)
    private val categories = listOf(
        NuxTopStockedCategory(c2CategoryPath = "home|home_decor", share = 0.37),
        NuxTopStockedCategory(c2CategoryPath = "home|candles", share = 0.3),
    )

    @Test
    fun `returns the categories of the retailer's store type and trade zone`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopStockedCategories(key) } returns categories

        assertThat(fetcher.topStockedCategories(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(categories))
    }

    @Test
    fun `reads the row of the normalized store type when the stored one is not in snake case`() {
        givenRetailer(countryCode = "US", googleStoreType = " Gift  Shop ")
        every { provider.getTopStockedCategories(key) } returns categories

        assertThat(fetcher.topStockedCategories(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(categories))
    }

    @Test
    fun `keeps only the candidate cap of a long row, in order`() {
        val candidateCap = StoresLikeYoursHubCategoryGridBuilder.MAX_CANDIDATE_CATEGORIES
        val longRow = List(candidateCap + 5) { NuxTopStockedCategory(c2CategoryPath = "home|c$it", share = 0.01) }
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopStockedCategories(key) } returns longRow

        assertThat(fetcher.topStockedCategories(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(longRow.take(candidateCap)))
    }

    @Test
    fun `hides the module when there is no row`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopStockedCategories(key) } returns null

        assertThat(fetcher.topStockedCategories(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `hides the module when the row is empty`() {
        givenRetailer(countryCode = "US", googleStoreType = "gift_shop")
        every { provider.getTopStockedCategories(key) } returns listOf()

        assertThat(fetcher.topStockedCategories(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `hides the module when the retailer has no store type`() {
        givenRetailer(countryCode = "US", googleStoreType = null)

        assertThat(fetcher.topStockedCategories(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `reads the United Kingdom trade zone`() {
        givenRetailer(countryCode = "GB", googleStoreType = "gift_shop")
        every { provider.getTopStockedCategories(key.copy(tradeZone = TradeZone.EU_GBR_TZ)) } returns categories

        assertThat(fetcher.topStockedCategories(retailerToken))
            .isEqualTo(StoresLikeYoursModuleResult.Available(categories))
    }

    @Test
    fun `hides the module when the retailer's country has no trade zone`() {
        givenRetailer(countryCode = "BR", googleStoreType = "gift_shop")

        assertThat(fetcher.topStockedCategories(retailerToken)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    private fun givenRetailer(countryCode: String, googleStoreType: String?) {
        every { googleStoreTypeCache.getGoogleStoreType(retailerToken) } returns googleStoreType
        every {
            wireCache.getEntitiesBatchedString<RETAILER, LayoutRetailer, DbRetailer>(any(), any(), any(), any(), any())
        } returns mapOf(retailerToken.id to LayoutRetailer(token = retailerToken.id, countryCode = countryCode))
    }
}
