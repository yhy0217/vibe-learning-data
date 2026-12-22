package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.TaxonomyAttributeRelevance
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MATERIAL_SLUG = "ta-jewelry-material"
private const val LQ_MATERIAL_SLUG = "ta-lq-material"
private val GPT_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>().id

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class MaterialMetafieldFilterTest {

    @Test
    fun `drops Material and Fabric metafields, case-insensitively, when a structured text value renders`() {
        val material = metafield(name = "Material")
        val fabric = metafield(name = " fabric ")
        val care = metafield(name = "Care")

        val result = filter(
            metafields = listOf(material, fabric, care),
            attributeValues = listOf(textValues(slug = MATERIAL_SLUG, strValue = "Gold Coated Brass")),
        )

        assertThat(result).containsExactly(care)
    }

    @Test
    fun `drops Material metafields when a constrained value renders`() {
        val result = filter(
            metafields = listOf(metafield(name = "Material")),
            attributeValues = listOf(constrainedValues(slug = MATERIAL_SLUG, value = "Brass")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `drops Material metafields when an LQ value renders, even if its token is excluded for structured slugs`() {
        val result = filter(
            metafields = listOf(metafield(name = "Material")),
            attributeValues = listOf(textValues(slug = LQ_MATERIAL_SLUG, strValue = "Brass", token = GPT_TOKEN)),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `keeps metafields whose names only contain the word material`() {
        val fillMaterial = metafield(name = "Fill Material")
        val baseMaterial = metafield(name = "Base Material")

        val result = filter(
            metafields = listOf(fillMaterial, baseMaterial),
            attributeValues = listOf(textValues(slug = MATERIAL_SLUG, strValue = "Gold Coated Brass")),
        )

        assertThat(result).containsExactly(fillMaterial, baseMaterial)
    }

    @Test
    fun `keeps metafields when the Materials section attribute is blank`() {
        val material = metafield(name = "Material")

        val result = filter(
            metafields = listOf(material),
            attributeValues = listOf(textValues(slug = MATERIAL_SLUG, strValue = "  ")),
        )

        assertThat(result).containsExactly(material)
    }

    @Test
    fun `keeps metafields when a structured attribute is excluded as GPT-generated`() {
        val material = metafield(name = "Material")

        val result = filter(
            metafields = listOf(material),
            attributeValues = listOf(textValues(slug = MATERIAL_SLUG, strValue = "Brass", token = GPT_TOKEN)),
        )

        assertThat(result).containsExactly(material)
    }

    @Test
    fun `keeps metafields when the only value is one the Materials section does not render for the type`() {
        val material = metafield(name = "Material")

        val result = filter(
            metafields = listOf(material),
            attributeValues = listOf(
                // A text attribute renders only strValue; a constrained one renders only value_.
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(slug = MATERIAL_SLUG, type = TaxonomyAttributeType.TEXT),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Brass")),
                ),
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(
                        slug = MATERIAL_SLUG,
                        type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    ),
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Brass")),
                ),
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(slug = MATERIAL_SLUG, type = TaxonomyAttributeType.INTEGER),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "925")),
                ),
            ),
        )

        assertThat(result).containsExactly(material)
    }

    @Test
    fun `keeps metafields when only attributes outside the Materials section have values`() {
        val material = metafield(name = "Material")

        val result = filter(
            metafields = listOf(material),
            attributeValues = listOf(constrainedValues(slug = "ta-color", value = "Gold")),
        )

        assertThat(result).containsExactly(material)
    }

    private fun filter(
        metafields: List<ProductMetafield>,
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): List<ProductMetafield> = MaterialMetafieldFilter.filterMaterialMetafields(
        metafields = metafields,
        attributeValues = attributeValues,
        lqMaterialsSlugs = setOf(LQ_MATERIAL_SLUG),
        structuredMaterialsSlugs = setOf(MATERIAL_SLUG),
        excludedStructuredAttributeTokens = setOf(GPT_TOKEN),
    )

    private fun metafield(name: String): ProductMetafield = ProductMetafield(
        productToken = Token.generate<PRODUCT>(),
        name = name,
        value = "Gold Vermeil",
        relevance = TaxonomyAttributeRelevance.HIGH,
        modelVersion = "gpt-5-nano",
    )

    private fun textValues(
        slug: String,
        strValue: String,
        token: String = Token.generate<TAXONOMY_ATTRIBUTE>().id,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(token = token, slug = slug, type = TaxonomyAttributeType.TEXT),
        values = listOf(ProductTaxonomyAttributeValue(strValue = strValue)),
    )

    private fun constrainedValues(slug: String, value: String): ProductTaxonomyAttributeValues =
        ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = slug, type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI),
            values = listOf(ProductTaxonomyAttributeValue(value_ = value)),
        )
}
