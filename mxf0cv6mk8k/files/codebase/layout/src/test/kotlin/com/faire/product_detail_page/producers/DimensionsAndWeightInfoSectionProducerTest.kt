package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.product.MeasurementFormatter
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTION_TOKEN = "po_1"
private const val LQ_SLUG = "lq-dimensions"
private const val DIMENSIONS_LABEL_KEY = "pdp.dimensions_and_weight.dimensions_label"
private const val WEIGHT_LABEL_KEY = "pdp.dimensions_and_weight.weight_label"
private val DIMENSIONS = Measurements(
    distanceUnit = DistanceUnit.CENTIMETERS,
    length = 10.0,
    width = 4.0,
    height = 2.0,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class DimensionsAndWeightInfoSectionProducerTest {
    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val measurementFormatter = mockk<MeasurementFormatter>()
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()

    private val producer = DimensionsAndWeightInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
        measurementFormatter = measurementFormatter,
        localeKeyProvider = localeKeyProvider,
    )

    @BeforeEach
    fun setUp() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns ""
        every { measurementFormatter.getDimensionsMetricAndImperialValue(any(), any(), any(), any()) } returns "10 cm"
        every { measurementFormatter.getWeightMetricAndImperialValue(any(), any(), any(), any()) } returns "150 g"
    }

    @Test
    fun `produces null when no option carries a measurement and no lq value exists`() {
        assertThat(produce(option(measurements = null))).isNull()
    }

    @Test
    fun `produces a dimensions subsection scoped to the option that carries the measurement`() {
        val result = produce(option(measurements = DIMENSIONS))

        val subsection = result!!.subsections.single()
        assertThat(subsection.productOptionsToDisplayThisFor).containsExactly(OPTION_TOKEN)
        assertThat(subsection.label()).isEqualTo(DIMENSIONS_LABEL_KEY)
    }

    @Test
    fun `produces both a dimensions and a weight subsection when the option carries both`() {
        val result = produce(option(measurements = DIMENSIONS.copy(massUnit = MassUnit.GRAMS, weight = 150.0)))

        assertThat(result!!.subsections.map { it.label() })
            .containsExactly(DIMENSIONS_LABEL_KEY, WEIGHT_LABEL_KEY)
    }

    /**
     * Every option gets its own row, scoped to itself, rather than one row for the product — the PDP renders the
     * matching row as the buyer switches option.
     */
    @Test
    fun `produces a subsection per option`() {
        val result = produce(
            option(measurements = DIMENSIONS, token = "po_1"),
            option(measurements = DIMENSIONS, token = "po_2"),
        )

        assertThat(result!!.subsections.map { it.productOptionsToDisplayThisFor.single() })
            .containsExactly("po_1", "po_2")
    }

    @Test
    fun `produces no dimensions subsection when the option has dimension values but no unit`() {
        val result = produce(option(measurements = Measurements(length = 10.0, width = 4.0, height = 2.0)))

        assertThat(result).isNull()
    }

    @Test
    fun `produces no weight subsection when the option has a weight value but no unit`() {
        val result = produce(option(measurements = Measurements(weight = 150.0)))

        assertThat(result).isNull()
    }

    /**
     * The LQ-extracted product-level value replaces the per-option structured row for that one measurement. The
     * weight rows are unaffected, so the option's weight still renders.
     */
    @Test
    fun `an lq dimensions value replaces the per-option dimensions row`() {
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns LQ_SLUG

        val result = produce(
            option(measurements = DIMENSIONS.copy(massUnit = MassUnit.GRAMS, weight = 150.0)),
            attributeValues = listOf(lqAttributeValues("12 x 4 x 2 inches")),
        )

        val labels = result!!.subsections.map { it.label() }
        assertThat(labels).containsExactly(DIMENSIONS_LABEL_KEY, WEIGHT_LABEL_KEY)
        // The LQ row is product-level, so unlike the option rows it is not scoped to an option.
        assertThat(result.subsections.first().productOptionsToDisplayThisFor).isEmpty()
    }

    @Test
    fun `an lq value is ignored when its slug does not match the configured setting`() {
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns LQ_SLUG

        val result = produce(
            option(measurements = DIMENSIONS),
            attributeValues = listOf(lqAttributeValues("12 inches", slug = "some-other-slug")),
        )

        val subsection = result!!.subsections.single()
        assertThat(subsection.productOptionsToDisplayThisFor).containsExactly(OPTION_TOKEN)
    }

    @Test
    fun `an lq value is ignored when it is blank`() {
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns LQ_SLUG

        val result = produce(
            option(measurements = DIMENSIONS),
            attributeValues = listOf(lqAttributeValues("  ")),
        )

        assertThat(result!!.subsections.single().productOptionsToDisplayThisFor).containsExactly(OPTION_TOKEN)
    }

    /**
     * `LayoutProductOption.token` is optional on the wire, so the converted option can reach this producer without
     * one. There is nothing to scope the row to, so it is dropped rather than rendered against every option.
     */
    @Test
    fun `produces no subsection for an option with measurements but no token`() {
        assertThat(produce(option(measurements = DIMENSIONS, token = null))).isNull()
    }

    private fun produce(
        vararg options: ProductOption,
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): CategoryInformationSection? = producer.produces(
        productData = EnhancedProductProducer.EnhancedProductData(
            product = Product(token = "p_1", options = options.toList()),
            capitalizedProductName = UserTranslatedString(translated = "Candle"),
            capitalizedProductDescription = null,
            madeIn = null,
        ),
        attributeValues = attributeValues,
        retailerCountry = Country.USA,
    )

    private fun option(measurements: Measurements?, token: String? = OPTION_TOKEN): ProductOption = ProductOption(
        token = token,
        measurements = measurements,
    )

    private fun lqAttributeValues(value: String, slug: String = LQ_SLUG): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(slug = slug),
        values = listOf(ProductTaxonomyAttributeValue(strValue = value)),
    )

    /** The label is the first rich-text segment; the formatted value follows it as a second segment. */
    private fun CategoryInformationSubsection.label(): String? = faireText?.text?.segments?.firstOrNull()?.content
}
