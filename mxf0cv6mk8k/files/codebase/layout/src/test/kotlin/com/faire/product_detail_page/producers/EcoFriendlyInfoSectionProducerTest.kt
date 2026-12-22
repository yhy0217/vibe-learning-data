package com.faire.product_detail_page.producers

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MATERIALS_SLUG = "ta-product-materials-eco-friendly"
private const val PACKAGING_SLUG = "ta-packaging-eco-friendly"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class EcoFriendlyInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)

    private val producer = EcoFriendlyInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
    }

    @Test
    fun `builds one tag list and one modal section per eco-friendly attribute group`() {
        val section = producer.produces(
            listOf(
                tagged(PACKAGING_SLUG, "Recyclable"),
                tagged(MATERIALS_SLUG, "Organic"),
            ),
        )

        assertThat(section!!.subsections).hasSize(2)
        assertThat(section.modalSections).hasSize(2)
        // Spec order is materials, packaging, production -- not the order the values arrived in.
        assertThat(section.modalSections.map { it.headerText }).containsExactly(
            "pdp.eco_friendly.product_materials_subsection_title",
            "pdp.eco_friendly.packaging_subsection_title",
        )
    }

    @Test
    fun `sorts tags accent-insensitively and de-duplicates them`() {
        val section = producer.produces(
            listOf(tagged(MATERIALS_SLUG, "Órganic", "Bamboo", "Bamboo")),
        )

        val tags = section!!.subsections.single().tagList?.tags?.map { it.label }
        assertThat(tags).containsExactly("Bamboo", "Órganic")
    }

    @Test
    fun `skips values that are blank`() {
        val section = producer.produces(listOf(tagged(MATERIALS_SLUG, "Organic", "  ")))

        assertThat(section!!.subsections.single().tagList?.tags?.map { it.label }).containsExactly("Organic")
    }

    @Test
    fun `returns null when no eco-friendly attributes are present`() {
        assertThat(producer.produces(listOf(tagged("ta-unrelated", "Nope")))).isNull()
    }

    private fun tagged(slug: String, vararg values: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug),
            values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
        )
    }
}
