package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.xlsx.columns.ColumnIdentifier

internal enum class CustomizationGroupField(val identifierSuffix: String) {
    TYPE("type"),
    NAME("name"),
    OPTIONS("options"),
    CHAR_LIMIT("character_limit"),
}

internal data class CustomizationGroupColumn(
    val groupIndex: Int,
    val field: CustomizationGroupField,
) {
    val groupNumber: Int
        get() = groupIndex + 1
}

internal object CustomizationGroupColumns {
    private val identifierPattern = Regex("^custom_field_(\\d+)_(.+)$")

    private val columnsByIdentifier: Map<ProductColumnIdentifier, CustomizationGroupColumn> =
        ProductColumnIdentifier.entries.asSequence()
            .mapNotNull { identifier -> parse(identifier)?.let { identifier to it } }
            .toMap()

    private val identifiersByColumn: Map<CustomizationGroupColumn, ProductColumnIdentifier> =
        columnsByIdentifier.entries.associate { it.value to it.key }

    val identifiers: Set<ProductColumnIdentifier> = columnsByIdentifier.keys

    val identifiersInSheetOrder: List<ProductColumnIdentifier> = columnsByIdentifier.entries
        .sortedWith(compareBy({ it.value.groupIndex }, { it.value.field }))
        .map { it.key }

    fun columnFor(identifier: ColumnIdentifier): CustomizationGroupColumn? = columnsByIdentifier[identifier]

    fun identifierFor(column: CustomizationGroupColumn): ProductColumnIdentifier = identifiersByColumn.getValue(column)

    private fun parse(identifier: ProductColumnIdentifier): CustomizationGroupColumn? {
        val match = identifierPattern.matchEntire(identifier.value) ?: return null
        val field = CustomizationGroupField.entries.singleOrNull { it.identifierSuffix == match.groupValues[2] }
            ?: return null
        return CustomizationGroupColumn(groupIndex = match.groupValues[1].toInt() - 1, field = field)
    }
}
