package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.flatMapToSet
import com.faire.common.mapToSet
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.time.Duration

private const val IN_CLAUSE_CHUNK_SIZE = 2000
private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

/**
 * Provider for loading localized product data from DbProduct.DbLocalizedData.
 * Uses a Redis cache to improve performance.
 *
 * Locale broadening reads [LocalizationSetting.PENDING_LOCALES] on every cache load and invalidation, so a
 * change to it applies to entries loaded or invalidated afterwards. Entries cached before the change keep
 * their value until a translation update invalidates them or their one-day TTL expires.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
class LocalizedProductDataProvider @Inject internal constructor(
    private val transactor: Transactor,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val settings: Settings,
    private val localizationDataAccessor: LocalizationDataAccessor,
    private val localizableStringExtractor: LocalizableStringExtractor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache: LoadingCacheClient<LocalizedDataKey, LocalizedData> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "LocalizedProductDataCache",
            expireAfter = Duration.ofDays(1),
            valueTypeLiteral = typeLiteral<LocalizedData>(),
            loader = { keys -> loadFromDatabase(keys) },
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            compression = CacheCompression.Prefer(CacheCompressionFormatId.ZSTD),
            productArea = ProductArea.LAYOUT_SERVICE,
        )

    private val originalLocaleKeysCache: LoadingCacheClient<Token<PRODUCT>, OriginalLocaleKeys> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "LocalizedProductOriginalLocaleKeysCache",
            expireAfter = Duration.ofHours(1),
            valueTypeLiteral = typeLiteral<OriginalLocaleKeys>(),
            loader = { productTokens -> loadOriginalLocaleKeysFromDynamo(productTokens) },
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.LAYOUT_SERVICE,
        )

    /**
     * Gets localized name and description for the given products and locale.
     * @param productTokens The product tokens to load data for
     * @param localeKey The locale to load data for
     * @return Map of product token to localized data. Products without localized data are not included in the map.
     */
    fun getLocalizedData(
        productTokens: List<Token<PRODUCT>>,
        localeKey: LocaleKey = localeKeyProvider.getIfInScope() ?: LocaleKey.ENGLISH,
        fallbackToEnglish: Boolean = true,
    ): Map<Token<PRODUCT>, LocalizedData> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        // GIBBERISH and STRING_ID should always use ENGLISH
        val localeKeyToUse = if (localeKey == LocaleKey.GIBBERISH || localeKey == LocaleKey.STRING_ID) {
            LocaleKey.ENGLISH
        } else {
            localeKey
        }

        val keys = productTokens.mapToSet { LocalizedDataKey(it, localeKeyToUse, fallbackToEnglish) }
        return cache.getAll(keys)
            .mapKeys { (key, _) -> key.productToken }
    }

    /**
     * Locales of each product's brand-written (`USER`) name and description in Dynamo. Call outside a transaction.
     */
    fun fetchOriginalLocaleKeys(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, OriginalLocaleKeys> {
        val uniqueTokens = productTokens.toSet()
        if (uniqueTokens.isEmpty()) {
            return mapOf()
        }

        return try {
            originalLocaleKeysCache.getAll(uniqueTokens)
                .filterValues { it.name != null || it.description != null }
        } catch (e: Exception) {
            logger.warn(e, "Dynamo original locale read failed for ${uniqueTokens.size} products")
            mapOf()
        }
    }

    /**
     * Translations of [productToken]'s brand-entered taxonomy attribute values into [localeKey], keyed by string
     * identifier. Call outside a transaction.
     *
     * The monolith reads Dynamo in the exact locale, then its CRDB `strValueTranslation`, which tries the locale,
     * the broadened locale and then ENGLISH. Layout does not replicate that CRDB table, so it reads the same
     * locales from Dynamo, which holds the same translations. Identifiers with no translation in any of them are
     * absent, and a Dynamo failure returns an empty map so callers keep the source text.
     */
    fun fetchTaxonomyStrValueTranslations(
        productToken: Token<PRODUCT>,
        stringIdentifiers: Collection<LocalizableStringIdentifier>,
        localeKey: LocaleKey,
    ): Map<LocalizableStringIdentifier, String> {
        val stringIdsByIdentifier = getTaxonomyStrValueStringIds(productToken, stringIdentifiers)
        val translations = fetchProductStringTranslations(productToken, stringIdsByIdentifier.values, localeKey)

        return stringIdsByIdentifier.mapNotNull { (stringIdentifier, stringId) ->
            translations[stringId]?.let { stringIdentifier to it }
        }.toMap()
    }

    /**
     * The string ids under which [productToken]'s brand-entered taxonomy attribute values are translated, keyed by
     * string identifier, for [batchFetchProductStringTranslations].
     */
    fun getTaxonomyStrValueStringIds(
        productToken: Token<PRODUCT>,
        stringIdentifiers: Collection<LocalizableStringIdentifier>,
    ): Map<LocalizableStringIdentifier, LocalizableStringId> {
        return stringIdentifiers.mapNotNull { stringIdentifier ->
            localizableStringExtractor.getStringId(
                klass = DbProductTaxonomyAttributeValue::class,
                rootEntityId = productToken.id,
                sourceProperty = DbProductTaxonomyAttributeValue::strValue,
                stringIdentifier = stringIdentifier,
            )?.let { stringIdentifier to it }
        }.toMap()
    }

    /**
     * Translations into [localeKey] of [stringIds], strings owned by [productToken] such as its variation-map
     * entry names and values. Call outside a transaction.
     *
     * Tries the locale, the broadened locale and then ENGLISH, the order the monolith's CRDB fallback uses, and
     * treats empty text as a miss. Strings with no translation are absent, and a Dynamo failure returns an empty
     * map, so callers keep the source text.
     */
    fun fetchProductStringTranslations(
        productToken: Token<PRODUCT>,
        stringIds: Collection<LocalizableStringId>,
        localeKey: LocaleKey,
    ): Map<LocalizableStringId, String> {
        return batchFetchProductStringTranslations(mapOf(productToken to stringIds), localeKey)
    }

    /**
     * Batched [fetchProductStringTranslations]: one Dynamo read for the strings of the given products.
     */
    fun batchFetchProductStringTranslations(
        stringIdsByProductToken: Map<Token<PRODUCT>, Collection<LocalizableStringId>>,
        localeKey: LocaleKey,
    ): Map<LocalizableStringId, String> {
        val stringIds = stringIdsByProductToken.values.flatMapTo(mutableSetOf()) { it }
        if (stringIds.isEmpty()) {
            return mapOf()
        }

        val locales = listOfNotNull(localeKey, localeKey.broadenKeyScope(), LocaleKey.ENGLISH).distinct()
        val translations = try {
            localizationDataAccessor.getTranslationsForLocales(stringIds = stringIds, locales = locales.toSet())
        } catch (e: Exception) {
            logger.warn(e, "Dynamo product string translation read failed for ${stringIds.size} strings")
            return mapOf()
        }

        return stringIds.mapNotNull { stringId ->
            val translationsByLocale = translations[stringId] ?: return@mapNotNull null
            locales.firstNotNullOfOrNull { translationsByLocale[it]?.text?.ifEmpty { null } }
                ?.let { stringId to it }
        }.toMap()
    }

    private fun loadOriginalLocaleKeysFromDynamo(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, OriginalLocaleKeys> {
        val stringIdsByProductToken = loadLocalizableStringIds(productTokens)
        val stringIds = stringIdsByProductToken.values
            .flatMapToSet { listOfNotNull(it.nameStringId, it.descriptionStringId) }
        val locales = settings.get(LocalizationSetting.SUPPORTED_LOCALES) +
            settings.get(LocalizationSetting.PENDING_LOCALES)
        val translations = if (stringIds.isEmpty()) {
            mapOf()
        } else {
            localizationDataAccessor.getTranslationsForLocales(stringIds = stringIds, locales = locales)
        }

        return stringIdsByProductToken.mapValues { (_, stringIds) ->
            OriginalLocaleKeys(
                name = stringIds.nameStringId?.let { userSourceLocale(translations[it], locales) },
                description = stringIds.descriptionStringId?.let { userSourceLocale(translations[it], locales) },
            )
        }
    }

    /**
     * Takes the first locale in [locales] order, so the result is stable if more than one `USER` row exists.
     */
    private fun userSourceLocale(
        translationsByLocale: Map<LocaleKey, Translation>?,
        locales: Set<LocaleKey>,
    ): LocaleKey? {
        return locales.firstOrNull { locale ->
            val translation = translationsByLocale?.get(locale)
            translation?.source == TranslationSource.USER && translation.text.isNotEmpty()
        }
    }

    /**
     * Invalidates cache entries for the given product tokens and locales.
     */
    fun invalidate(productToken: Token<PRODUCT>, localeKey: LocaleKey) {
        cache.deleteAllAsync(keysResolvableFrom(productToken, localeKey)).join()
    }

    private fun keysResolvableFrom(
        productToken: Token<PRODUCT>,
        updatedLocale: LocaleKey,
    ): List<LocalizedDataKey> {
        val pendingLocales = settings.get(LocalizationSetting.PENDING_LOCALES)
        return (settings.get(LocalizationSetting.SUPPORTED_LOCALES) + updatedLocale)
            .flatMap { requestedLocale ->
                listOf(true, false).map { fallbackToEnglish ->
                    LocalizedDataKey(productToken, requestedLocale, fallbackToEnglish)
                }
            }
            .filter { key ->
                updatedLocale in candidateLocales(key, pendingLocales) &&
                    (key.localeKey == updatedLocale || key.localeKey !in pendingLocales)
            }
    }

    /**
     * Rewrites already-cached entries for [updates] in place.
     *
     * The new text comes from the update itself rather than a Dynamo read-back, because Dynamo reads are
     * eventually consistent: a read issued on event receipt can still observe the pre-translation value and
     * write it back into the cache.
     *
     * Entries absent from the cache are left absent, so the next read loads them normally. Only the update's
     * own locale is rewritten — the same locale scope [invalidate] covers. An entry that resolved through
     * locale broadening or the English fallback keeps its current value until its TTL expires.
     *
     * Also drops the products' cached [fetchOriginalLocaleKeys] entries, since a brand edit in a new locale is
     * followed by machine translations into the others.
     */
    fun refreshTranslationsIfCached(updates: Collection<TranslationUpdate>) {
        if (updates.isEmpty()) {
            return
        }

        originalLocaleKeysCache.deleteAllAsync(updates.map { it.productToken }.distinct())
            .exceptionally { th ->
                logger.error(th, "Unexpected exception invalidating original locale cache")
                false
            }
            .join()

        val updatesByKey = updates
            .flatMap { update ->
                listOf(true, false).map { fallbackToEnglish ->
                    LocalizedDataKey(update.productToken, update.localeKey, fallbackToEnglish) to update
                }
            }.toMap()

        val cachedEntries = cache.getCachedValuesOrNull(updatesByKey.keys)
        if (cachedEntries.isEmpty()) {
            return
        }

        cache.setAllAsyncIfPresentKeepTtl(
            cachedEntries.mapValues { (key, cachedData) ->
                val update = updatesByKey.getValue(key)
                LocalizedData(
                    name = update.name ?: cachedData.name,
                    description = update.description ?: cachedData.description,
                )
            },
        ).exceptionally { th -> logger.error(th, "Unexpected exception refreshing localized product data cache") }
    }

    private fun loadFromDatabase(keys: Set<LocalizedDataKey>): Map<LocalizedDataKey, LocalizedData> {
        if (keys.isEmpty()) {
            return mapOf()
        }

        val pendingLocales = settings.get(LocalizationSetting.PENDING_LOCALES)
        val resolvedFromDynamo = try {
            loadFromDynamo(keys, pendingLocales)
        } catch (e: Exception) {
            // Degrade to the CRDB replica instead of failing the read, so a Dynamo outage cannot take
            // localized product text down with it. Caching the CRDB value is safe here because
            // ProductLocalizedDataEventConsumer invalidates these keys whenever the replicated row changes,
            // so an entry written during an outage cannot outlive the next replication event. Keys that CRDB
            // has no row for stay uncached, and callers fall back to the untranslated source text.
            logger.warn(e, "Dynamo localization read failed for ${keys.size} keys, using CRDB")
            mapOf()
        }

        // Each field falls back independently: Dynamo, then the CRDB replica, then the non-localized source
        // text that callers substitute for a null. A key Dynamo resolved without a description still needs
        // the CRDB row, so a description that is translated there is not skipped over in favour of the
        // non-localized text. Once `product_localized_data` is gone this whole middle stage drops out.
        val keysNeedingCrdb = (keys - resolvedFromDynamo.keys) +
            resolvedFromDynamo.filterValues { it.description == null }.keys
        val resolvedFromCrdb = loadFromCrdb(keysNeedingCrdb, pendingLocales)

        return buildMap {
            putAll(resolvedFromCrdb)
            for ((key, dynamoData) in resolvedFromDynamo) {
                put(
                    key,
                    LocalizedData(
                        name = dynamoData.name,
                        description = dynamoData.description ?: resolvedFromCrdb[key]?.description,
                    ),
                )
            }
        }
    }

    /**
     * Resolves name and description for [keys] from the shared Dynamo localization store.
     *
     * The projected `products` read runs in its own transaction that closes before the Dynamo call, because
     * `TransactionCheckDynamoWrapper` rejects Dynamo requests made inside a transaction.
     *
     * Locale broadening mirrors [loadFromCrdb]: the requested locale first, then the broadened
     * PENDING_LOCALES match, then ENGLISH for keys that opt into the English fallback. Every candidate
     * locale resolves in one batched read, since a known string id gives a fully specified key per locale.
     *
     * A key resolves only when its name has a translation, because [LocalizedData.name] is non-null.
     * Everything else is left for the CRDB fallback.
     *
     * A resolved key can still carry a null description when Dynamo holds no description translation — name
     * and description are separate strings that finish translating independently. [loadFromDatabase] fills
     * that from the CRDB replica.
     */
    private fun loadFromDynamo(
        keys: Set<LocalizedDataKey>,
        pendingLocales: Set<LocaleKey>,
    ): Map<LocalizedDataKey, LocalizedData> {
        val stringIdsByProductToken = loadLocalizableStringIds(keys.mapToSet { it.productToken })
        if (stringIdsByProductToken.isEmpty()) {
            return mapOf()
        }

        val candidateLocalesByKey = keys.associateWith { candidateLocales(it, pendingLocales) }
        val translations = localizationDataAccessor.getTranslationsForLocales(
            stringIds = stringIdsByProductToken.values
                .flatMapTo(mutableSetOf()) { listOfNotNull(it.nameStringId, it.descriptionStringId) },
            locales = candidateLocalesByKey.values.flatMapTo(mutableSetOf()) { it },
        )

        return keys.mapNotNull { key ->
            val stringIds = stringIdsByProductToken[key.productToken] ?: return@mapNotNull null
            val nameStringId = stringIds.nameStringId ?: return@mapNotNull null
            val localeWithName = candidateLocalesByKey.getValue(key)
                .firstOrNull { translations[nameStringId]?.containsKey(it) == true }
                ?: return@mapNotNull null

            key to LocalizedData(
                name = translations.getValue(nameStringId).getValue(localeWithName).text,
                description = stringIds.descriptionStringId
                    ?.let { translations[it]?.get(localeWithName)?.text },
            )
        }.toMap()
    }

    /**
     * The locales to try for [key], in the order [loadFromCrdb] tries them.
     */
    private fun candidateLocales(key: LocalizedDataKey, pendingLocales: Set<LocaleKey>): List<LocaleKey> {
        val broadenedLocale = if (key.fallbackToEnglish) {
            key.localeKey.broadenToSupportedLocale(pendingLocales)
        } else {
            key.localeKey.broadenToSupportedLocaleOrNull(pendingLocales)
        }
        val englishFallback = if (key.fallbackToEnglish) LocaleKey.ENGLISH else null
        return listOfNotNull(key.localeKey, broadenedLocale, englishFallback).distinct()
    }

    private fun loadLocalizableStringIds(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductLocalizableStringIds> {
        val projectedProducts = transactor.callReplicaReadOnly { session ->
            productTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMap { productTokenChunk ->
                session.createYawnProjectedCriteria(DbProductTable) { products ->
                    addIn(products.token, productTokenChunk)
                    project(
                        LocalizedProductDataProvider_ProductStringIdsProjection.create(
                            token = products.token,
                            nameLocalizableStringId = products.nameLocalizableStringId,
                            descriptionLocalizableStringId = products.descriptionLocalizableStringId,
                        ),
                    )
                }.list()
            }
        }

        return projectedProducts.associateBy({ it.token }) { projectedProduct ->
            ProductLocalizableStringIds(
                nameStringId = localizableStringExtractor.getStringId(
                    klass = DbProduct::class,
                    rootEntityId = projectedProduct.token.id,
                    sourceProperty = DbProduct::name,
                    stringIdentifier = projectedProduct.nameLocalizableStringId,
                ),
                descriptionStringId = localizableStringExtractor.getStringId(
                    klass = DbProduct::class,
                    rootEntityId = projectedProduct.token.id,
                    sourceProperty = DbProduct::description,
                    stringIdentifier = projectedProduct.descriptionLocalizableStringId,
                ),
            )
        }
    }

    private data class ProductLocalizableStringIds(
        val nameStringId: LocalizableStringId?,
        val descriptionStringId: LocalizableStringId?,
    )

    /**
     * The three `products` columns needed to resolve a product's name and description translations, so the
     * cache loader can skip hydrating the rest of [DbProduct].
     */
    @YawnProjection
    data class ProductStringIds(
        val token: Token<PRODUCT>,
        val nameLocalizableStringId: LocalizableStringIdentifier?,
        val descriptionLocalizableStringId: LocalizableStringIdentifier?,
    )

    private fun loadFromCrdb(
        keys: Set<LocalizedDataKey>,
        pendingLocales: Set<LocaleKey>,
    ): Map<LocalizedDataKey, LocalizedData> {
        if (keys.isEmpty()) {
            return mapOf()
        }

        val results = mutableMapOf<LocalizedDataKey, LocalizedData>()
        val remainingKeys = keys.toMutableSet()

        // Phase 1: Try exact locale match
        results.putAll(queryByLocale(remainingKeys))
        remainingKeys.removeAll(results.keys)
        if (remainingKeys.isEmpty()) {
            return results
        }

        // Phase 2: Try broadening to PENDING_LOCALES
        val phase2Results = queryWithFallbackLocale(remainingKeys) { key ->
            val broadenedLocale = if (key.fallbackToEnglish) {
                key.localeKey.broadenToSupportedLocale(pendingLocales)
            } else {
                key.localeKey.broadenToSupportedLocaleOrNull(pendingLocales)
            }
            if (broadenedLocale != null && broadenedLocale != key.localeKey) {
                LocalizedDataKey(key.productToken, broadenedLocale, key.fallbackToEnglish)
            } else {
                null
            }
        } ?: mapOf()
        results.putAll(phase2Results)
        remainingKeys.removeAll(phase2Results.keys)
        if (remainingKeys.isEmpty()) {
            return results
        }

        val keysWithEnglishFallback = remainingKeys.filter { it.fallbackToEnglish }
        if (keysWithEnglishFallback.isNotEmpty()) {
            // Phase 3: Fallback to ENGLISH for any remaining keys
            val phase3Results = queryWithFallbackLocale(keysWithEnglishFallback.toSet()) { key ->
                if (key.localeKey != LocaleKey.ENGLISH) {
                    LocalizedDataKey(key.productToken, LocaleKey.ENGLISH, fallbackToEnglish = true)
                } else {
                    null
                }
            } ?: mapOf()
            results.putAll(phase3Results)
        }

        return results
    }

    /**
     * Queries database with fallback locale keys and maps results back to original keys.
     * @param originalKeys The keys that need fallback
     * @param fallbackKeyMapper Function to map original key to fallback key (returns null if no fallback needed)
     * @return Map of original keys to localized data, or null if no keys to query
     */
    private fun queryWithFallbackLocale(
        originalKeys: Set<LocalizedDataKey>,
        fallbackKeyMapper: (LocalizedDataKey) -> LocalizedDataKey?,
    ): Map<LocalizedDataKey, LocalizedData>? {
        val fallbackToOriginalMap = originalKeys.mapNotNull { originalKey ->
            fallbackKeyMapper(originalKey)?.let { it to originalKey }
        }.toMap()

        return if (fallbackToOriginalMap.isNotEmpty()) {
            queryByLocale(fallbackToOriginalMap.keys)
                .mapKeys { fallbackToOriginalMap.getValue(it.key) }
        } else {
            null
        }
    }

    private fun queryByLocale(keys: Collection<LocalizedDataKey>): Map<LocalizedDataKey, LocalizedData> {
        if (keys.isEmpty()) {
            return mapOf()
        }

        val keysByLocale = keys.groupBy { it.localeKey }
        return keysByLocale.flatMap { (locale, keysForLocale) ->
            val productTokens = keysForLocale.mapToSet { it.productToken }
            val keysByProductToken = keysForLocale.groupBy { it.productToken }
            transactor.callReplicaReadOnly { session ->
                session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
                    addIn(localizedData.cid.productToken, productTokens)
                    addEq(localizedData.cid.localeId, locale)
                }.list().flatMap { localizedData ->
                    keysByProductToken.getValue(localizedData.cid.productToken).map { key ->
                        key to LocalizedData(
                            name = localizedData.name,
                            description = localizedData.description,
                        )
                    }
                }
            }
        }.toMap()
    }

    data class LocalizedDataKey(
        val productToken: Token<PRODUCT>,
        val localeKey: LocaleKey,
        val fallbackToEnglish: Boolean = true,
    )

    data class LocalizedData(
        val name: String,
        val description: String?,
    )

    /**
     * Null when the field has no brand-written translation.
     */
    data class OriginalLocaleKeys(
        val name: LocaleKey?,
        val description: LocaleKey?,
    )

    /**
     * New translated text for one product in one locale. At most one update per
     * `(productToken, localeKey)` may be passed to [refreshTranslationsIfCached].
     *
     * A null [name] or [description] means that field was not translated by this update and keeps its
     * currently cached value.
     */
    data class TranslationUpdate(
        val productToken: Token<PRODUCT>,
        val localeKey: LocaleKey,
        val name: String?,
        val description: String?,
    )
}
