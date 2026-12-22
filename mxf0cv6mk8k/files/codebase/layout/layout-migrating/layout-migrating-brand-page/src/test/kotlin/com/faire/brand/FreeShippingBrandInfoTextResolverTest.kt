package com.faire.brand

import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.BRAND_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_ELIGIBLE
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.SlateTextStyle.TextDecorator
import com.faire.proto.data.TextStyleType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class FreeShippingBrandInfoTextResolverTest {
    private val stringTranslator = mockk<StringTranslator>()

    private val icon = FaireIcon(type = FaireIcon.Type.INSIDER_KEY)

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } returns "Insider"
    }

    @Test
    fun `returns null when evergreen free shipping info is null`() {
        assertThat(FreeShippingBrandInfoTextResolver.resolve(stringTranslator, null)).isNull()
    }

    @Test
    fun `returns null for unsupported promo types`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Brand promo",
            type = BRAND_PROMOTION,
            icon = icon,
        )

        assertThat(FreeShippingBrandInfoTextResolver.resolve(stringTranslator, promoDisplayInfo)).isNull()
    }

    @Test
    fun `returns guaranteed free shipping text element`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Free shipping over $200",
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            icon = icon,
        )

        with(FreeShippingBrandInfoTextResolver.resolve(stringTranslator, promoDisplayInfo)!!) {
            assertThat(text).isEqualTo("Free shipping over $200")
            assertThat(style!!.color).isEqualTo(ColorTokenKey.DECORATIVE_SHADE_30)
            assertThat(style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(style!!.decorators).isEmpty()
            assertThat(prefixImageOrIconElement).isNull()
        }
    }

    @Test
    fun `returns guaranteed free shipping text element with label style`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Free shipping over $200",
            type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
            icon = icon,
        )

        with(
            FreeShippingBrandInfoTextResolver.resolve(
                stringTranslator = stringTranslator,
                evergreenFreeShippingInfo = promoDisplayInfo,
                textStyleType = TextStyleType.LABEL,
            )!!,
        ) {
            assertThat(text).isEqualTo("Free shipping over $200")
            assertThat(style!!.type).isEqualTo(TextStyleType.LABEL)
        }
    }

    @Test
    fun `returns insider text element with key icon`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Free shipping with Insider",
            type = INSIDER_ELIGIBLE,
            icon = icon,
        )

        with(FreeShippingBrandInfoTextResolver.resolve(stringTranslator, promoDisplayInfo)!!) {
            assertThat(text).isEqualTo("Insider")
            assertThat(style!!.color).isEqualTo(ColorTokenKey.DECORATIVE_SHADE_60)
            assertThat(style!!.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(style!!.decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(prefixImageOrIconElement!!.icon!!.type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
            assertThat(prefixImageOrIconElement!!.icon!!.colorToken).isEqualTo(ColorTokenKey.DECORATIVE_ICON_60)
        }
    }

    @Test
    fun `returns insider text element with label style`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Free shipping with Insider",
            type = INSIDER_ELIGIBLE,
            icon = icon,
        )

        with(
            FreeShippingBrandInfoTextResolver.resolve(
                stringTranslator = stringTranslator,
                evergreenFreeShippingInfo = promoDisplayInfo,
                textStyleType = TextStyleType.LABEL,
                applyEmphasis = false,
            )!!,
        ) {
            assertThat(text).isEqualTo("Insider")
            assertThat(style!!.type).isEqualTo(TextStyleType.LABEL)
            assertThat(style!!.decorators).isEmpty()
            assertThat(prefixImageOrIconElement!!.icon!!.type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
        }
    }

    @Test
    fun `returns insider upsell text element without emphasis`() {
        val promoDisplayInfo = CondensedNoActionDisplayInfo(
            title = "Free shipping with Insider",
            type = INSIDER_UPSELL_LABEL,
            icon = icon,
        )

        with(
            FreeShippingBrandInfoTextResolver.resolve(
                stringTranslator = stringTranslator,
                evergreenFreeShippingInfo = promoDisplayInfo,
                applyEmphasis = false,
            )!!,
        ) {
            assertThat(text).isEqualTo("Insider")
            assertThat(style!!.decorators).isEmpty()
        }
    }
}
