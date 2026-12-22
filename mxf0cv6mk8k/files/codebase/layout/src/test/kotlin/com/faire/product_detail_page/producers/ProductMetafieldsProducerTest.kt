package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.taxonomy.LayoutProductMetafieldsFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.ProductMetafields
import com.faire.taxonomy.TaxonomyAttributeRelevance
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductMetafieldsProducerTest {
    private val productMetafieldsFetcher = mockk<LayoutProductMetafieldsFetcher>()
    private val producer = ProductMetafieldsProducer(productMetafieldsFetcher)

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `produces the metafields for a product`() {
        val metafield = metafield("material")
        stubMetafields(metafield)

        val result = produce()

        assertThat(result.productMetafields).containsExactly(metafield)
    }

    @Test
    fun `produces an empty list when the product has no metafields`() {
        stubMetafields()

        val result = produce()

        assertThat(result.productMetafields).isEmpty()
    }

    @Test
    fun `suppresses weight metafields when an option carries a structured weight`() {
        val weightMetafield = metafield("Item weight")
        val otherMetafield = metafield("material")
        stubMetafields(weightMetafield, otherMetafield)

        val result = produce(Measurements(massUnit = MassUnit.GRAMS, weight = 150.0))

        assertThat(result.productMetafields).containsExactly(otherMetafield)
    }

    @Test
    fun `suppresses dimension metafields when an option carries structured dimensions`() {
        val dimensionMetafield = metafield("Package width")
        val weightMetafield = metafield("Item weight")
        stubMetafields(dimensionMetafield, weightMetafield)

        val result = produce(
            Measurements(distanceUnit = DistanceUnit.CENTIMETERS, length = 10.0, width = 4.0, height = 2.0),
        )

        // Only dimensions are set, so the weight metafield is still the only source of weight and survives.
        assertThat(result.productMetafields).containsExactly(weightMetafield)
    }

    /**
     * The Layout replica always wires a present `measurements` message, mirroring the monolith's non-optional
     * `physical_measurements` row. Presence alone must not count as "has measurements", or every
     * weight/dimension metafield would be suppressed for every product.
     */
    @Test
    fun `keeps measurement metafields when the option measurements are present but empty`() {
        val weightMetafield = metafield("Item weight")
        val dimensionMetafield = metafield("Package width")
        stubMetafields(weightMetafield, dimensionMetafield)

        val result = produce(Measurements())

        assertThat(result.productMetafields).containsExactly(weightMetafield, dimensionMetafield)
    }

    @Test
    fun `keeps measurement metafields when a weight value has no unit`() {
        val weightMetafield = metafield("Item weight")
        stubMetafields(weightMetafield)

        val result = produce(Measurements(weight = 150.0))

        assertThat(result.productMetafields).containsExactly(weightMetafield)
    }

    private fun produce(vararg optionMeasurements: Measurements): ProductMetafields =
        producer.produces(baseProductData(optionMeasurements.toList()))

    private fun stubMetafields(vararg metafields: ProductMetafield) {
        every { productMetafieldsFetcher.getMetafieldsForProduct(productToken) } returns metafields.toList()
    }

    private fun metafield(name: String): ProductMetafield = ProductMetafield(
        productToken = productToken,
        name = name,
        value = "value-for-$name",
        relevance = TaxonomyAttributeRelevance.MEDIUM,
        modelVersion = "test-model",
    )

    /**
     * Measurements are seeded on [BaseProductProducer.BaseProductData.nonDeletedOptionMeasurements] rather than on
     * the product's own `options`, because that is where production reads them from: `LayoutProduct.options` is the
     * narrower purchasable-only list, so seeding them there would pin the wrong source.
     */
    private fun baseProductData(
        nonDeletedOptionMeasurements: List<Measurements>,
    ): BaseProductProducer.BaseProductData = BaseProductProducer.BaseProductData(
        product = LayoutProduct(
            token = productToken.id,
            options = listOf(),
        ),
        nonDeletedOptionMeasurements = nonDeletedOptionMeasurements,
        userTranslatedProductName = UserTranslatedString(),
        productMadeIn = Country.CAN,
    )
}
