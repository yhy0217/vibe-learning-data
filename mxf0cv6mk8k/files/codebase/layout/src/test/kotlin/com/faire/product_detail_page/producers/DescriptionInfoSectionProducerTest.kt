package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.PDP_DESCRIPTION_PREVIEW_LINE_COUNT
import com.faire.proto.data.Product
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class DescriptionInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private val producer = DescriptionInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } returns "Description"
        every { settings.get(any<SessionData>(), PDP_DESCRIPTION_PREVIEW_LINE_COUNT) } returns 3
    }

    @Test
    fun `builds the description section from the capitalized description`() {
        val section = producer.produces(sessionData, productData(description = "A lovely candle"))

        assertThat(section).isNotNull()
        assertThat(section!!.previewLineCount).isEqualTo(3)
        val brandText = section.subsections.single().brandText
        assertThat(brandText?.userTranslatedString?.translated).isEqualTo("A lovely candle")
    }

    @Test
    fun `stamps an analytics id so PETE view events can be joined`() {
        val section = producer.produces(sessionData, productData(description = "A lovely candle"))

        assertThat(section?.analyticsId).isNotBlank()
    }

    @Test
    fun `does not set the section type, which the decorator stamps centrally`() {
        val section = producer.produces(sessionData, productData(description = "A lovely candle"))

        assertThat(section?.type).isNull()
    }

    @Test
    fun `returns null when the product has no description`() {
        assertThat(producer.produces(sessionData, productData(description = null))).isNull()
    }

    private fun productData(description: String?): EnhancedProductProducer.EnhancedProductData {
        return EnhancedProductProducer.EnhancedProductData(
            product = Product(token = "p_1"),
            capitalizedProductName = UserTranslatedString(translated = "Candle"),
            capitalizedProductDescription = description?.let { UserTranslatedString(translated = it) },
            madeIn = null,
        )
    }
}
