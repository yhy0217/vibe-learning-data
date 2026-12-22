package com.faire.brand.header

import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.samples.BrandSampleProgram
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewHeaderSamplesTagProducerTest {
    private val brandViewHeaderSamplesTagProducer = BrandViewHeaderSamplesTagProducer(
        stringTranslator = FakeEnglishStringTranslator(),
    )

    @Test
    fun `returns null when brandSampleProgram is null`() {
        assertThat(brandViewHeaderSamplesTagProducer.produce(null)).isNull()
    }

    @Test
    fun `returns null when samples are not enabled for session`() {
        assertThat(brandViewHeaderSamplesTagProducer.produce(BrandSampleProgram(isSamplesEnabledForSession = false))).isNull()
    }

    @Test
    fun `returns HeaderTag with label ctaText and samplesMetaData when samples enabled for session`() {
        with(brandViewHeaderSamplesTagProducer.produce(BrandSampleProgram(isSamplesEnabledForSession = true))!!) {
            assertThat(label).isEqualTo("Free samples")
            assertThat(ctaText).isNull()
            assertThat(icon).isNull()
            assertThat(ctaNavigationAction!!.deferredToClientAction!!.samplesMetaData).isNotNull()
        }
    }
}
