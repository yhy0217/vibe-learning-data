package com.faire.catalogs.persistence.taxonomy.service

import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue
import com.faire.catalogs.persistence.translations.service.SeededLocaleIds
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.associateFilterNotNullValues
import com.faire.common.filterToSet
import com.faire.common.mapToSet
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the user-locale text of taxonomy attributes and values in batch. An entity whose root has its Dynamo read
 * toggle on is wired through one [DynamoLocalizableWireAdapter], so it reads Dynamo, then the CRDB localized data,
 * then its column, and English reads the column. The rest read the CRDB localized data in the locale or its broadened
 * locale, then the column.
 */
@Singleton
class CatalogTaxonomyAttributeFetcher @Inject internal constructor(
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
) {
    fun getAttributeValuesByToken(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
    ): List<DbCatalogTaxonomyAttributeValue> {
        return TaxonomyAttributeQueries.getAttributeValuesByToken(session, tokens)
    }

    fun getAttributesByToken(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE>>,
        eagerLoadAttributeValues: Boolean = false,
    ): Set<DbCatalogTaxonomyAttribute> {
        return TaxonomyAttributeQueries.getAttributesByToken(session, tokens, eagerLoadAttributeValues)
    }

    fun getLocalizedValueTexts(
        session: ReadSession,
        values: Collection<DbCatalogTaxonomyAttributeValue>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, String> {
        val dynamoRootTokens = dynamoReadRootTokens(values)
        val (dynamoValues, legacyValues) = values.partition { it.rootEntityToken() in dynamoRootTokens }
        val dynamoTexts = wireThroughDynamo(dynamoValues, localeKey)
            .associateFilterNotNullValues { (value, proto) -> value.token to proto.value_ }
        val localeIds = SeededLocaleIds.forLocale(localeKey)
        val legacyTexts = TaxonomyAttributeValueQueries.getTranslatedValueTextsByLocaleId(
            session = session,
            valueTokens = legacyValues.map { it.token },
            localeIds = localeIds.allIds,
        )
        return values.associate { value ->
            val text = dynamoTexts[value.token]
                ?: localeIds.pick(legacyTexts[value.token].orEmpty())
                ?: value.value
            value.token to text
        }
    }

    fun getLocalizedAttributeNames(
        session: ReadSession,
        attributes: Collection<DbCatalogTaxonomyAttribute>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, String> {
        val dynamoRootTokens = dynamoReadRootTokens(attributes)
        val (dynamoAttributes, legacyAttributes) = attributes.partition { it.rootEntityToken() in dynamoRootTokens }
        val dynamoNames = wireThroughDynamo(dynamoAttributes, localeKey)
            .associateFilterNotNullValues { (attribute, proto) -> attribute.token to proto.name }
        val localeIds = SeededLocaleIds.forLocale(localeKey)
        val legacyNames = TaxonomyAttributeQueries.getTranslatedAttributeNamesByLocaleId(
            session = session,
            attributeTokens = legacyAttributes.map { it.token },
            localeIds = localeIds.allIds,
        )
        return attributes.associate { attribute ->
            val name = dynamoNames[attribute.token]
                ?: localeIds.pick(legacyNames[attribute.token].orEmpty())
                ?: attribute.name
            attribute.token to name
        }
    }

    fun getBrandSourcedTypeAttributeValues(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): List<DbCatalogTaxonomyTypeAttributeValue> {
        return TaxonomyTypeQueries.getBrandSourcedTypeAttributeValues(session, taxonomyTypeToken)
    }

    private fun dynamoReadRootTokens(entities: Collection<DynamoLocalizable>): Set<Token<*>> {
        return entities.mapToSet { it.rootEntityToken() }
            .filterToSet(dynamoLocalizedFieldFetcher::isDynamoLocalizationEnabled)
    }

    private fun <M : Message<M, *>, E : DynamoLocalizableWireable<M>> wireThroughDynamo(
        entities: List<E>,
        localeKey: LocaleKey,
    ): List<Pair<E, M>> {
        if (entities.isEmpty() || TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            return listOf()
        }
        return entities.zip(dynamoLocalizableWireAdapterFactory.create(localeKey).toWireAll(entities))
    }
}
