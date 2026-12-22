package com.faire.brand.header

import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.Brand
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderNewTagProducerTest {
    private val clock = TestClock()
    private val brandViewHeaderNewTagProducer = BrandViewHeaderNewTagProducer(
        stringTranslator = FakeEnglishStringTranslator(),
        clock = clock,
    )

    @Test
    fun `returns null when brand isNew is false`() {
        val brand = Brand(isNew = false)

        assertThat(brandViewHeaderNewTagProducer.produce(brand)).isNull()
    }

    @Test
    fun `returns null when brand is not new based on firstActiveAt`() {
        val brand = Brand(firstActiveAt = clock.currentDateTime().minusDays(31).millis)

        assertThat(brandViewHeaderNewTagProducer.produce(brand)).isNull()
    }

    @Test
    fun `returns HeaderTag when brand isNew is true`() {
        val brand = Brand(isNew = true)

        brandViewHeaderNewTagProducer.produce(brand).isNewTag()
    }

    @Test
    fun `returns HeaderTag when brand is new based on firstActiveAt`() {
        val brand = Brand(firstActiveAt = clock.currentTimeMillis())

        brandViewHeaderNewTagProducer.produce(brand).isNewTag()
    }

    private fun HeaderTag?.isNewTag() {
        assertThat(this).isNotNull()
        assertThat(this!!.label).isEqualTo("New on Faire")
        assertThat(icon).isNull()
        assertThat(ctaText).isNull()
        assertThat(ctaNavigationAction).isNull()
    }
}
