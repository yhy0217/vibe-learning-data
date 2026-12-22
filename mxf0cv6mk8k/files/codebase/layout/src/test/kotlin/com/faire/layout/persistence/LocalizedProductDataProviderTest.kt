package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedDataKey
import com.faire.layout.persistence.LocalizedProductDataProvider.OriginalLocaleKeys
import com.faire.layout.persistence.LocalizedProductDataProvider.ProductStringIds
import com.faire.layout.persistence.LocalizedProductDataProvider.TranslationUpdate
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.settings.LocalizationSetting
import com.faire.settings.Settings
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture

private const val DYNAMO_NAME = "nom dynamo"
private const val DYNAMO_DESCRIPTION = "description dynamo"
private const val SECOND_DYNAMO_NAME = "deuxieme nom dynamo"
private const val SECOND_DYNAMO_DESCRIPTION = "deuxieme description dynamo"
private const val CACHED_NAME = "ancien nom"
private const val CACHED_DESCRIPTION = "ancienne description"
private const val UPDATED_FRENCH_NAME = "nouveau nom"
private const val UPDATED_GERMAN_NAME = "neuer name"
private const val FIRST_STRING_TRANSLATION = "premiere valeur"
private const val SECOND_STRING_TRANSLATION = "deuxieme valeur"

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LocalizedProductDataProviderTest {
    private val transactor: Transactor = mockk()
    private val settings: Settings = mockk()
    private val localizationDataAccessor: LocalizationDataAccessor = mockk()
    private val redisOnlyCacheProvider: RedisOnlyCacheProvider = mockk()
    private val localizedDataCache: LoadingCacheClient<LocalizedDataKey, LocalizedData> = mockk()
    private val originalLocaleKeysCache: LoadingCacheClient<Token<PRODUCT>, OriginalLocaleKeys> = mockk()

    private val originalLocaleKeysByToken = mutableMapOf<Token<PRODUCT>, OriginalLocaleKeys>()
    private val originalLocaleCacheRequests = mutableListOf<Collection<Token<PRODUCT>>>()
    private val localizedDataCacheRequests = mutableListOf<Collection<LocalizedDataKey>>()
    private val deletedOriginalLocaleTokens = mutableListOf<List<Token<PRODUCT>>>()
    private val cachedKeysQueried = mutableListOf<Collection<LocalizedDataKey>>()
    private val refreshedCacheEntries = mutableMapOf<LocalizedDataKey, LocalizedData>()
    private val cachedLocalizedData = mutableMapOf<LocalizedDataKey, LocalizedData>()
    private val dynamoTranslationsByStringId = mutableMapOf<LocalizableStringId, Map<LocaleKey, Translation>>()
    private val dynamoStringReadRequests = mutableListOf<Set<LocalizableStringId>>()

    private lateinit var localizedDataCacheLoader: (Set<LocalizedDataKey>) -> Map<LocalizedDataKey, LocalizedData>

    init {
        every { settings.get(LocalizationSetting.PENDING_LOCALES) } returns setOf(
            LocaleKey.ENGLISH,
            LocaleKey.FRENCH,
            LocaleKey.GERMAN,
        )
        every {
            redisOnlyCacheProvider.getRedisLoadingCache(
                cacheName = "LocalizedProductDataCache",
                expireAfter = any(),
                valueTypeLiteral = any<TypeLiteral<LocalizedData>>(),
                compression = any(),
                serializerFactory = any(),
                loader = any<(Set<LocalizedDataKey>) -> Map<LocalizedDataKey, LocalizedData>>(),
                cacheSerializationPerformance = any(),
                productArea = any(),
                legacyKeyspaceSuffix = any(),
            )
        } answers {
            localizedDataCacheLoader = arg(5)
            localizedDataCache
        }
        every {
            redisOnlyCacheProvider.getRedisLoadingCache(
                cacheName = "LocalizedProductOriginalLocaleKeysCache",
                expireAfter = any(),
                valueTypeLiteral = any<TypeLiteral<OriginalLocaleKeys>>(),
                compression = any(),
                serializerFactory = any(),
                loader = any<(Set<Token<PRODUCT>>) -> Map<Token<PRODUCT>, OriginalLocaleKeys>>(),
                cacheSerializationPerformance = any(),
                productArea = any(),
                legacyKeyspaceSuffix = any(),
            )
        } returns originalLocaleKeysCache

        every { localizedDataCache.getAll(any()) } answers {
            val keys = firstArg<Collection<LocalizedDataKey>>()
            localizedDataCacheRequests += keys
            localizedDataCacheLoader(keys.toSet())
        }
        every { localizedDataCache.getCachedValuesOrNull(any()) } answers {
            val keys = firstArg<Collection<LocalizedDataKey>>()
            cachedKeysQueried += keys
            keys.mapNotNull { key -> cachedLocalizedData[key]?.let { key to it } }.toMap()
        }
        every { localizedDataCache.setAllAsyncIfPresentKeepTtl(any()) } answers {
            refreshedCacheEntries.putAll(firstArg<Map<LocalizedDataKey, LocalizedData>>())
            CompletableFuture.completedFuture(Unit)
        }
        every { originalLocaleKeysCache.getAll(any()) } answers {
            val tokens = firstArg<Collection<Token<PRODUCT>>>()
            originalLocaleCacheRequests += tokens
            tokens.mapNotNull { token -> originalLocaleKeysByToken[token]?.let { token to it } }.toMap()
        }
        every { originalLocaleKeysCache.deleteAllAsync(any()) } answers {
            deletedOriginalLocaleTokens += firstArg<List<Token<PRODUCT>>>()
            CompletableFuture.completedFuture(true)
        }
        every { localizationDataAccessor.getTranslationsForLocales(any(), any()) } answers {
            val stringIds = firstArg<Set<LocalizableStringId>>()
            dynamoStringReadRequests += stringIds
            stringIds.mapNotNull { id -> dynamoTranslationsByStringId[id]?.let { id to it } }.toMap()
        }
    }

    private val provider = LocalizedProductDataProvider(
        transactor = transactor,
        localeKeyProvider = ActionScoped.of(LocaleKey.FRENCH),
        settings = settings,
        localizationDataAccessor = localizationDataAccessor,
        localizableStringExtractor = LocalizableStringExtractor(),
        redisOnlyCacheProvider = redisOnlyCacheProvider,
    )

    private fun productStringId(
        productToken: Token<PRODUCT>,
        field: LocalizableField = LocalizableField.PRODUCTS__NAME,
        identifier: LocalizableStringIdentifier = LocalizableStringIdentifier.generate(),
    ): LocalizableStringId {
        return LocalizableStringId(
            rootEntityId = productToken.id,
            field = field,
            stringId = identifier.value,
        )
    }

    private fun frenchTranslation(text: String): Translation {
        return Translation(
            text = text,
            source = TranslationSource.FAKE,
            locale = LocaleKey.FRENCH,
        )
    }

    @Test
    fun `fetchOriginalLocaleKeys returns empty without reading cache for empty input`() {
        val result = provider.fetchOriginalLocaleKeys(listOf())

        assertThat(result).isEmpty()
        assertThat(originalLocaleCacheRequests).isEmpty()
    }

    @Test
    fun `fetchOriginalLocaleKeys deduplicates product tokens without per-product settings reads`() {
        val firstProduct = Token.generate<PRODUCT>()
        val secondProduct = Token.generate<PRODUCT>()
        val expectedLocales = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = null)
        originalLocaleKeysByToken[firstProduct] = expectedLocales
        originalLocaleKeysByToken[secondProduct] = expectedLocales

        val result = provider.fetchOriginalLocaleKeys(listOf(firstProduct, firstProduct, secondProduct))

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstProduct to expectedLocales,
                secondProduct to expectedLocales,
            ),
        )
        assertThat(originalLocaleCacheRequests).containsExactly(setOf(firstProduct, secondProduct))
    }

    @Test
    fun `batchFetchProductStringTranslations skips dynamo read for empty input or empty string id collections`() {
        val firstProduct = Token.generate<PRODUCT>()
        val secondProduct = Token.generate<PRODUCT>()

        val emptyMapResult = provider.batchFetchProductStringTranslations(mapOf(), LocaleKey.FRENCH)
        val emptyValuesResult = provider.batchFetchProductStringTranslations(
            stringIdsByProductToken = mapOf(
                firstProduct to listOf(),
                secondProduct to listOf(),
            ),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(emptyMapResult).isEmpty()
        assertThat(emptyValuesResult).isEmpty()
        assertThat(dynamoStringReadRequests).isEmpty()
    }

    @Test
    fun `batchFetchProductStringTranslations fetches all non-empty product strings without per-product settings reads`() {
        val firstProduct = Token.generate<PRODUCT>()
        val secondProduct = Token.generate<PRODUCT>()
        val emptyStringsProduct = Token.generate<PRODUCT>()
        val firstStringId = productStringId(firstProduct)
        val secondStringId = productStringId(secondProduct)
        dynamoTranslationsByStringId[firstStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(FIRST_STRING_TRANSLATION),
        )
        dynamoTranslationsByStringId[secondStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(SECOND_STRING_TRANSLATION),
        )

        val result = provider.batchFetchProductStringTranslations(
            stringIdsByProductToken = mapOf(
                firstProduct to listOf(firstStringId),
                secondProduct to listOf(secondStringId),
                emptyStringsProduct to listOf(),
            ),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstStringId to FIRST_STRING_TRANSLATION,
                secondStringId to SECOND_STRING_TRANSLATION,
            ),
        )
        assertThat(dynamoStringReadRequests).containsExactly(setOf(firstStringId, secondStringId))
    }

    @Test
    fun `refreshTranslationsIfCached returns without touching caches for empty input`() {
        provider.refreshTranslationsIfCached(listOf())

        assertThat(deletedOriginalLocaleTokens).isEmpty()
        assertThat(cachedKeysQueried).isEmpty()
        assertThat(refreshedCacheEntries).isEmpty()
    }

    @Test
    fun `refreshTranslationsIfCached invalidates distinct products and refreshes cached entries without settings reads`() {
        val firstProduct = Token.generate<PRODUCT>()
        val secondProduct = Token.generate<PRODUCT>()
        val firstFrenchKey = LocalizedDataKey(firstProduct, LocaleKey.FRENCH, fallbackToEnglish = true)
        val firstGermanKey = LocalizedDataKey(firstProduct, LocaleKey.GERMAN, fallbackToEnglish = false)
        val secondFrenchKey = LocalizedDataKey(secondProduct, LocaleKey.FRENCH, fallbackToEnglish = true)
        cachedLocalizedData[firstFrenchKey] = LocalizedData(name = CACHED_NAME, description = CACHED_DESCRIPTION)
        cachedLocalizedData[firstGermanKey] = LocalizedData(name = CACHED_NAME, description = CACHED_DESCRIPTION)
        cachedLocalizedData[secondFrenchKey] = LocalizedData(name = CACHED_NAME, description = CACHED_DESCRIPTION)

        provider.refreshTranslationsIfCached(
            listOf(
                TranslationUpdate(
                    productToken = firstProduct,
                    localeKey = LocaleKey.FRENCH,
                    name = UPDATED_FRENCH_NAME,
                    description = null,
                ),
                TranslationUpdate(
                    productToken = firstProduct,
                    localeKey = LocaleKey.GERMAN,
                    name = UPDATED_GERMAN_NAME,
                    description = null,
                ),
                TranslationUpdate(
                    productToken = secondProduct,
                    localeKey = LocaleKey.FRENCH,
                    name = UPDATED_FRENCH_NAME,
                    description = null,
                ),
            ),
        )

        assertThat(deletedOriginalLocaleTokens).containsExactly(listOf(firstProduct, secondProduct))
        assertThat(cachedKeysQueried).containsExactly(
            setOf(
                LocalizedDataKey(firstProduct, LocaleKey.FRENCH, fallbackToEnglish = true),
                LocalizedDataKey(firstProduct, LocaleKey.FRENCH, fallbackToEnglish = false),
                LocalizedDataKey(firstProduct, LocaleKey.GERMAN, fallbackToEnglish = true),
                LocalizedDataKey(firstProduct, LocaleKey.GERMAN, fallbackToEnglish = false),
                LocalizedDataKey(secondProduct, LocaleKey.FRENCH, fallbackToEnglish = true),
                LocalizedDataKey(secondProduct, LocaleKey.FRENCH, fallbackToEnglish = false),
            ),
        )
        assertThat(refreshedCacheEntries).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstFrenchKey to LocalizedData(name = UPDATED_FRENCH_NAME, description = CACHED_DESCRIPTION),
                firstGermanKey to LocalizedData(name = UPDATED_GERMAN_NAME, description = CACHED_DESCRIPTION),
                secondFrenchKey to LocalizedData(name = UPDATED_FRENCH_NAME, description = CACHED_DESCRIPTION),
            ),
        )
    }

    @Test
    fun `getLocalizedData returns empty without reading cache for empty input`() {
        val result = provider.getLocalizedData(listOf(), LocaleKey.FRENCH)

        assertThat(result).isEmpty()
        assertThat(localizedDataCacheRequests).isEmpty()
        assertThat(dynamoStringReadRequests).isEmpty()
    }

    @Test
    fun `getLocalizedData resolves from dynamo without per-product settings reads`() {
        val firstProduct = Token.generate<PRODUCT>()
        val secondProduct = Token.generate<PRODUCT>()
        val firstNameId = LocalizableStringIdentifier.generate()
        val firstDescId = LocalizableStringIdentifier.generate()
        val secondNameId = LocalizableStringIdentifier.generate()
        val secondDescId = LocalizableStringIdentifier.generate()
        val firstNameStringId = productStringId(firstProduct, LocalizableField.PRODUCTS__NAME, firstNameId)
        val firstDescStringId = productStringId(firstProduct, LocalizableField.PRODUCTS__DESCRIPTION, firstDescId)
        val secondNameStringId = productStringId(secondProduct, LocalizableField.PRODUCTS__NAME, secondNameId)
        val secondDescStringId = productStringId(secondProduct, LocalizableField.PRODUCTS__DESCRIPTION, secondDescId)
        every { transactor.callReplicaReadOnly<List<ProductStringIds>>(any()) } returns listOf(
            ProductStringIds(
                token = firstProduct,
                nameLocalizableStringId = firstNameId,
                descriptionLocalizableStringId = firstDescId,
            ),
            ProductStringIds(
                token = secondProduct,
                nameLocalizableStringId = secondNameId,
                descriptionLocalizableStringId = secondDescId,
            ),
        )
        dynamoTranslationsByStringId[firstNameStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(DYNAMO_NAME),
        )
        dynamoTranslationsByStringId[firstDescStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(DYNAMO_DESCRIPTION),
        )
        dynamoTranslationsByStringId[secondNameStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(SECOND_DYNAMO_NAME),
        )
        dynamoTranslationsByStringId[secondDescStringId] = mapOf(
            LocaleKey.FRENCH to frenchTranslation(SECOND_DYNAMO_DESCRIPTION),
        )

        val result = provider.getLocalizedData(
            productTokens = listOf(firstProduct, firstProduct, secondProduct),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstProduct to LocalizedData(name = DYNAMO_NAME, description = DYNAMO_DESCRIPTION),
                secondProduct to LocalizedData(name = SECOND_DYNAMO_NAME, description = SECOND_DYNAMO_DESCRIPTION),
            ),
        )
        assertThat(dynamoStringReadRequests).containsExactly(
            setOf(firstNameStringId, firstDescStringId, secondNameStringId, secondDescStringId),
        )
    }
}
