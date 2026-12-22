package com.faire.product_detail_page.producers

import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INGREDIENTS_TOKEN = "ta_ingredients"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class IngredientsInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()

    private val producer = IngredientsInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { settings.get(INGREDIENTS_ATTRIBUTE_TOKEN) } returns
            INGREDIENTS_TOKEN.toToken<TAXONOMY_ATTRIBUTE>()
    }

    @Test
    fun `builds the active ingredients subsection from the text attribute`() {
        val section = producer.produces(listOf(ingredientsText("Beeswax, soy")))

        val faireText = section!!.subsections.single().faireText
        assertThat(faireText?.text?.segments?.map { it.content })
            .containsExactly("pdp.ingredients.active_ingredients_label", " Beeswax, soy")
    }

    @Test
    fun `skips the active ingredients subsection when the text attribute has multiple values`() {
        val multiValued = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = INGREDIENTS_TOKEN),
            values = listOf(
                ProductTaxonomyAttributeValue(strValue = "Beeswax"),
                ProductTaxonomyAttributeValue(strValue = "Soy"),
            ),
        )

        assertThat(producer.produces(listOf(multiValued))).isNull()
    }

    @Test
    fun `skips the active ingredients subsection when the value is blank`() {
        assertThat(producer.produces(listOf(ingredientsText("   ")))).isNull()
    }

    @Test
    fun `builds sorted, de-duplicated tag lists for diet and allergens`() {
        val section = producer.produces(
            listOf(
                tagged(FoodAndBeverageAttributeSlugs.DIET.id, "Vegan", "Gluten-free", "Vegan"),
                tagged(FoodAndBeverageAttributeSlugs.ALLERGENS.id, "Nuts"),
            ),
        )

        val tagLists = section!!.subsections.mapNotNull { it.tagList }
        assertThat(tagLists).hasSize(2)
        assertThat(tagLists[0].tags.map { it.label }).containsExactly("Gluten-free", "Vegan")
        assertThat(tagLists[1].tags.map { it.label }).containsExactly("Nuts")
    }

    @Test
    fun `returns null when the product has no ingredient attributes at all`() {
        assertThat(producer.produces(listOf())).isNull()
    }

    private fun ingredientsText(value: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = INGREDIENTS_TOKEN),
            values = listOf(ProductTaxonomyAttributeValue(strValue = value)),
        )
    }

    private fun tagged(slug: String, vararg values: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug),
            values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
        )
    }
}
