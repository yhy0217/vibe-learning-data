package com.faire.pdp.producers

import com.faire.core.protos.toDimension
import com.faire.core.protos.toWeight
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.ProductMetafield

private val WEIGHT_KEYWORDS = listOf(
    "weight",
)

private val DIMENSION_KEYWORDS = listOf(
    "width",
    "length",
    "height",
    "dimension",
)

/**
 * Suppresses free-text weight/dimension metafields when an option already carries the equivalent structured
 * measurement, so the PDP does not render a duplicate or conflicting value next to the structured one.
 *
 * Takes the options' measurements rather than a product because the monolith producer reads them off
 * `ProductOption` while the Layout port reads them off `LayoutProductOption`. Keeping the decision here means the
 * two cannot drift into filtering differently.
 */
object MeasurementMetafieldFilter {
    fun filterMeasurementMetafields(
        metafields: List<ProductMetafield>,
        optionMeasurements: List<Measurements?>,
    ): List<ProductMetafield> {
        val anyOptionsHaveDimension = optionMeasurements.any { it?.let(::dimensionIsSet) ?: false }
        val anyOptionsHaveWeights = optionMeasurements.any { it?.let(::weightIsSet) ?: false }

        val anyMeasurementsSet = anyOptionsHaveWeights || anyOptionsHaveDimension
        if (!anyMeasurementsSet) {
            return metafields
        }

        return metafields.filterNot { metafield ->
            val shouldFilterWeight = anyOptionsHaveWeights &&
                metafieldMatchesKeywords(metafield.name, WEIGHT_KEYWORDS)
            val shouldFilterDimension = anyOptionsHaveDimension &&
                metafieldMatchesKeywords(metafield.name, DIMENSION_KEYWORDS)

            shouldFilterWeight || shouldFilterDimension
        }
    }

    private fun metafieldMatchesKeywords(metafieldName: String, keywords: List<String>): Boolean =
        keywords.any { keyword -> metafieldName.contains(keyword, ignoreCase = true) }

    private fun weightIsSet(measurements: Measurements): Boolean {
        val weight = measurements.toWeight()
        return weight.weightValue != null && weight.weightUnit != null
    }

    private fun dimensionIsSet(measurements: Measurements): Boolean {
        val dimension = measurements.toDimension()
        return dimension.unit != null &&
            listOfNotNull(dimension.height, dimension.length, dimension.width).isNotEmpty()
    }
}
