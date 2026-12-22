package com.faire.catalogs.products.service

import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap.Entry

internal object VariationMapEntryValueAdditionClassifier {
    fun onlyAddsValues(current: Entry, input: Entry): Boolean {
        return input.name == current.name &&
            input.type == current.type &&
            input.values.size > current.values.size &&
            input.values.containsAll(current.values)
    }
}
