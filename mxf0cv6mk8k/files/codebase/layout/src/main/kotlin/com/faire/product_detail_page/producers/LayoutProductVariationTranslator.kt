package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.isSize
import com.faire.layout.persistence.DbLayoutProductVariationMap
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.persistence.ReadSession
import com.faire.product.EntryName
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption

/**
 * Applies translations of a product's variation-map entry names and values to its [LayoutProduct], as the
 * monolith's `DbBackendProduct.localize` does: the variation map's entries and values, and each option variation
 * through the entry and value it names. Converting the result derives option display names, variation order and
 * style groups from the translated text, so they follow.
 */
internal object LayoutProductVariationTranslator {
    data class VariationStringIds(
        val entryNames: Map<EntryName, LocalizableStringId>,
        val entryValues: Map<Pair<EntryName, String>, LocalizableStringId>,
    ) {
        val all: List<LocalizableStringId>
            get() = entryNames.values + entryValues.values
    }

    fun collectStringIds(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        variationMap: DbLayoutProductVariationMap,
    ): VariationStringIds {
        val entryNames = variationMap.entries.mapNotNull { entry ->
            entry.nameLocalizableStringId?.let { stringIdentifier ->
                entry.cid.name to LocalizableStringId(
                    productToken.id,
                    LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
                    stringIdentifier.value,
                )
            }
        }.toMap()
        val entryValues = variationMap.entries.flatMap { entry ->
            entry.valueEntries.mapNotNull { entryValue ->
                entryValue.valueLocalizableStringId?.let { stringIdentifier ->
                    (entry.cid.name to entryValue.cid.value) to LocalizableStringId(
                        productToken.id,
                        LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                        stringIdentifier.value,
                    )
                }
            }
        }.toMap()
        return VariationStringIds(entryNames = entryNames, entryValues = entryValues)
    }

    fun translate(
        product: LayoutProduct,
        stringIds: VariationStringIds,
        translations: Map<LocalizableStringId, String>,
    ): LayoutProduct {
        if (translations.isEmpty()) {
            return product
        }

        return product.copy(
            variationMap = product.variationMap?.let { variationMap ->
                variationMap.copy(
                    entries = variationMap.entries.map { entry ->
                        val entryValues = entry.entryValues.map { entryValue ->
                            entryValue.copy(
                                value_ = translateEntryValue(entry.name, entryValue.value_, stringIds, translations),
                            )
                        }
                        entry.copy(
                            name = translateEntryName(entry.name, stringIds, translations),
                            values = entryValues.mapNotNull { it.value_ },
                            entryValues = entryValues,
                        )
                    },
                )
            },
            options = product.options.map { option ->
                option.copy(
                    variations = option.variations.map { variation ->
                        variation.copy(
                            name = translateEntryName(variation.name, stringIds, translations),
                            value_ = translateEntryValue(variation.name, variation.value_, stringIds, translations),
                        )
                    },
                )
            },
        )
    }

    fun translateOptions(
        options: List<ProductOption>,
        stringIds: VariationStringIds,
        translations: Map<LocalizableStringId, String>,
    ): List<ProductOption> {
        if (translations.isEmpty()) {
            return options
        }

        return options.map { option ->
            val isPrePack = option.type == ProductOption.Type.PRE_PACK
            val translatedVariations = option.variations.map { variation ->
                variation.copy(
                    name = translateEntryName(variation.name, stringIds, translations),
                    value_ = if (isPrePack && variation.isSize()) {
                        variation.value_
                    } else {
                        translateEntryValue(variation.name, variation.value_, stringIds, translations)
                    },
                )
            }
            option.copy(
                displayName = if (isPrePack) {
                    option.displayName
                } else {
                    translatedVariations.joinToString(VARIATION_SEPARATOR) { it.value_.orEmpty() }
                },
                variations = translatedVariations,
            )
        }
    }

    private fun translateEntryName(
        name: String?,
        stringIds: VariationStringIds,
        translations: Map<LocalizableStringId, String>,
    ): String? {
        val entryName = toEntryName(name) ?: return name
        return stringIds.entryNames[entryName]?.let { translations[it] } ?: name
    }

    private fun translateEntryValue(
        name: String?,
        value: String?,
        stringIds: VariationStringIds,
        translations: Map<LocalizableStringId, String>,
    ): String? {
        val entryName = toEntryName(name) ?: return value
        if (value == null) {
            return null
        }
        return stringIds.entryValues[entryName to value]?.let { translations[it] } ?: value
    }

    private fun toEntryName(name: String?): EntryName? = name?.takeIf { it.isNotBlank() }?.let { EntryName(it) }
}
