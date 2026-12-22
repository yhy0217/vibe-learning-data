package com.faire.brand.banner

import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.seams.BrandPageNextOrderReturnEligibilityChecker
import com.faire.category.CategoryNames
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.UrlFactoryTestFixture
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.NEXT_ORDER_RETURN_ELIGIBLE
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_30 as STANDARD_PROMO_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_30 as STANDARD_PROMO_BACKGROUND_COLOR

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerNextOrderReturnEligibleProducerTest {
    private val nextOrderReturnEligibilityChecker: BrandPageNextOrderReturnEligibilityChecker = mockk()

    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider =
        UrlFactoryTestFixture.createUrlFactoryBuilderProvider(
            baseUrl = "https://www.faire.com".toHttpUrl(),
            settings = mockk(relaxed = true),
        )
    private val stringTranslator: StringTranslator = FakeEnglishStringTranslator()
    private val producer = BrandViewBannerNextOrderReturnEligibleProducer(
        nextOrderReturnEligibilityChecker = nextOrderReturnEligibilityChecker,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        stringTranslator = stringTranslator,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `returns null when retailer is null`() {
        // Deliberately do NOT stub nextOrderReturnEligibilityChecker: the strict mockk throws if the producer
        // consults it, proving the null-retailer short-circuit happens before the eligibility check.
        assertThat(producer.produce(brand = brand(), retailer = null)).isNull()
    }

    @Test
    fun `returns null when retailer is present but not eligible for next order returns`() {
        every {
            nextOrderReturnEligibilityChecker.hasNextOrderEligibility(retailerToken, brandToken)
        } returns false

        assertThat(producer.produce(brand = brand(), retailer = retailer())).isNull()
    }

    @Test
    fun `returns next order return eligible promo when retailer is present and eligible`() {
        every {
            nextOrderReturnEligibilityChecker.hasNextOrderEligibility(retailerToken, brandToken)
        } returns true

        // Build the expected CTA link the same way the producer does, so the assertion stays in sync
        // with whatever the UrlFactory resolves the category page to.
        val expectedCtaLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .categoryPage(CategoryNames.NEXT_ORDER_RETURN_ELIGIBLE)
            .toString()
        val expectedIcon = FaireIcon(
            type = FaireIcon.Type.BOOKMARK_TAG,
            colorToken = STANDARD_PROMO_ICON_COLOR,
            backgroundColorToken = STANDARD_PROMO_BACKGROUND_COLOR,
        )

        val promo = producer.produce(brand = brand(), retailer = retailer())

        assertThat(promo).isInstanceOf(CondensedModalActionDisplayInfo::class.java)
        val modalPromo = promo as CondensedModalActionDisplayInfo
        with(modalPromo) {
            assertThat(type).isEqualTo(NEXT_ORDER_RETURN_ELIGIBLE)
            assertThat(title).isEqualTo(stringTranslator.get("brand_view.next_order_return_eligible.label"))
            // ctaText is private on CondensedModalActionDisplayInfo, so read it back through the proto it produces.
            assertThat(toPromoDisplayText().ctaText).isEqualTo(stringTranslator.get("brand_view.promo.cta.learn_more"))
            assertThat(icon).isEqualTo(expectedIcon)
        }
        with(modalPromo.promoModalDetails) {
            assertThat(title).isEqualTo(stringTranslator.get("brand_view.promo_details_modal.title"))
            assertThat(description).isEqualTo(stringTranslator.get("brand_view.next_order_return_eligible.expanded"))
            assertThat(details).isEmpty()
            assertThat(icon).isEqualTo(expectedIcon)
            assertThat(ctaLink!!.text).isEqualTo(stringTranslator.get("brand_view.next_order_return_eligible.cta"))
            assertThat(ctaLink!!.url).isEqualTo(expectedCtaLink)
        }
    }

    private fun brand(): Brand = Brand(token = brandToken.id, name = "Test Brand")

    private fun retailer(): Retailer = Retailer(token = retailerToken.id)
}
