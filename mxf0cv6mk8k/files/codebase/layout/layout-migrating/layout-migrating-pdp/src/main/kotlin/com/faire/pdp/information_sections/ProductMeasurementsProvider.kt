package com.faire.pdp.information_sections

import com.faire.address.Country
import com.faire.common.UserTranslateStringUtils
import com.faire.core.protos.toImperial
import com.faire.core.protos.toMetric
import com.faire.core.protos.toWeightAndDimension
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.MeasurementFormatter
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.UserTranslatedAttribute
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductMeasurementsProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val measurementFormatter: MeasurementFormatter,
) {
    fun getMeasurementEntries(
        measurements: Measurements?,
        userLocaleKey: LocaleKey,
        retailerCountry: Country?,
    ): List<ProductInformationSectionsProvider.AttributeEntry> {
        if (measurements == null) {
            return listOf()
        }

        val (weight, dimension) = measurements.toWeightAndDimension()

        val weightEntry = getWeightEntry(
            weight,
            userLocaleKey,
            retailerCountry,
        )

        val dimensionsEntry = getDimensionsEntry(
            dimension,
            userLocaleKey,
            retailerCountry,
        )

        return listOfNotNull(weightEntry, dimensionsEntry)
    }

    private fun getWeightEntry(
        weight: Weight,
        userLocaleKey: LocaleKey,
        retailerCountry: Country?,
    ): ProductInformationSectionsProvider.AttributeEntry? {
        if (weight.weightValue == null || weight.weightUnit == null) {
            return null
        }

        return getWeightEntryWithMetricAndImperial(
            weight,
            userLocaleKey,
            retailerCountry,
        )
    }

    private fun getWeightEntryWithMetricAndImperial(
        weight: Weight,
        userLocaleKey: LocaleKey,
        retailerCountry: Country?,
    ): ProductInformationSectionsProvider.AttributeEntry {
        val metricWeight = weight.toMetric()
        val imperialWeight = weight.toImperial()

        val translatedWeight = measurementFormatter.formatWeightMetricAndImperial(
            metricWeight,
            imperialWeight,
            retailerCountry,
            userLocaleKey,
        )

        val weightValue = measurementFormatter.getWeightMetricAndImperialValue(
            metricWeight,
            imperialWeight,
            retailerCountry,
            userLocaleKey,
        )

        return ProductInformationSectionsProvider.AttributeEntry(
            text = UserTranslateStringUtils.createForLocale(
                translatedString = translatedWeight,
            ),
            attribute = UserTranslatedAttribute(
                name = UserTranslateStringUtils.createForLocale(
                    stringTranslator.get(userLocaleKey, "measurements.local_weight_information_label"),
                ),
                value_ = UserTranslateStringUtils.createForLocale(weightValue),
            ),
        )
    }

    private fun getDimensionsEntry(
        dimension: Dimension?,
        userLocaleKey: LocaleKey,
        retailerCountry: Country?,
    ): ProductInformationSectionsProvider.AttributeEntry? {
        if (dimension?.unit == null || listOfNotNull(dimension.height, dimension.length, dimension.width).isEmpty()) {
            return null
        }

        return getDimensionEntryWithMetricAndImperial(
            dimension,
            userLocaleKey,
            retailerCountry,
        )
    }

    private fun getDimensionEntryWithMetricAndImperial(
        dimension: Dimension,
        userLocaleKey: LocaleKey,
        retailerCountry: Country?,
    ): ProductInformationSectionsProvider.AttributeEntry {
        val metricDimension = dimension.toMetric()
        val imperialDimension = dimension.toImperial()

        val translatedDimensions = measurementFormatter.formatDimensionMetricAndImperial(
            metricDimension,
            imperialDimension,
            retailerCountry,
            userLocaleKey,
        )

        val dimensionsValue = measurementFormatter.getDimensionsMetricAndImperialValue(
            metricDimension,
            imperialDimension,
            retailerCountry,
            userLocaleKey,
        )

        return ProductInformationSectionsProvider.AttributeEntry(
            text = UserTranslateStringUtils.createForLocale(
                translatedString = translatedDimensions,
            ),
            attribute = UserTranslatedAttribute(
                name = UserTranslateStringUtils.createForLocale(
                    stringTranslator.get(userLocaleKey, "measurements.local_dimension_information_label"),
                ),
                value_ = UserTranslateStringUtils.createForLocale(dimensionsValue),
            ),
        )
    }
}
