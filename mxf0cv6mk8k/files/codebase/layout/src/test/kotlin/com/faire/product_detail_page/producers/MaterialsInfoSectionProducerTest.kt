package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType.CONSTRAINED_STRING_MULTI
import com.faire.proto.data.TaxonomyAttributeType.INTEGER
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LQ_MATERIAL_SLUG = "ta-lq-material"
private const val LQ_FABRIC_SLUG = "ta-lq-fabric"
private const val BRAND_MATERIAL_SLUG = "ta-material"
private const val BRAND_FABRIC_SLUG = "ta-fabric"
private const val GPT_TOKEN = "ta_gpt"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class MaterialsInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()

    private val producer = MaterialsInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns LQ_MATERIAL_SLUG
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns LQ_FABRIC_SLUG
        every { settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf(BRAND_MATERIAL_SLUG)
        every { settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf(BRAND_FABRIC_SLUG)
        every { settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf(GPT_TOKEN)
    }

    @Test
    fun `prefers the LQ material value over the brand material attribute`() {
        val section = producer.produces(
            listOf(
                textValue(slug = LQ_MATERIAL_SLUG, value = "Recycled cotton"),
                multiValue(slug = BRAND_MATERIAL_SLUG, values = listOf("Cotton")),
            ),
        )

        assertThat(section!!.subsections.mapNotNull { it.faireText?.text?.segments?.single()?.content })
            .contains("Recycled cotton")
            .doesNotContain("Cotton")
    }

    @Test
    fun `renders an LQ value without an AI summary disclaimer`() {
        val section = producer.produces(listOf(textValue(LQ_MATERIAL_SLUG, "Recycled cotton")))

        assertThat(section!!.subsections.map { it.faireText?.text?.segments?.single()?.content })
            .containsExactly("Recycled cotton")
    }

    @Test
    fun `folds fabric values in alongside material values`() {
        val section = producer.produces(
            listOf(
                multiValue(BRAND_MATERIAL_SLUG, listOf("Cotton")),
                multiValue(BRAND_FABRIC_SLUG, listOf("Denim")),
            ),
        )

        assertThat(section!!.subsections.mapNotNull { it.faireText?.text?.segments?.single()?.content })
            .containsExactly("Cotton", "Denim")
    }

    @Test
    fun `excludes GPT-generated attributes`() {
        val section = producer.produces(
            listOf(
                multiValue(BRAND_MATERIAL_SLUG, listOf("Cotton")),
                multiValue(BRAND_MATERIAL_SLUG, listOf("Soy wax")).copy(
                    attribute = ProductTaxonomyAttribute(
                        slug = BRAND_MATERIAL_SLUG,
                        token = GPT_TOKEN,
                        type = CONSTRAINED_STRING_MULTI,
                    ),
                ),
            ),
        )

        assertThat(section!!.subsections.mapNotNull { it.faireText?.text?.segments?.single()?.content })
            .containsExactly("Cotton")
    }

    @Test
    fun `drops numeric attribute types rather than rendering them`() {
        val numeric = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = BRAND_MATERIAL_SLUG, type = INTEGER),
            values = listOf(ProductTaxonomyAttributeValue(intValue = 5L)),
        )

        assertThat(producer.produces(listOf(numeric))).isNull()
    }

    @Test
    fun `returns null when there are no material or fabric values`() {
        assertThat(producer.produces(listOf())).isNull()
    }

    private fun textValue(slug: String, value: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug, type = TEXT),
            values = listOf(ProductTaxonomyAttributeValue(strValue = value)),
        )
    }

    private fun multiValue(slug: String, values: List<String>): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug, type = CONSTRAINED_STRING_MULTI),
            values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
        )
    }
}
