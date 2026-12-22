package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.localization.StringTranslator
import com.faire.product.VariationMapViolation
import com.faire.product.VariationMapViolation.DuplicateOptions
import com.faire.product.VariationMapViolation.NoOptionNames
import com.faire.product.VariationMapViolation.OptionNamesDiffer
import com.faire.product.VariationMapViolation.OptionValuesMissing
import com.faire.product.findVariationMapViolation
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption

internal object OptionVariationErrorResolver {
    fun resolve(combinedOptions: List<ProductOption>, stringTranslator: StringTranslator): BulkImportError? {
        val violation = combinedOptions.findVariationMapViolation()
        if (violation != null) return violation.toError(stringTranslator)

        val repeatedOptionName = combinedOptions.asSequence()
            .filter { it.token == null && it.lifecycleState != SOFT_DELETED }
            .firstNotNullOfOrNull { it.repeatedOptionName() }
            ?: return null
        return stringTranslator.getError(
            "xlsx_bulk_uploader.error.option_name_repeated",
            mapOf("name" to repeatedOptionName),
        )
    }

    private fun VariationMapViolation.toError(stringTranslator: StringTranslator): BulkImportError = when (this) {
        is OptionNamesDiffer -> stringTranslator.getError(
            "xlsx_bulk_uploader.error.option_names_differ",
            mapOf("names" to optionNameSets.asSequence().flatten().filterNotNull().distinct().joinToString(", ")),
        )
        NoOptionNames -> stringTranslator.getError("xlsx_bulk_uploader.error.no_option_names")
        OptionValuesMissing -> stringTranslator.getError("xlsx_bulk_uploader.error.option_values_missing")
        is DuplicateOptions -> stringTranslator.getError(
            "xlsx_bulk_uploader.error.duplicate_option_values",
            mapOf("options" to variations.joinToString(", ") { "${it.name} = ${it.value_}" }),
        )
    }

    private fun ProductOption.repeatedOptionName(): String? {
        return variations.mapNotNull { it.name?.trim() }
            .groupingBy { it }
            .eachCount()
            .entries
            .firstOrNull { it.value > 1 }
            ?.key
    }
}
