package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toImperial
import com.faire.core.protos.toMetric
import com.faire.core.protos.toWeightAndDimension
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.producers.CategoryInformationSectionBuilders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product.MeasurementFormatter
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.Weight
import com.faire.settings.Settings
import com.faire.settings.definitions.ConfigurationSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Takes the taxonomy attribute values as an input rather than reading `Product.attributeValues` — see
 * [ProductTaxonomyAttributeValuesProducer] for why Layout cannot use that field.
 *
 * The per-option structured measurements do come off the converted product: [LayoutProductOption] replicates them,
 * so the converter carries them through and this half of the producer is a literal move.
 *
 * `retailerCountry` is deliberately unqualified, unlike the monolith's `@RetailerCountry`. Producers V3 matches an
 * input on its qualifier as well as its type, and [RetailerCountryProducer] is the only node in this graph emitting
 * `Country?`, so qualifying this parameter would leave it unsatisfiable.
 */
@Singleton
@RunOnRequestThread
internal class DimensionsAndWeightInfoSectionProducer @Inject constructor(
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val measurementFormatter: MeasurementFormatter,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produces(
        productData: EnhancedProductProducer.EnhancedProductData,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        retailerCountry: Country?,
    ): CategoryInformationSection? {
        val lqDimensionsSubsection = lqProductLevelSubsection(
            attributeValues = attributeValues,
            slugSetting = LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG,
            labelKey = "pdp.dimensions_and_weight.dimensions_label",
        )
        val lqWeightSubsection = lqProductLevelSubsection(
            attributeValues = attributeValues,
            slugSetting = LQ_PDP_WEIGHT_ATTRIBUTE_SLUG,
            labelKey = "pdp.dimensions_and_weight.weight_label",
        )

        val optionSubsections = productData.product.options.flatMap { option ->
            optionSubsections(
                option = option,
                retailerCountry = retailerCountry,
                emitDimensions = lqDimensionsSubsection == null,
                emitWeight = lqWeightSubsection == null,
            )
        }
        val subsections = listOfNotNull(lqDimensionsSubsection) +
            optionSubsections +
            listOfNotNull(lqWeightSubsection)
        if (subsections.isEmpty()) return null

        return CategoryInformationSection(
            analyticsId = CategoryInformationSectionBuilders.generateAnalyticsId(),
            title = CategoryInformationSectionBuilders.sectionTitle(stringTranslator.get("pdp.dimensions_and_weight.section_title")),
            subsections = subsections,
        )
    }

    // LQ-extracted dimensions/weight live at the product level as free-text taxonomy attribute values.
    // When populated, they replace the per-option structured measurement (which often is not set on
    // products whose source data only carries a textual description) for that single dimension/weight row.
    private fun lqProductLevelSubsection(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        slugSetting: ConfigurationSetting<String, Unit>,
        labelKey: String,
    ): CategoryInformationSubsection? {
        val lqSlug = settings.get(slugSetting).takeIf { it.isNotBlank() } ?: return null
        val value = attributeValues
            .firstOrNull { it.attribute?.slug == lqSlug }
            ?.let(::lqAttributeValue)
            ?: return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(label = stringTranslator.get(labelKey), value = value)
    }

    private fun lqAttributeValue(attributeValues: ProductTaxonomyAttributeValues): String? =
        attributeValues.values.firstOrNull()?.strValue?.takeIf { it.isNotBlank() }

    private fun optionSubsections(
        option: ProductOption,
        retailerCountry: Country?,
        emitDimensions: Boolean,
        emitWeight: Boolean,
    ): List<CategoryInformationSubsection> {
        val measurements = option.measurements ?: return listOf()
        val optionToken = option.token
        if (optionToken == null) {
            logger.error(
                "ProductOption has measurements but no token; skipping",
                mapOf("measurements" to measurements.toString()),
            )
            return listOf()
        }
        val (weight, dimension) = measurements.toWeightAndDimension()
        return listOfNotNull(
            if (emitDimensions) {
                measurementSubsection(
                    labelKey = "pdp.dimensions_and_weight.dimensions_label",
                    optionToken = optionToken,
                    value = dimensionsValue(dimension, retailerCountry, optionToken),
                )
            } else {
                null
            },
            if (emitWeight) {
                measurementSubsection(
                    labelKey = "pdp.dimensions_and_weight.weight_label",
                    optionToken = optionToken,
                    value = weightValue(weight, retailerCountry, optionToken),
                )
            } else {
                null
            },
        )
    }

    private fun measurementSubsection(
        labelKey: String,
        optionToken: String,
        value: String?,
    ): CategoryInformationSubsection? {
        if (value == null) return null
        return CategoryInformationSectionBuilders.labeledFaireTextSubsection(
            label = stringTranslator.get(labelKey),
            value = value,
            productOptionsToDisplayThisFor = listOf(optionToken),
        )
    }

    private fun dimensionsValue(
        dimension: Dimension,
        retailerCountry: Country?,
        optionToken: String,
    ): String? {
        val sides = listOfNotNull(dimension.height, dimension.length, dimension.width)
        if (sides.isEmpty()) return null
        if (dimension.unit == null) {
            logger.error(
                "ProductOption has dimension values but no unit; skipping",
                mapOf("optionToken" to optionToken),
            )
            return null
        }

        return measurementFormatter.getDimensionsMetricAndImperialValue(
            metricDimension = dimension.toMetric(),
            imperialDimension = dimension.toImperial(),
            retailerCountry = retailerCountry,
            localeKey = localeKeyProvider.get(),
        )
    }

    private fun weightValue(
        weight: Weight,
        retailerCountry: Country?,
        optionToken: String,
    ): String? {
        if (weight.weightValue == null) return null
        if (weight.weightUnit == null) {
            logger.error(
                "ProductOption has weight value but no unit; skipping",
                mapOf("optionToken" to optionToken),
            )
            return null
        }

        return measurementFormatter.getWeightMetricAndImperialValue(
            metricWeight = weight.toMetric(),
            imperialWeight = weight.toImperial(),
            retailerCountry = retailerCountry,
            localeKey = localeKeyProvider.get(),
        )
    }
}
