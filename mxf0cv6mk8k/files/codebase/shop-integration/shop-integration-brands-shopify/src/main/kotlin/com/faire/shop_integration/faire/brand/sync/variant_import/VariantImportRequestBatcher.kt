package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.proto.product.BrandProductOptionUpdate

private const val MIN_NEW_OPTIONS_PER_REQUEST = 1
private const val MAX_NEW_OPTIONS_PER_REQUEST = 50

internal enum class VariantImportRequestKind {
    SINGLE_REQUEST,
    VARIATION_UPDATES,
    NEW_OPTIONS,
}

internal data class VariantImportRequestBatch<K>(
    val kind: VariantImportRequestKind,
    val optionsToCreate: Map<K, BrandProductOptionUpdate>,
    val optionsToUpdate: List<BrandProductOptionUpdate>,
)

internal object VariantImportRequestBatcher {
    fun <K> split(
        optionsToCreate: Map<K, BrandProductOptionUpdate>,
        optionsToUpdate: List<BrandProductOptionUpdate>,
        unchangedOptionUpdateTokens: Set<String>,
        maxNewOptionsPerRequest: Int,
        isBatchingEnabled: Boolean,
    ): List<VariantImportRequestBatch<K>> {
        val newOptionsPerRequest = maxNewOptionsPerRequest.coerceIn(MIN_NEW_OPTIONS_PER_REQUEST, MAX_NEW_OPTIONS_PER_REQUEST)
        if (!isBatchingEnabled || optionsToCreate.size <= newOptionsPerRequest) {
            return listOf(
                VariantImportRequestBatch(
                    kind = VariantImportRequestKind.SINGLE_REQUEST,
                    optionsToCreate = optionsToCreate,
                    optionsToUpdate = optionsToUpdate,
                ),
            )
        }

        val variationUpdates = VariantImportRequestBatch<K>(
            kind = VariantImportRequestKind.VARIATION_UPDATES,
            optionsToCreate = mapOf(),
            optionsToUpdate = optionsToUpdate.filterNot { it.token in unchangedOptionUpdateTokens },
        )
        val newOptions = optionsToCreate.entries.chunked(newOptionsPerRequest).map { chunk ->
            VariantImportRequestBatch(
                kind = VariantImportRequestKind.NEW_OPTIONS,
                optionsToCreate = chunk.associate { it.key to it.value },
                optionsToUpdate = listOf(),
            )
        }

        return listOf(variationUpdates) + newOptions
    }
}
