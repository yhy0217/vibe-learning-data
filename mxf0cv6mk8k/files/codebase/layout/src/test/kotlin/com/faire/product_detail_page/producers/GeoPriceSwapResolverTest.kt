package com.faire.product_detail_page.producers

import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.BrandPreviewInformationProvider
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GeoPriceSwapResolverTest {
    private val brandCatalogCurrencyProvider = mockk<BrandCatalogCurrencyProvider>()
    private val brandPreviewInformationProvider = mockk<BrandPreviewInformationProvider>()

    private val resolver = GeoPriceSwapResolver(
        brandCatalogCurrencyProvider = brandCatalogCurrencyProvider,
        brandPreviewInformationProvider = brandPreviewInformationProvider,
    )

    @BeforeEach
    fun setUp() {
        every { brandPreviewInformationProvider.shouldUseBrandPreviewPrices() } returns false
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.USD
    }

    @Test
    fun `swaps for a retailer`() {
        assertThat(resolver.shouldSwapPrices(FakeRetailerSessionData(Token.generate<RETAILER>()))).isTrue()
    }

    @Test
    fun `swaps for a logged-out session`() {
        assertThat(resolver.shouldSwapPrices(FakeLoggedOutSessionData)).isTrue()
    }

    @Test
    fun `keeps USA prices for a brand whose shop currency is USD`() {
        assertThat(resolver.shouldSwapPrices(FakeBrandSessionData(BRAND_TOKEN))).isFalse()
    }

    @Test
    fun `swaps for a brand whose shop currency is not USD`() {
        every { brandCatalogCurrencyProvider.get(BRAND_TOKEN) } returns CurrencyUnit.GBP

        assertThat(resolver.shouldSwapPrices(FakeBrandSessionData(BRAND_TOKEN))).isTrue()
    }

    @Test
    fun `swaps for a brand previewing as a retailer`() {
        every { brandPreviewInformationProvider.shouldUseBrandPreviewPrices() } returns true

        assertThat(resolver.shouldSwapPrices(FakeBrandSessionData(BRAND_TOKEN))).isTrue()
    }
}
