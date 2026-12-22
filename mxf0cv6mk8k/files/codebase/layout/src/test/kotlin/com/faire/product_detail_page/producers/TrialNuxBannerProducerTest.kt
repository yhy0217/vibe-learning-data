package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class TrialNuxBannerProducerTest {
    private val brandMinimums = mockk<BrandMinimums>()
    private val coreInsiderBrandLabelBuilder = mockk<CoreInsiderBrandLabelBuilder>()
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher>()
    private val userSessionCurrencyProvider = mockk<CoreUserSessionCurrencyProvider>()
    private val producer = TrialNuxBannerProducer(
        brandMinimums = brandMinimums,
        coreInsiderBrandLabelBuilder = coreInsiderBrandLabelBuilder,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    private val brand = Brand(token = BRAND_TOKEN.id)
    private val retailer = Retailer(token = RETAILER_TOKEN.id)
    private val brandMinimumsRetailer = BrandMinimums.BrandMinimumsRetailer(
        token = RETAILER_TOKEN,
        orderMinimumOverrides = listOf(RetailerOrderMinimumOverride(brandToken = BRAND_TOKEN.id)),
        country = Country.USA,
        state = null,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val brandMinimum = moneyOf(100_00, USD)

    // The minimum decides the banner's message prefix, so the fixture carries the fields the label builder
    // populates rather than only the text — a banner that lost its prefix or style still reads as non-null.
    private val banner = InformationMessage(
        messagePrefix = "Free shipping",
        text = "3 days left in your Insider trial",
        position = InformationMessage.Position.BOTTOM,
        style = InformationMessage.Style.REGULAR,
        type = InformationMessage.Type.INSIDER_UPSELL,
    )

    @Test
    fun `produces the banner the label builder renders, with the effective brand minimum`() {
        stubEffectiveBrandMinimum()
        every {
            coreInsiderBrandLabelBuilder.buildProductPageTrialNuxBanner(retailer, brand, brandMinimum)
        } returns banner

        assertThat(producer.produces(retailer, brand)).isEqualTo(banner)
    }

    @Test
    fun `produces null when the brand grants the retailer no Insider free shipping`() {
        stubEffectiveBrandMinimum()
        // The retailer can be in the trial NUX cohort and still get no banner for this brand, which is the
        // case where suppressing the shipping row would leave nothing in its place.
        every {
            coreInsiderBrandLabelBuilder.buildProductPageTrialNuxBanner(retailer, brand, brandMinimum)
        } returns null

        assertThat(producer.produces(retailer, brand)).isNull()
    }

    @Test
    fun `produces null without a lookup for a logged-out session`() {
        // The collaborators are strict mocks, so reaching them without a retailer would throw.
        assertThat(producer.produces(retailer = null, brand = brand)).isNull()
    }

    // The overrides only reach the minimum calculation when the fetcher is asked about this brand, so the stubs
    // below match on the fetched retailer exactly rather than on `any()`.
    private fun stubEffectiveBrandMinimum() {
        every { userSessionCurrencyProvider.get() } returns USD
        every {
            layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(BRAND_TOKEN))
        } returns brandMinimumsRetailer
        every {
            brandMinimums.getEffectiveBrandMinimum(
                brandMinimumsRetailer,
                LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
                USD,
            )
        } returns brandMinimum
    }
}
