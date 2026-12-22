@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.persistence.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.google.common.hash.Hashing
import com.google.gson.Gson

internal object ProductCustomizationContentHasher {
    private const val HASH_VERSION_PREFIX = "v6"
    private val gson = Gson()

    fun hash(
        type: CustomizationType,
        fieldName: String?,
        instructions: String?,
        acceptedFileTypes: List<String>,
        activeAllowedValues: List<Pair<String, String>>,
    ): String {
        val sortedFileTypes = acceptedFileTypes.sorted()
        val sortedAllowedValues = activeAllowedValues.sortedBy { it.first }

        val hashInput = listOf(
            type.name,
            fieldName ?: "",
            instructions ?: "",
            sortedFileTypes,
            sortedAllowedValues,
        )

        val jsonString = gson.toJson(hashInput)
        val hash = Hashing.sha256().hashString(jsonString, Charsets.UTF_8).toString()
        return "$HASH_VERSION_PREFIX:$hash"
    }
}
