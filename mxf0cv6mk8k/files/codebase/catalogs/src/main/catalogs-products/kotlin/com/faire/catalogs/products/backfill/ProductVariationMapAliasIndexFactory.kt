package com.faire.catalogs.products.backfill

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.addInIdentifiers
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

private const val PRODUCT_VARIATION_MAP_ENTRIES_TABLE = "product_variation_map_entries"
private const val PRODUCT_VARIATION_MAP_ENTRY_VALUES_TABLE = "product_variation_map_entry_values"
private const val NAME_COLUMN = "name"
private const val VALUE_COLUMN = "value"

internal object ProductVariationMapAliasIndexFactory {
    fun create(session: ReadSession, dbProduct: DbCatalogProduct): VariationMapAliasIndex {
        val entries = dbProduct.variationMap.entries
        val entryIdentifiers: List<LocalizableEntityIdentifier> = entries.map { LocalizableEntityId(it.id) }
        val valueEntries = entries.asSequence()
            .flatMap { entry -> entry.valueEntries.asSequence().map { entry to it } }
            .toList()
        val valueIdentifiers: List<LocalizableEntityIdentifier> = valueEntries.map { (_, value) ->
            LocalizableEntityId(value.id)
        }

        val entryTranslationTexts = loadTranslationTexts(
            session = session,
            tableName = PRODUCT_VARIATION_MAP_ENTRIES_TABLE,
            columnName = NAME_COLUMN,
            identifiers = entryIdentifiers,
        )
        val valueTranslationTexts = loadTranslationTexts(
            session = session,
            tableName = PRODUCT_VARIATION_MAP_ENTRY_VALUES_TABLE,
            columnName = VALUE_COLUMN,
            identifiers = valueIdentifiers,
        )

        return VariationMapAliasIndex(
            entries = entries.map { entry ->
                val entryId = entry.id.id.toString()
                VariationMapEntryAliases(
                    entryId = entryId,
                    rawName = entry.name.normalizedName,
                    texts = normalizedTexts(
                        listOf(entry.name.normalizedName),
                        entry.localizedData.map { it.nameTranslation.text },
                        entryTranslationTexts[entry.id.id].orEmpty(),
                    ),
                )
            },
            values = valueEntries.map { (entry, value) ->
                VariationMapValueAliases(
                    valueId = value.id.id.toString(),
                    entryId = entry.id.id.toString(),
                    rawValue = value.value,
                    texts = normalizedTexts(
                        listOf(value.value),
                        value.localizedData.map { it.valueTranslation.text },
                        valueTranslationTexts[value.id.id].orEmpty(),
                    ),
                )
            },
        )
    }

    private fun loadTranslationTexts(
        session: ReadSession,
        tableName: String,
        columnName: String,
        identifiers: List<LocalizableEntityIdentifier>,
    ): Map<Long, List<String>> {
        if (identifiers.isEmpty()) {
            return mapOf()
        }

        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, tableName)
            addEq(entityMappings.entityColumnName, columnName)
            addInIdentifiers(translation, identifiers)
        }.list()
            .mapNotNull { translation ->
                val entityId = translation.localizableEntityId?.id ?: return@mapNotNull null
                entityId to translation.text
            }
            .groupBy({ it.first }, { it.second })
    }

    private fun normalizedTexts(vararg groups: Collection<String>): Set<String> {
        return groups.asSequence()
            .flatten()
            .map { ProductOptionVariationMapCellResolver.normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()
    }
}
