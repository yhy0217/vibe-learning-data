package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.CategoryInformationSectionBuilders.faireTextSubsection
import com.faire.pdp.producers.CategoryInformationSectionBuilders.sectionTitle
import com.faire.product.MaskSafetyNoticeProvider
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.Product
import com.faire.proto.data.UserTranslatedString
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SafetyInfoSectionProducerTest {
    private val maskSafetyNoticeProvider = mockk<MaskSafetyNoticeProvider>()

    private val producer = SafetyInfoSectionProducer(maskSafetyNoticeProvider)

    private val product = Product(token = "p_test_product")

    @Test
    fun `produces no section when the product has no mask safety notice`() {
        every { maskSafetyNoticeProvider.getMaskSafetyInformationForProduct(product) } returns null

        assertThat(produce()).isNull()
    }

    @Test
    fun `builds the section from the provider's title and body`() {
        every { maskSafetyNoticeProvider.getMaskSafetyInformationForProduct(product) } returns
            MaskSafetyNoticeProvider.MaskSafetyInformation(title = "Safety", body = "Wear responsibly")

        val section = checkNotNull(produce())

        assertThat(section.title).isEqualTo(sectionTitle("Safety"))
        assertThat(section.subsections).containsExactly(faireTextSubsection("Wear responsibly"))
    }

    @Test
    fun `stamps an analytics id on the section`() {
        every { maskSafetyNoticeProvider.getMaskSafetyInformationForProduct(product) } returns
            MaskSafetyNoticeProvider.MaskSafetyInformation(title = "Safety", body = "Wear responsibly")

        assertThat(checkNotNull(produce()).analyticsId).isNotBlank()
    }

    private fun produce(): CategoryInformationSection? = producer.produces(
        productData = EnhancedProductProducer.EnhancedProductData(
            product = product,
            capitalizedProductName = UserTranslatedString(translated = "A Product"),
            capitalizedProductDescription = null,
            madeIn = null,
        ),
    )
}
