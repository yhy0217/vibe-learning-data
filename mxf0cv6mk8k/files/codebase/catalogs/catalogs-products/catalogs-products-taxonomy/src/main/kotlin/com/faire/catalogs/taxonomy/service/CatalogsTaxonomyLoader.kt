package com.faire.catalogs.taxonomy.service

import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValueTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeAttributeValueTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeTable
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.associateFilterNotNullValues
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.ExpiryStrategy
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleAwareCacheKey
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyType
import com.faire.settings.Settings
import com.faire.settings.definitions.get
import com.faire.taxonomy.BaseTaxonomyLoader
import com.faire.taxonomy.DbTaxonomyTypeReference
import com.faire.taxonomy.TaxonomyCoreSettings.ATTRIBUTE_VALUE_SORTING_OVERRIDES
import com.faire.taxonomy.TaxonomyDynamoReadGate
import com.google.inject.TypeLiteral
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.time.Duration

private const val DEFAULT_MAX_SIZE = 1_000L

@Singleton
internal class CatalogsTaxonomyLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val taxonomyTypeNameLookup: CatalogsTaxonomyTypeNameLookup,
    @CurrentUser private val actionScopedLocaleKey: ActionScoped<LocaleKey>,
    caffeineProvider: CaffeineProvider,
) : BaseTaxonomyLoader() {
    private val expireAfter = Duration.ofHours(4)
    private val refreshAfter = Duration.ofHours(1)

    private data class TaxonomyTypesCacheKey(
        override val localeKey: LocaleKey,
    ) : LocaleAwareCacheKey

    private data class ProductAttributeValuesCacheKey(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        override val localeKey: LocaleKey,
    ) : LocaleAwareCacheKey

    private data class TaxonomyTypeNameLookupKey(
        val taxonomyType: TaxonomyType,
        override val localeKey: LocaleKey,
    ) : LocaleAwareCacheKey

    private data class NullableTaxonomyType(
        val taxonomyType: TaxonomyType?,
    )

    private val typesCache = caffeineProvider.getWithRedisCaching(
        expireAfter = expireAfter,
        cacheName = "CatalogsTaxonomyLoader.taxonomyTypeCache",
        keyTypeLiteral = object : TypeLiteral<TaxonomyTypesCacheKey>() {},
        valueTypeLiteral = object : TypeLiteral<List<TaxonomyType>>() {},
        batchLoadFunction = CaffeineProvider.toBatchFunction(::loadTypes),
        maximumSize = 10L,
        configOverride = CaffeineConfigOverride(
            expireStrategy = ExpiryStrategy.AFTER_ACCESS,
            refreshAfter = refreshAfter,
        ),
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXONOMY,
    )

    private val productAttributeValuesCache = caffeineProvider.getWithRedisCaching(
        expireAfter = expireAfter,
        cacheName = "CatalogsTaxonomyLoader.productTaxonomyAttributeValuesCache",
        keyTypeLiteral = object : TypeLiteral<ProductAttributeValuesCacheKey>() {},
        valueTypeLiteral = object : TypeLiteral<ProductTaxonomyAttributeValues>() {},
        batchLoadFunction = CaffeineProvider.toBatchFunction(::loadProductAttributeValues),
        maximumSize = DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXONOMY,
    )

    private val taxonomyTypeNameToFullyQualifiedLookupCache = caffeineProvider.getWithRedisCaching(
        expireAfter = expireAfter,
        cacheName = "CatalogsTaxonomyLoader.taxonomyTypeNameToFullyQualifiedLookupCache",
        keyTypeLiteral = object : TypeLiteral<TaxonomyTypeNameLookupKey>() {},
        valueTypeLiteral = object : TypeLiteral<NullableTaxonomyType>() {},
        batchLoadFunction = CaffeineProvider.toBatchFunction(::loadFullyQualifiedTaxonomyType),
        maximumSize = DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXONOMY,
    )

    /**
     * Catalogs serves brand-facing traffic and background jobs. `@CurrentUser` is not bound in the job scope, so the
     * locale falls back to English rather than throwing, matching how catalogs resolves locale elsewhere.
     */
    private fun currentLocaleKey(): LocaleKey {
        return runCatching { actionScopedLocaleKey.get() }.getOrNull() ?: LocaleKey.ENGLISH
    }

    override fun getAllTypes(): List<TaxonomyType> {
        return typesCache[TaxonomyTypesCacheKey(currentLocaleKey())]!!
    }

    private fun loadTypes(cacheKey: TaxonomyTypesCacheKey): List<TaxonomyType> {
        return transactor.callReplicaReadOnly { session ->
            val dbTaxonomyTypes = session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyTypes ->
                addEq(taxonomyTypes.deleted, false)
            }.list()
            withDynamoWireAdapter(cacheKey.localeKey) { adapter ->
                wireAll(adapter, cacheKey.localeKey, dbTaxonomyTypes)
            }
        }.sortedBy { it.name }
    }

    override fun getTaxonomyTypeByTokenOrNull(token: Token<TAXONOMY_TYPE>): TaxonomyType? {
        return transactor.callPrimaryReadOnly { session ->
            getTaxonomyTypeOrNull(session, token)?.let { wireAdapter.toWire(it) }
        }
    }

    override fun getProductAttributeValues(
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
    ): ProductTaxonomyAttributeValues {
        return productAttributeValuesCache[
            ProductAttributeValuesCacheKey(attributeToken, currentLocaleKey()),
        ]!!
    }

    private fun loadProductAttributeValues(
        cacheKey: ProductAttributeValuesCacheKey,
    ): ProductTaxonomyAttributeValues {
        return transactor.callReplicaReadOnly { session ->
            val dbAttribute = session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { attribute ->
                addEq(attribute.token, cacheKey.attributeToken)
                addEq(attribute.deleted, false)
            }.uniqueResult()!!

            withDynamoWireAdapter(cacheKey.localeKey) { adapter ->
                dbAttribute.toProductTaxonomyAttributeValues { adapter }
            }
        }
    }

    override fun getFullyQualifiedTaxonomyTypeOrNull(
        taxonomyType: TaxonomyType,
        localeKey: LocaleKey?,
    ): TaxonomyType? {
        val key = TaxonomyTypeNameLookupKey(
            taxonomyType = taxonomyType,
            localeKey = localeKey ?: currentLocaleKey(),
        )
        return taxonomyTypeNameToFullyQualifiedLookupCache[key]?.taxonomyType
    }

    private fun loadFullyQualifiedTaxonomyType(cacheKey: TaxonomyTypeNameLookupKey): NullableTaxonomyType {
        return transactor.callReplicaReadOnly { session ->
            val dbTaxonomyType = getTaxonomyTypeByPartialIdentifiersOrNull(
                session = session,
                taxonomyType = cacheKey.taxonomyType,
                localeKey = cacheKey.localeKey,
            )
            NullableTaxonomyType(
                taxonomyType = dbTaxonomyType?.let { dbType ->
                    withDynamoWireAdapter(cacheKey.localeKey) { adapter -> adapter.toWire(dbType) }
                },
            )
        }
    }

    override fun getTaxonomyTypeOrNull(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): DbCatalogTaxonomyType? {
        return TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyTypeToken)
    }

    override fun getTaxonomyTypeByPartialIdentifiersOrNull(
        session: ReadSession,
        taxonomyType: TaxonomyType,
        localeKey: LocaleKey,
    ): DbCatalogTaxonomyType? {
        val token = taxonomyType.token
        val name = taxonomyType.name
        return when {
            token != null -> TaxonomyTypeQueries.getTypeByTokenOrNull(session, token.toToken())
            name != null -> taxonomyTypeNameLookup.findTypeByNameOrNull(session, name, localeKey) {
                typesCache[TaxonomyTypesCacheKey(localeKey)]!!
            }
            else -> null
        }
    }

    override fun getTypeByEnglishNameOrNull(
        session: ReadSession,
        name: String,
    ): DbTaxonomyTypeReference? {
        return TaxonomyTypeQueries.getTypeByEnglishNameOrNull(session, name)
    }

    override fun getCategoryPathIdentifiers(
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        return transactor.callPrimaryReadOnly { session ->
            getCategoryPathIdentifiers(
                session = session,
                taxonomyTypeTokens = taxonomyTypeTokens,
            )
        }
    }

    override fun getCategoryPathIdentifiers(
        session: ReadSession,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<String>> {
        val taxonomyTypes = TaxonomyTypeQueries.getNonDeletedTypes(session, taxonomyTypeTokens)
        val typeIds = taxonomyTypes.map { it.id }
        val categoryPathIdentifiers = CatalogCategoryQueries.getCategoryPathIdentifiersForTaxonomyTypes(
            session = session,
            typeIds = typeIds,
        )
        return taxonomyTypes.associateFilterNotNullValues { it.token to categoryPathIdentifiers[it.id] }
    }

    override fun getAllBrandSourcedAttributesAndValuesForTypes(
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<TaxonomyAttributeAndValues>> {
        return transactor.callPrimaryReadOnly { session ->
            val taxonomyTypes = TaxonomyTypeQueries.getNonDeletedTypes(session, taxonomyTypeTokens)

            withDynamoWireAdapter(currentLocaleKey()) { adapter ->
                taxonomyTypes.associate { dbTaxonomyType ->
                    dbTaxonomyType.token to loadAttributesAndValuesForTaxonomyTypeV2(
                        session,
                        dbTaxonomyType,
                    ) { adapter }
                }
            }
        }
    }

    override fun getAllAttributesAndValues(): List<TaxonomyAttributeAndValues> {
        val localeKey = currentLocaleKey()
        return transactor.callPrimaryReadOnly { session ->
            val dbAttributes = session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { attribute ->
                addEq(attribute.deleted, false)
            }.list()
            val dbValues = dbAttributes.flatMap { it.taxonomyAttributeValues }

            withDynamoWireAdapter(localeKey) { adapter ->
                val attributes = wireAll(adapter, localeKey, dbAttributes)
                val valuesByToken = dbValues.map { it.token }.zip(wireAll(adapter, localeKey, dbValues)).toMap()
                dbAttributes.zip(attributes) { dbAttribute, attribute ->
                    TaxonomyAttributeAndValues(
                        attribute = attribute,
                        values = dbAttribute.taxonomyAttributeValues.map { valuesByToken.getValue(it.token) },
                    )
                }
            }
        }
    }

    override fun getAttributeAndValues(attributeToken: Token<TAXONOMY_ATTRIBUTE>): TaxonomyAttributeAndValues {
        return transactor.callPrimaryReadOnly { session ->
            val dbAttribute = session.createYawnCriteria(DbCatalogTaxonomyAttributeTable) { attribute ->
                addEq(attribute.token, attributeToken)
                addEq(attribute.deleted, false)
            }.uniqueResult()!!

            val dbValues = session.createYawnCriteria(DbCatalogTaxonomyAttributeValueTable) { attributeValue ->
                addEq(attributeValue.taxonomyAttributeToken, dbAttribute.token)
                addEq(attributeValue.deleted, false)
                orderAsc(attributeValue.sequence)
            }.list()

            val localeKey = currentLocaleKey()
            withDynamoWireAdapter(localeKey) { adapter ->
                TaxonomyAttributeAndValues(
                    attribute = adapter.toWire(dbAttribute),
                    values = wireAll(adapter, localeKey, dbValues),
                )
            }
        }
    }

    private fun <M : Message<M, *>> wireAll(
        adapter: DynamoLocalizableWireAdapter,
        localeKey: LocaleKey,
        wireables: List<Wireable<M>>,
    ): List<M> {
        return if (TaxonomyDynamoReadGate.shouldReadTaxonomyFromEntity(localeKey)) {
            wireables.map { adapter.toWire(it) }
        } else {
            adapter.toWireAll(wireables)
        }
    }

    private fun <T> withDynamoWireAdapter(localeKey: LocaleKey, block: (DynamoLocalizableWireAdapter) -> T): T {
        val adapter = dynamoLocalizableWireAdapterFactory.create(localeKey)
        return adapter.checkStatus { block(adapter) }
    }

    override fun getAttributesAndValuesForTaxonomyType(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        attributeDataSources: Set<TaxonomyAttribute.DataSource>,
    ): List<DbCatalogTaxonomyTypeAttributeValue> {
        return session.createYawnCriteria(DbCatalogTaxonomyTypeAttributeValueTable) { typeAttributeValues ->
            // eager load the taxonomyAttributes via join
            val taxonomyAttributes = join(typeAttributeValues.taxonomyAttribute)
            // eager load the taxonomyAttributeValues via join
            join(typeAttributeValues.taxonomyAttributeValue)

            addIn(taxonomyAttributes.dataSource, attributeDataSources)
            addEq(typeAttributeValues.taxonomyTypeToken, taxonomyTypeToken)
            addEq(typeAttributeValues.deleted, false)
        }.list()
    }

    override fun getAttributeValueSortingOverrides(): Map<String, String> {
        val sessionData = sessionDataProvider.get()
        return sessionData?.let { settings.get(it, ATTRIBUTE_VALUE_SORTING_OVERRIDES) } ?: mapOf()
    }
}
