package com.faire.brand.banner

import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.DELIVERED_DUTIES_PAID
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerDdpPromoProducerTest {

    private val producer = BrandViewBannerDdpPromoProducer(stringTranslator = FakeEnglishStringTranslator())

    @Test
    fun `returns null when brand is not DDP whitelisted`() {
        assertThat(producer.produce(shouldShowDdpWhitelistedInfo = false)).isNull()
    }

    @Test
    fun `returns a modal promo card with label ctaText and modal when brand is DDP whitelisted`() {
        val promo = producer.produce(shouldShowDdpWhitelistedInfo = true)

        assertThat(promo).isInstanceOf(CondensedModalActionDisplayInfo::class.java)
        val modalPromo = promo as CondensedModalActionDisplayInfo
        with(modalPromo) {
            assertThat(title).isEqualTo("Delivered Duties Paid")
            assertThat(type).isEqualTo(DELIVERED_DUTIES_PAID)
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.GLOBE))
            // ctaText is private on CondensedModalActionDisplayInfo, so read it back through the proto it produces.
            assertThat(toPromoDisplayText().ctaText).isEqualTo("Learn more")
        }
        with(modalPromo.promoModalDetails) {
            assertThat(title).isEqualTo("Delivered Duties Paid")
            assertThat(description).isEqualTo("Brand will pay duties and fees. No additional charges on delivery.")
            assertThat(details).isEmpty()
            assertThat(icon).isEqualTo(FaireIcon(type = FaireIcon.Type.GLOBE))
        }
    }
}
