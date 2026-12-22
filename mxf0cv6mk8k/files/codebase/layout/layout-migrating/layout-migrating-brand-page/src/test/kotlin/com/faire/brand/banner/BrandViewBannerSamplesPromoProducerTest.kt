package com.faire.brand.banner

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction.ClientAction.START_SAMPLES_REQUEST_FLOW
import com.faire.proto.data.PromoDisplayText.PromoType.SAMPLES
import com.faire.proto.data.Retailer
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.BrandSampleProgramFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_30 as STANDARD_PROMO_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_30 as STANDARD_PROMO_BACKGROUND_COLOR

private const val EXPECTED_TITLE = "Try a sample before ordering"
private const val EXPECTED_CTA_TEXT = "Request sample"

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerSamplesPromoProducerTest {
    private val brandSampleProgramFetcher: BrandSampleProgramFetcher = mockk()

    private val producer = BrandViewBannerSamplesPromoProducer(
        brandSampleProgramFetcher = brandSampleProgramFetcher,
        stringTranslator = FakeEnglishStringTranslator(),
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id)

    @Test
    fun `returns null when samples are not enabled for session`() {
        every {
            brandSampleProgramFetcher.fetch(brandToken, retailerToken, null)
        } returns BrandSampleProgram(isSamplesEnabledForSession = false)

        assertThat(producer.produce(brandToken = brandToken, retailer = retailer)).isNull()
    }

    @Test
    fun `returns null when isSamplesEnabledForSession is not set`() {
        every {
            brandSampleProgramFetcher.fetch(brandToken, retailerToken, null)
        } returns BrandSampleProgram()

        assertThat(producer.produce(brandToken = brandToken, retailer = retailer)).isNull()
    }

    @Test
    fun `fetches with a null retailer token and returns null when retailer is null and samples disabled`() {
        // Deliberately strict: the fetch must be called with a null retailerToken when no retailer is present.
        // If the producer passes anything else, MockK throws on the unstubbed call, asserting the null is propagated.
        every {
            brandSampleProgramFetcher.fetch(brandToken, null, null)
        } returns BrandSampleProgram(isSamplesEnabledForSession = false)

        assertThat(producer.produce(brandToken = brandToken, retailer = null)).isNull()
    }

    @Test
    fun `returns SAMPLES promo with title cta and twinkle icon when samples enabled for session`() {
        every {
            brandSampleProgramFetcher.fetch(brandToken, retailerToken, null)
        } returns BrandSampleProgram(isSamplesEnabledForSession = true)

        val displayInfo = producer.produce(brandToken = brandToken, retailer = retailer)!!

        assertThat(displayInfo.title).isEqualTo(EXPECTED_TITLE)
        assertThat(displayInfo.type).isEqualTo(SAMPLES)

        val promoDisplayText = displayInfo.toPromoDisplayText()
        with(promoDisplayText) {
            assertThat(title).isEqualTo(EXPECTED_TITLE)
            assertThat(type).isEqualTo(SAMPLES)
            assertThat(ctaText).isEqualTo(EXPECTED_CTA_TEXT)
            assertThat(icon).isEqualTo(
                FaireIcon(
                    type = FaireIcon.Type.TWINKLE,
                    colorToken = STANDARD_PROMO_ICON_COLOR,
                    backgroundColorToken = STANDARD_PROMO_BACKGROUND_COLOR,
                ),
            )
        }
        with(promoDisplayText.ctaNavigationAction!!.deferredToClientAction!!) {
            assertThat(clientAction).isEqualTo(START_SAMPLES_REQUEST_FLOW)
            assertThat(samplesMetaData).isNotNull()
        }
    }

    @Test
    fun `returns SAMPLES promo unaffected by a non-null banner when samples enabled for session`() {
        // The producer drops the banner via .copy(banner = null) and only reads isSamplesEnabledForSession,
        // so a non-null banner must not change the produced card.
        every {
            brandSampleProgramFetcher.fetch(brandToken, retailerToken, null)
        } returns BrandSampleProgram(
            isSamplesEnabledForSession = true,
            banner = BrandSampleProgram.Banner(
                title = "Banner title",
                message = "Banner message",
                buttonText = "Banner button",
                ctaLink = "https://example.com/learn-more",
                ctaText = "Learn more",
            ),
        )

        val displayInfo = producer.produce(brandToken = brandToken, retailer = retailer)!!

        assertThat(displayInfo.title).isEqualTo(EXPECTED_TITLE)
        assertThat(displayInfo.type).isEqualTo(SAMPLES)

        val promoDisplayText = displayInfo.toPromoDisplayText()
        with(promoDisplayText) {
            assertThat(title).isEqualTo(EXPECTED_TITLE)
            assertThat(type).isEqualTo(SAMPLES)
            assertThat(ctaText).isEqualTo(EXPECTED_CTA_TEXT)
            assertThat(icon).isEqualTo(
                FaireIcon(
                    type = FaireIcon.Type.TWINKLE,
                    colorToken = STANDARD_PROMO_ICON_COLOR,
                    backgroundColorToken = STANDARD_PROMO_BACKGROUND_COLOR,
                ),
            )
        }
        with(promoDisplayText.ctaNavigationAction!!.deferredToClientAction!!) {
            assertThat(clientAction).isEqualTo(START_SAMPLES_REQUEST_FLOW)
            assertThat(samplesMetaData).isNotNull()
        }
    }

    @Test
    fun `fetches with a null retailer token and returns SAMPLES promo when retailer is null and samples enabled`() {
        every {
            brandSampleProgramFetcher.fetch(brandToken, null, null)
        } returns BrandSampleProgram(isSamplesEnabledForSession = true)

        val displayInfo = producer.produce(brandToken = brandToken, retailer = null)!!

        assertThat(displayInfo.type).isEqualTo(SAMPLES)
        assertThat(displayInfo.toPromoDisplayText().ctaText).isEqualTo(EXPECTED_CTA_TEXT)
    }
}
