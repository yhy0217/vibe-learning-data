package com.faire.catalogs.bulk_products.validators.service

import com.faire.common.mapNotNullToSet
import com.faire.proto.data.ProductOption

internal object PrepackOptionMismatchValidator {
    fun <T> findKeysWithMismatched(
        optionsInPrepacks: Map<String, List<ProductOption>>,
        valueExtractor: (ProductOption) -> T?,
    ): List<String> = optionsInPrepacks.asSequence()
        .filter { options -> options.value.mapNotNullToSet(valueExtractor).size > 1 }
        .map { it.key }
        .toList()
}
