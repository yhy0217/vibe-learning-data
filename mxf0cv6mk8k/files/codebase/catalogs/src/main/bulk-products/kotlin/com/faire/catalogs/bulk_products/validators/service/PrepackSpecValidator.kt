package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.service.PrePackSpec
import com.faire.core.protos.isSize
import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.proto.data.ProductOption

internal object PrepackSpecValidator {
    sealed interface Error {
        data class DuplicateKeys(val keys: Set<String>) : Error
        data class MissingContinuousSizes(val prepackKey: String, val availableSizes: String) : Error
        data class SizeOrderDisagrees(val prepackKey: String, val otherPrepackKey: String) : Error
    }

    fun validate(prePackSpecs: List<PrePackSpec>, productOptions: List<ProductOption>): Error? {
        val prePacksByKey = prePackSpecs.groupBy { it.key() }
        val duplicateKeys = prePacksByKey.filterKeys { prePacksByKey.getValue(it).size > 1 }.keys
        if (duplicateKeys.isNotEmpty()) return Error.DuplicateKeys(duplicateKeys)

        val productSizes = productOptions.asSequence()
            .mapNotNull { option -> option.variations.firstOrNull { it.isSize() }?.value_ }
            .distinct()
            .toList()

        for ((idx, prePackSpec) in prePackSpecs.withIndex()) {
            val prepackSizes = prePackSpec.sizesAndQuantities.map { it.sizeValue }
            if (!isContiguousSublist(prepackSizes, productSizes)) {
                return Error.MissingContinuousSizes(prePackSpec.key(), productSizes.joinToString(EN_DASH))
            }
            for (otherPrePackSpec in prePackSpecs.drop(idx + 1)) {
                if (prePackSpec.containsSameSizesInDifferentOrderAs(otherPrePackSpec)) {
                    return Error.SizeOrderDisagrees(prePackSpec.key(), otherPrePackSpec.key())
                }
            }
        }
        return null
    }

    private fun isContiguousSublist(sub: List<String>, full: List<String>): Boolean {
        if (sub.isEmpty()) return true
        if (sub.size > full.size) return false
        for (start in 0..(full.size - sub.size)) {
            if (full.subList(start, start + sub.size) == sub) return true
        }
        return false
    }
}
