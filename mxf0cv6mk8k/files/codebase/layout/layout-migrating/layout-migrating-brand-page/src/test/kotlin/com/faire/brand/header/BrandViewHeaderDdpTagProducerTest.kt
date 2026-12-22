package com.faire.brand.header

import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderDdpTagProducerTest {
    private val brandViewHeaderDdpTagProducer = BrandViewHeaderDdpTagProducer(
        stringTranslator = FakeEnglishStringTranslator(),
    )

    @Test
    fun `returns null when brand is not DDP whitelisted`() {
        assertThat(brandViewHeaderDdpTagProducer.produce(shouldShowDdpWhitelistedInfo = false)).isNull()
    }

    @Test
    fun `returns HeaderTag with label ctaText and modal when brand is DDP whitelisted`() {
        with(brandViewHeaderDdpTagProducer.produce(shouldShowDdpWhitelistedInfo = true)!!) {
            assertThat(label).isEqualTo("Delivered Duties Paid")
            assertThat(ctaText).isEqualTo("Learn more")
            assertThat(analyticsIdentifier).isEqualTo("deliveredDutiesPaid")

            val modalInfo = ctaNavigationAction!!.openModalAction!!.modalInfo!!
            assertThat(modalInfo.title).isEqualTo("Delivered Duties Paid")
            assertThat(modalInfo.description).isEqualTo("Brand will pay duties and fees. No additional charges on delivery.")
        }
    }
}
