package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.associateFilterNotNullValues
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductTaxonomyAttributeValue
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.layout.persistence.DbTaxonomyAttributeValue
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.layout.persistence.TaxonomyTypeQueries
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

/**
 * Fetches layout taxonomy types, attributes and constrained values in a locale, wired through one shared
 * [DynamoLocalizableWireAdapter] per call, as the monolith's `RealTaxonomyLoader.wireAll` and catalogs'
 * `CatalogTaxonomyAttributeFetcher` do. Text whose type or attribute has its Dynamo read setting on reads Dynamo, then
 * the CRDB localized data, then the column; the rest read the CRDB localized data, then the column. English and the
 * pseudo-locales read the column without loading the localized data.
 *
 * Call it inside the read session that loads the entities.
 */
@Singleton
internal class LayoutLocalizedTaxonomyFetcher @Inject constructor(
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val localizationDataAccessor: LocalizationDataAccessor,
    private val localizableStringExtractor: LocalizableStringExtractor,
) {
    /**
     * Returns the brand-tagged taxonomy attribute values of [productTokens] in [localeKey], grouped by attribute, in
     * the same shape the monolith puts on `Product.attributeValues`. The rows come from
     * [TaxonomyQueries.getBrandTaggedProductTaxonomyAttributeValues].
     *
     * Values are ordered by the constrained value's sequence — free-form values, which have none, sort first — and
     * the grouping preserves that order. Values whose taxonomy attribute did not resolve are dropped, and products
     * without brand-tagged values are absent from the result. The attributes and constrained values are wired in one
     * batch, so their Dynamo translations are read once.
     *
     * [ProductTaxonomyAttributeValue.strValue] is the brand's source text. Callers that render it translate it with
     * [ProductTaxonomyAttributeValuesWithStringIdentifiers.translatedValues].
     */
    fun fetchProductTaxonomyAttributeValues(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, List<ProductTaxonomyAttributeValuesWithStringIdentifiers>> {
        val dbValues = TaxonomyQueries.getBrandTaggedProductTaxonomyAttributeValues(session, productTokens)
        if (dbValues.isEmpty()) {
            return mapOf()
        }

        val dbAttributes = dbValues.mapNotNull { it.taxonomyAttribute }.distinctBy { it.token }
        val dbConstrainedValues = dbValues.mapNotNull { it.taxonomyAttributeValue }.distinctBy { it.token }
        val wireAdapter = dynamoLocalizableWireAdapterFactory.create(localeKey)
        val (attributesByToken, constrainedValuesByToken) = wireAdapter.checkStatus {
            val attributes = wireAll(wireAdapter, dbAttributes)
            val constrainedValues = wireAll(wireAdapter, dbConstrainedValues)
            dbAttributes.zip(attributes) { dbAttribute, attribute -> dbAttribute.token to attribute }.toMap() to
                dbConstrainedValues.zip(constrainedValues) { dbValue, value -> dbValue.token to value }.toMap()
        }

        return dbValues
            .groupBy { it.productToken }
            .mapValues { (_, productDbValues) ->
                productDbValues
                    .sortedBy { it.taxonomyAttributeValue?.sequence }
                    .groupBy { it.taxonomyAttribute }
                    .mapNotNull { (dbAttribute, dbProductTaxonomyAttributeValues) ->
                        if (dbAttribute == null) return@mapNotNull null
                        ProductTaxonomyAttributeValuesWithStringIdentifiers(
                            attributeValues = ProductTaxonomyAttributeValues(
                                attribute = attributesByToken.getValue(dbAttribute.token).toProductTaxonomyAttribute(),
                                values = dbProductTaxonomyAttributeValues.map { dbValue ->
                                    dbValue.toProductTaxonomyAttributeValue(
                                        constrainedValue = dbValue.taxonomyAttributeValue?.let {
                                            constrainedValuesByToken.getValue(it.token)
                                        },
                                    )
                                },
                            ),
                            strValueStringIdentifiers = dbProductTaxonomyAttributeValues.map {
                                it.strValueLocalizableStringId
                            },
                            numberOfFractionalDigits = dbAttribute.numberOfFractionalDigits,
                            englishAttributeName = dbAttribute.name,
                        )
                    }
            }
    }

    /**
     * Returns the taxonomy attributes for [tokens] in [localeKey], keyed by token.
     *
     * Parity contract, mirroring `TaxonomyAttributesProvider.getAll`: tokens that do not resolve to a
     * non-deleted attribute are simply absent from the result, so callers fall back to whatever attribute data
     * they already hold. Unlike the monolith this reads through no cache, so the result is always as fresh as
     * the layout replica. See [DbTaxonomyAttribute.toWire] for the fields the layout replica does not carry.
     */
    fun fetchTaxonomyAttributes(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE>>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> {
        if (tokens.isEmpty()) {
            return mapOf()
        }

        val dbAttributes = TaxonomyQueries.getAttributesByToken(session, tokens).toList()
        val wireAdapter = dynamoLocalizableWireAdapterFactory.create(localeKey)
        val attributes = wireAll(wireAdapter, dbAttributes)
        return dbAttributes.zip(attributes) { dbAttribute, attribute -> dbAttribute.token to attribute }.toMap()
    }

    /**
     * Returns the taxonomy types for [tokens] in [localeKey], keyed by token. Tokens with no type row are absent.
     */
    fun fetchTaxonomyTypes(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_TYPE>>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_TYPE>, TaxonomyType> {
        if (tokens.isEmpty()) {
            return mapOf()
        }

        val dbTypes = TaxonomyTypeQueries.findByTokens(session, tokens)
        val wireAdapter = dynamoLocalizableWireAdapterFactory.create(localeKey)
        val types = wireAll(wireAdapter, dbTypes)
        return dbTypes.zip(types) { dbType, type -> dbType.token to type }.toMap()
    }

    /**
     * Fetches the Dynamo translations of the names of [attributes] and their constrained values in [localeKey] for the
     * attribute cache loads. Only attributes whose Dynamo read setting is on are read; texts with no or blank
     * translation are absent, so callers apply their own CRDB and column fallbacks. English and the pseudo-locales
     * fetch nothing.
     *
     * Names are read through [DynamoLocalizedFieldFetcher.fetchLocalizedFieldsFromDynamo]. Constrained values are read
     * with one batched [LocalizationDataAccessor.getTranslations] call on their string ids. A Dynamo failure on either
     * read is logged and leaves those texts absent, so the cache load falls back instead of failing.
     *
     * Reads the constrained values of [attributes], so call it inside the [session] that loaded them.
     */
    fun fetchDynamoAttributeAndValueTexts(
        session: ReadSession,
        attributes: Collection<DbTaxonomyAttribute>,
        localeKey: LocaleKey,
    ): AttributeAndValueTexts {
        if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            return AttributeAndValueTexts.NONE
        }
        val dynamoAttributes = attributes.filter { dynamoLocalizedFieldFetcher.isDynamoLocalizationEnabled(it.token) }
        if (dynamoAttributes.isEmpty()) {
            return AttributeAndValueTexts.NONE
        }

        val namesByToken = dynamoLocalizedFieldFetcher.fetchLocalizedFieldsFromDynamo(
            entities = dynamoAttributes,
            sourceProperty = DbTaxonomyAttribute::name,
            localeKey = localeKey,
        )
        val valueStringIdsByToken = dynamoAttributes.asSequence()
            .flatMap { it.taxonomyAttributeValues }
            .mapNotNull { value ->
                val stringId = localizableStringExtractor.getStringId(value, DbTaxonomyAttributeValue::value)
                stringId?.let { value.token to it }
            }
            .toMap()
        return AttributeAndValueTexts(
            namesByAttributeToken = dynamoAttributes.associateFilterNotNullValues { attribute ->
                attribute.token to namesByToken[attribute.token]?.ifBlank { null }
            },
            valuesByValueToken = fetchDynamoValueTexts(valueStringIdsByToken, localeKey),
        )
    }

    private fun fetchDynamoValueTexts(
        stringIdsByValueToken: Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, LocalizableStringId>,
        localeKey: LocaleKey,
    ): Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, String> {
        if (stringIdsByValueToken.isEmpty()) {
            return mapOf()
        }

        val translations = try {
            localizationDataAccessor.getTranslations(
                stringIds = stringIdsByValueToken.values.toSet(),
                locale = localeKey,
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Dynamo taxonomy attribute value translation read failed",
                CustomLogDetails.metadata(
                    "valueCount" to stringIdsByValueToken.size,
                    "localeKey" to localeKey.toString(),
                ),
            )
            return mapOf()
        }

        return stringIdsByValueToken.mapNotNull { (valueToken, stringId) ->
            translations[stringId]?.text?.ifBlank { null }?.let { valueToken to it }
        }.toMap()
    }

    /**
     * Wires [wireables] in the adapter's locale with one batched Dynamo read. English and the pseudo-locales read no
     * Dynamo text, so they are wired one at a time, which fetches no translations. The outer `checkStatus` claims the
     * adapter's single-use locale-specific delegate once for every wire call.
     */
    private fun <M : Message<M, *>> wireAll(
        wireAdapter: DynamoLocalizableWireAdapter,
        wireables: List<Wireable<M>>,
    ): List<M> {
        return wireAdapter.checkStatus {
            if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(wireAdapter.getStringTranslator().getLocaleKey())) {
                wireables.map { wireAdapter.toWire(it) }
            } else {
                wireAdapter.toWireAll(wireables)
            }
        }
    }

    data class AttributeAndValueTexts(
        val namesByAttributeToken: Map<Token<TAXONOMY_ATTRIBUTE>, String>,
        val valuesByValueToken: Map<Token<TAXONOMY_ATTRIBUTE_VALUE>, String>,
    ) {
        companion object {
            val NONE = AttributeAndValueTexts(namesByAttributeToken = mapOf(), valuesByValueToken = mapOf())
        }
    }
}

private fun TaxonomyAttribute.toProductTaxonomyAttribute(): ProductTaxonomyAttribute {
    return ProductTaxonomyAttribute(
        token = token,
        slug = slug,
        name = name,
        displayOnProductPage = displayOnProductPage,
        displayAsPill = displayAsPill,
        type = type,
        maxNumberOfValues = maxNumberOfValues,
    )
}

private fun DbProductTaxonomyAttributeValue.toProductTaxonomyAttributeValue(
    constrainedValue: TaxonomyAttributeValue?,
): ProductTaxonomyAttributeValue {
    return ProductTaxonomyAttributeValue(
        token = constrainedValue?.token,
        slug = constrainedValue?.slug,
        value_ = constrainedValue?.value_,
        intValue = intValue,
        strValue = strValue,
    )
}
