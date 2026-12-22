package com.faire.catalogs.taxonomy.service

import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.TaxonomyDynamoReadGate
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves a taxonomy type from a name in a locale. For types whose read toggle is on, the name is matched against
 * the text the loader hands out (the entity column for entity-read locales, the loader's localized types otherwise);
 * every other lookup keeps the join on the CRDB localized rows. Duplicate names resolve to the highest id, as the
 * join does.
 */
@Singleton
internal class CatalogsTaxonomyTypeNameLookup @Inject constructor(
    private val fieldFetcher: DynamoLocalizedFieldFetcher,
) {
    fun findTypeByNameOrNull(
        session: ReadSession,
        name: String,
        localeKey: LocaleKey,
        typesSnapshot: () -> List<TaxonomyType>,
    ): DbCatalogTaxonomyType? {
        val gatedType = if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            TaxonomyTypeQueries.getTypeByEnglishNameOrNull(session, name)
                ?.takeIf { fieldFetcher.isDynamoLocalizationEnabled(it.token) }
        } else {
            findNewestGatedSnapshotTypeOrNull(session, name, typesSnapshot())
        }
        return gatedType ?: TaxonomyTypeQueries.getTypeByNameOrNull(session, name, localeKey)
    }

    private fun findNewestGatedSnapshotTypeOrNull(
        session: ReadSession,
        name: String,
        snapshot: List<TaxonomyType>,
    ): DbCatalogTaxonomyType? {
        val gatedTokens = snapshot.asSequence()
            .filter { it.name == name }
            .mapNotNull { it.token?.toToken<TAXONOMY_TYPE>() }
            .filter { fieldFetcher.isDynamoLocalizationEnabled(it) }
            .toList()
        if (gatedTokens.isEmpty()) {
            return null
        }
        return TaxonomyTypeQueries.getNonDeletedTypes(session, gatedTokens).maxByOrNull { it.id }
    }
}
