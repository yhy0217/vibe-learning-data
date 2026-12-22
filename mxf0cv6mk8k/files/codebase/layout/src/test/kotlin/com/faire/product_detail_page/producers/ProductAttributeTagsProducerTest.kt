package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductAttributeTagsProducerTest {

    private val producer = ProductAttributeTagsProducer()

    @Test
    fun `returns no tags for a product that is not food and beverage`() {
        val tags = producer.produces(listOf(pill("Vegan")), isFoodAndBeverage = false)

        assertThat(tags).isEmpty()
    }

    @Test
    fun `includes only attributes flagged to display as a pill`() {
        val tags = producer.produces(
            listOf(pill("Vegan"), notPill("Internal note")),
            isFoodAndBeverage = true,
        )

        assertThat(tags.map { it.displayName }).containsExactly("Vegan")
    }

    @Test
    fun `skips an attribute whose displayAsPill is unset rather than throwing`() {
        val unset = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = "ta-unset"),
            values = listOf(ProductTaxonomyAttributeValue(value_ = "Unset")),
        )

        assertThat(producer.produces(listOf(unset), isFoodAndBeverage = true)).isEmpty()
    }

    @Test
    fun `sorts alphabetically, accent-insensitively, when no value starts with a digit`() {
        val tags = producer.produces(
            listOf(pill("Éclair"), pill("Almond"), pill("Butter")),
            isFoodAndBeverage = true,
        )

        assertThat(tags.map { it.displayName }).containsExactly("Almond", "Butter", "Éclair")
    }

    @Test
    fun `preserves the original order when any value starts with a digit`() {
        val tags = producer.produces(
            listOf(pill("12 months"), pill("1 month"), pill("2 months")),
            isFoodAndBeverage = true,
        )

        assertThat(tags.map { it.displayName }).containsExactly("12 months", "1 month", "2 months")
    }

    @Test
    fun `flattens every value of a multi-valued attribute into its own tag`() {
        val multi = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = "ta-diet", displayAsPill = true),
            values = listOf(
                ProductTaxonomyAttributeValue(value_ = "Vegan"),
                ProductTaxonomyAttributeValue(value_ = "Kosher"),
            ),
        )

        val tags = producer.produces(listOf(multi), isFoodAndBeverage = true)

        assertThat(tags.map { it.displayName }).containsExactly("Kosher", "Vegan")
    }

    @Test
    fun `drops values with no display string`() {
        val valueless = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = "ta-diet", displayAsPill = true),
            values = listOf(ProductTaxonomyAttributeValue(strValue = "only-str-value")),
        )

        assertThat(producer.produces(listOf(valueless), isFoodAndBeverage = true)).isEmpty()
    }

    @Test
    fun `returns no tags when the product has no attribute values`() {
        assertThat(producer.produces(listOf(), isFoodAndBeverage = true)).isEmpty()
    }

    private fun pill(value: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = "ta-$value", displayAsPill = true),
            values = listOf(ProductTaxonomyAttributeValue(value_ = value)),
        )
    }

    private fun notPill(value: String): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(slug = "ta-$value", displayAsPill = false),
            values = listOf(ProductTaxonomyAttributeValue(value_ = value)),
        )
    }
}
