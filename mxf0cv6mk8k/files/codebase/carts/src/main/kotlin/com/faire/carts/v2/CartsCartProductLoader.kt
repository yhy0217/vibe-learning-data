package com.faire.carts.v2

import com.faire.carts.CartSetting.ENABLE_COMPOSED_OPTION_STYLE_CACHE_WARMING_260821
import com.faire.carts.CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820
import com.faire.carts.StyleKeyCandidate
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProduct
import com.faire.carts.persistence.DbProductCollection
import com.faire.carts.persistence.DbProductCollectionTable
import com.faire.carts.persistence.DbProductFlattenedTable
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.LocalizedVariationFieldsProvider
import com.faire.carts.persistence.ProductCollectionQueries
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.persistence.ProductCustomizationQueries
import com.faire.carts.persistence.ProductOptionVariationsSnapshot
import com.faire.carts.persistence.StyleKeyCandidateQueries
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.nullIfBlank
import com.faire.common.nullIfEmpty
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.DistributedRedisBackedCache
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.CachingLocalizationDataAccessor
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.asReadOnly
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.getByTokens
import com.faire.product.ComposedVariationFields
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCollection
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN
import java.time.Duration
import java.util.concurrent.ExecutorService

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartsCartProductLoader @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
    private val wireAdapter: WireAdapter,
    private val localizationDataAccessor: CachingLocalizationDataAccessor,
    private val localizedVariationFieldsProvider: LocalizedVariationFieldsProvider,
    private val localizableStringExtractor: LocalizableStringExtractor,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    @ForComposedStyleCacheWarming
    private val composedStyleCacheWarmingExecutor: ExecutorService,
    @ForLocalizationCacheWarming
    private val localizationCacheWarmingExecutor: ExecutorService,
) : CartProductLoader {
    // Held as the concrete type so refreshAllInRedisIfPresent is reachable; getWithRedisCaching is declared to return
    // LoadingCache. Same approach as RedisBackedDataProvider.
    @Suppress("UNCHECKED_CAST")
    private val productLocalizedNameCache: DistributedRedisBackedCache<ProductCacheKey, String> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofDays(1L),
            cacheName = "CartProductLoader.productLocalizedNameCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadLocalizedProductNames,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CART,
        ) as DistributedRedisBackedCache<ProductCacheKey, String>
    private val productOptionLocalizedNameCache: LoadingCache<ProductOptionCacheKey, VariationFields> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofDays(1L),
            cacheName = "CartProductLoader.productOptionLocalizedNameCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadLocalizedProductOptionNames,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CART,
        )

    /**
     * The same display fields as [productOptionLocalizedNameCache], composed at read time from replicated
     * variations plus the localization store instead of read from the pre-composed rows.
     *
     * A second cache rather than a mode on the first one because the choice between them is per session and a
     * cache entry is shared across every cart that touches the option. Deciding inside a loader would let
     * whichever session populated the entry fix what every other session sees; deciding at read time keeps a
     * single cart consistently on one side. It also means a session on the pre-composed path never pays for
     * composition.
     */
    private val productOptionComposedNameCache: LoadingCache<ProductOptionCacheKey, VariationFields> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofDays(1L),
            cacheName = "CartProductLoader.productOptionComposedNameCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadComposedProductOptionNames,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CART,
        )

    /**
     * Style identity per product option, kept apart from the display caches on purpose.
     *
     * Those are keyed by locale and hold text that a translation can change. This one is locale-invariant --
     * the key is replicated source text -- so it needs neither the locale dimension nor any translation
     * trigger, and it changes only when an option's variations do. Sharing an entry with a display cache
     * would tie grouping identity to whatever invalidates display text.
     */
    private val productOptionStyleKeyCache: LoadingCache<Token<PRODUCT_OPTION>, StyleKeyCandidate> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofDays(1L),
            cacheName = "CartProductLoader.productOptionStyleKeyCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadStyleKeyCandidates,
            maximumSize = 100_000L,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.CART,
        )

    override fun loadCartProductsForRetrieval(
        productTokens: Collection<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, CartProductForCartRetrieval> {
        val localizedNamesByProductToken = productLocalizedNameCache.getAll(
            productTokens.mapToSet { ProductCacheKey(it, localeKey) },
        )

        return loadCartProducts(productTokens).mapValues { (productToken, cartProduct) ->
            val localizedName = localizedNamesByProductToken[ProductCacheKey(productToken, localeKey)]
            cartProduct.toCartProductForCartRetrieval(localizedName)
        }
    }

    override fun loadCartProductsForUpdate(
        productTokens: Collection<Token<PRODUCT>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT>, CartProductForCartUpdate> {
        val localizedNamesByProductToken = productLocalizedNameCache.getAll(
            productTokens.mapToSet { ProductCacheKey(it, localeKey) },
        )

        return loadCartProducts(productTokens).mapValues { (productToken, cartProduct) ->
            val localizedName = localizedNamesByProductToken[ProductCacheKey(productToken, localeKey)]
            cartProduct.toCartProductForCartUpdate(localizedName)
        }
    }

    private fun loadCartProducts(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, CartProduct> {
        return transactor.callPrimaryReadOnly { session ->
            productTokens.asSequence()
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductFlattenedTable) { products ->
                        addIn(products.token, chunk)
                    }
                        .list()
                        .asReadOnly(session)
                        .map { it.cartProductFlattened }
                }
                .associateBy { it.token }
        }
    }

    override fun loadCartProductOptionsForRetrieval(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> {
        val cache = productOptionNameCache()
        val localizedDataByCacheKey = cache.getAll(
            productOptionTokens.mapToSet { ProductOptionCacheKey(it, localeKey) },
        )

        val englishDataByProductOptionToken =
            getEnglishLocalizedData(cache, localeKey, productOptionTokens, localizedDataByCacheKey)

        return loadProductOptionsForCartRetrieval(
            productOptionTokens = productOptionTokens,
            localizedDataByCacheKey = localizedDataByCacheKey,
            englishDataByProductOptionToken = englishDataByProductOptionToken,
            localeKey = localeKey,
        )
    }

    override fun loadCartProductOptionsForUpdate(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate> {
        val cache = productOptionNameCache()
        val localizedDataByCacheKey = cache.getAll(
            productOptionTokens.mapToSet { ProductOptionCacheKey(it, localeKey) },
        )

        val englishDataByProductOptionToken =
            getEnglishLocalizedData(cache, localeKey, productOptionTokens, localizedDataByCacheKey)

        return loadCartProductOptions(productOptionTokens).mapValues { (productOptionToken, cartProductOption) ->
            val localizedData = localizedDataByCacheKey[ProductOptionCacheKey(productOptionToken, localeKey)]
            val englishData = englishDataByProductOptionToken[productOptionToken]
            cartProductOption.toCartProductOptionForCartUpdate(localizedData, englishData)
        }
    }

    override fun loadCartPrePacksByProductTokens(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PREPACK>, CartProductCollection> {
        return transactor.callReplicaReadOnly { session ->
            val productCollectionTokenToProductCollection = findPrePacksByProductTokens(session, productTokens)
                .associateBy { it.token }

            productCollectionTokenToProductCollection.mapValues { (_, dbProductCollection) ->
                dbProductCollection.toCartProductCollection()
            }
        }
    }

    override fun loadCartPrePacksByProductCollectionTokens(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, CartProductCollection> {
        return transactor.callReplicaReadOnly { session ->
            ProductCollectionQueries.findAllByTokens(
                session,
                productCollectionTokens,
            ).associateBy({ it.token }, { it.toCartProductCollection() })
        }
    }

    override fun loadCartProductCollections(
        productCollectionTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, CartProductCollection> {
        return transactor.callReplicaReadOnly { session ->
            val productCollectionTokenToProductCollection = session
                .getByTokens<DbProductCollection, _>(productCollectionTokens)
                .associateBy { it.token }

            productCollectionTokenToProductCollection.mapValues { (_, dbProductCollection) ->
                dbProductCollection.toCartProductCollection()
            }
        }
    }

    override fun loadProductCustomizations(
        productCustomizationTokens: Collection<Token<PRODUCT_CUSTOMIZATION>>,
    ): Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization> {
        return transactor.callPrimaryReadOnly { session ->
            val contentHashes = ProductCustomizationContentHashQueries
                .findContentHashesByProductCustomizationToken(session, productCustomizationTokens)
            ProductCustomizationQueries.findByTokens(session, productCustomizationTokens)
                .associateBy(
                    { it.token },
                    { it.toCartProductCustomization(wireAdapter, contentHash = contentHashes[it.token]) },
                )
        }
    }

    override fun loadActiveRequiredProductCustomizationsTokensByProductToken(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<Token<PRODUCT_CUSTOMIZATION>>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findActiveRequiredCustomizationsByProductToken(session, productTokens)
        }
    }

    /**
     * Drops both display caches for [productOptionTokens] at [localeKey], so the next read recomposes.
     *
     * Both, because which one a session reads is decided per request by
     * [ENABLE_VARIATION_BASED_OPTION_STYLES_260820]: an opted-out session serves the pre-composed entry and an
     * opted-in one serves the composed entry, and a completed translation changes the right answer for either.
     *
     * Invalidates rather than refreshes because a composed value is built from every variation on the option, so a
     * single translated value is not enough to write the new entry -- unlike a product name, where the event's text
     * is the whole cached value.
     */
    fun invalidateLocalizedVariationFieldsCache(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ) {
        val cacheKeys = productOptionTokens.map { ProductOptionCacheKey(it, localeKey) }
        productOptionLocalizedNameCache.invalidateAll(cacheKeys)
        productOptionComposedNameCache.invalidateAll(cacheKeys)
    }

    /**
     * Refreshes already-cached product names in Redis.
     *
     * Names that are not currently cached are dropped rather than added: nobody is reading them, and the next read
     * loads from Dynamo anyway.
     */
    fun refreshLocalizedProductNamesIfCached(namesByProductAndLocale: Map<Pair<Token<PRODUCT>, LocaleKey>, String>) {
        val namesByCacheKey = namesByProductAndLocale
            .mapKeys { (key, _) -> ProductCacheKey(key.first, key.second) }

        productLocalizedNameCache.refreshAllInRedisIfPresent(namesByCacheKey)
    }

    private fun loadProductOptionsForCartRetrieval(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localizedDataByCacheKey: MutableMap<ProductOptionCacheKey, VariationFields>,
        englishDataByProductOptionToken: Map<Token<PRODUCT_OPTION>, VariationFields>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval> {
        return transactor.callReplicaReadOnly { session ->
            val dbFlattenedOptionsByToken = productOptionTokens.asSequence()
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptions ->
                        addIn(productOptions.token, chunk)
                    }
                        .list()
                }
                .filter { it.cartProductOptionFlattened != null }
                .associateBy { it.token }

            dbFlattenedOptionsByToken.mapValues { (productOptionToken, flattenedOption) ->
                val cacheKey = ProductOptionCacheKey(productOptionToken, localeKey)
                flattenedOption.cartProductOptionFlattened!!.toCartProductOptionForCartRetrieval(
                    localizedVariationFields = localizedDataByCacheKey[cacheKey],
                    englishVariationFields = englishDataByProductOptionToken[productOptionToken],
                    availableQuantity = flattenedOption.availableUnits,
                )
            }
        }
    }

    private fun loadCartProductOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, CartProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            productOptionTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptions ->
                        addIn(productOptions.token, chunk)
                    }
                        .list()
                        .filter { it.cartProductOptionFlattened != null }
                        .asReadOnly(session)
                        .map { it.cartProductOptionFlattened!! }
                }
                .associateBy { it.token }
        }
    }

    private fun loadLocalizedProductNames(
        cacheKeys: Set<ProductCacheKey>,
    ): Map<ProductCacheKey, String> {
        if (cacheKeys.isEmpty()) {
            return mapOf()
        }

        val projectedProducts = transactor.callPrimaryReadOnly { session ->
            cacheKeys.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { cacheKeysChunk ->
                    session.createYawnProjectedCriteria(DbProductTable) { products ->
                        addIn(products.token, cacheKeysChunk.mapToSet { it.token })
                        project(
                            CartsCartProductLoader_ProductNameStringIdProjection.create(
                                token = products.token,
                                nameLocalizableStringId = products.nameLocalizableStringId,
                            ),
                        )
                    }.list()
                }
                .associateBy { it.token }
        }

        val cacheKeysByLocale = cacheKeys.groupBy { it.localeKey }
        val result = mutableMapOf<ProductCacheKey, String>()

        for ((locale, keysForLocale) in cacheKeysByLocale) {
            val stringIdsByCacheKey = mutableMapOf<ProductCacheKey, LocalizableStringId>()
            for (cacheKey in keysForLocale) {
                val projectedProduct = projectedProducts[cacheKey.token] ?: continue
                val stringId = localizableStringExtractor.getStringId(
                    klass = DbProduct::class,
                    rootEntityId = projectedProduct.token.id,
                    sourceProperty = DbProduct::name,
                    stringIdentifier = projectedProduct.nameLocalizableStringId,
                )
                if (stringId != null) {
                    stringIdsByCacheKey[cacheKey] = stringId
                }
            }
            if (stringIdsByCacheKey.isEmpty()) {
                continue
            }

            val cachedMaps = try {
                localizationDataAccessor.getCachedTranslationMaps(
                    rootEntityIds = stringIdsByCacheKey.keys.mapToSet { it.token.id },
                    locale = locale,
                )
            } catch (e: Exception) {
                logger.warn(
                    e,
                    "Presence check failed for $locale, skipping ${stringIdsByCacheKey.size} keys",
                )
                continue
            }

            val (cachedKeys, uncachedKeys) = stringIdsByCacheKey.keys
                .partition { it.token.id in cachedMaps }
            for (cacheKey in cachedKeys) {
                val name = cachedMaps.getValue(cacheKey.token.id)[stringIdsByCacheKey.getValue(cacheKey)]?.text
                if (name != null) {
                    result[cacheKey] = name
                }
            }
            if (uncachedKeys.isEmpty()) {
                continue
            }

            val translations = try {
                localizationDataAccessor.getTranslationsForLocales(
                    stringIds = uncachedKeys.mapToSet { stringIdsByCacheKey.getValue(it) },
                    locales = setOf(locale),
                )
            } catch (e: Exception) {
                logger.warn(e, "Dynamo localization read failed for $locale, skipping ${uncachedKeys.size} keys")
                continue
            }

            for (cacheKey in uncachedKeys) {
                val name = translations[stringIdsByCacheKey.getValue(cacheKey)]?.get(locale)?.text
                if (name != null) {
                    result[cacheKey] = name
                }
            }

            localizationDataAccessor.warmTranslationMaps(
                rootEntityIds = uncachedKeys.mapToSet { it.token.id },
                locale = locale,
                executor = localizationCacheWarmingExecutor,
            )
        }

        return result
    }

    /** Cache load function; the query and its contract live in [StyleKeyCandidateQueries]. */
    private fun loadStyleKeyCandidates(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, StyleKeyCandidate> {
        return transactor.callPrimaryReadOnly { session ->
            StyleKeyCandidateQueries.getByProductOptionTokens(
                session = session,
                productOptionTokens = productOptionTokens,
            )
        }
    }

    /**
     * Cached style key candidates for the retrieval path; see [productOptionStyleKeyCache].
     *
     * Callers holding an open write session read [StyleKeyCandidateQueries] directly instead, so a cache miss
     * cannot open a second transaction inside theirs.
     */
    fun getStyleKeyCandidates(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, StyleKeyCandidate> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return productOptionStyleKeyCache.getAll(productOptionTokens)
    }

    /** Drops style keys for options whose variations changed; see [productOptionStyleKeyCache]. */
    fun invalidateStyleKeyCache(productOptionTokens: Collection<Token<PRODUCT_OPTION>>) {
        productOptionStyleKeyCache.invalidateAll(productOptionTokens)
    }

    /** Cache load function for the pre-composed path, which also warms the composed cache for the same keys. */
    private fun loadLocalizedProductOptionNames(
        cacheKeys: Set<ProductOptionCacheKey>,
    ): Map<ProductOptionCacheKey, VariationFields> {
        warmComposedProductOptionNames(cacheKeys)
        return loadLocalizedProductOptionNamesFromCrdb(cacheKeys)
    }

    /**
     * The cache this request reads display fields from.
     *
     * Resolved once per public call so every key in one cart comes from the same side of the switch. Reading
     * it here rather than inside a loader is what makes it legal: a loader runs outside the action scope, and
     * its result is shared across sessions.
     */
    private fun productOptionNameCache(): LoadingCache<ProductOptionCacheKey, VariationFields> {
        val sessionData = sessionDataProvider.get() ?: return productOptionLocalizedNameCache
        return if (settings.get(sessionData, ENABLE_VARIATION_BASED_OPTION_STYLES_260820)) {
            productOptionComposedNameCache
        } else {
            productOptionLocalizedNameCache
        }
    }

    /**
     * Composes display fields for every requested key from its replicated variations, using each value's
     * translation where the translation store holds one and its source text otherwise.
     *
     * An option with no variation rows composes to empty fields, which callers read as no style. It is returned
     * like any other value so the cache holds it, rather than the option being read again on every request.
     */
    private fun loadComposedProductOptionNames(
        cacheKeys: Set<ProductOptionCacheKey>,
    ): Map<ProductOptionCacheKey, VariationFields> {
        val productOptionsByToken = transactor.callPrimaryReadOnly { session ->
            cacheKeys.mapToSet { it.token }
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbProductOptionTable) { productOptions ->
                        join(productOptions.variations, LEFT_OUTER_JOIN)
                        addIn(productOptions.token, chunk)
                    }.list()
                }
                // Detached to a plain snapshot while the session is still open: the provider call below
                // reads Dynamo and must run outside the transaction, by which point DbProductOption's lazy
                // associations are no longer safe to touch.
                .map {
                    ProductOptionVariationsSnapshot(
                        token = it.token,
                        productToken = it.productToken,
                        variations = it.variations.toList(),
                    )
                }
                .associateBy { it.token }
        }

        val result = mutableMapOf<ProductOptionCacheKey, VariationFields>()
        for ((locale, keysForLocale) in cacheKeys.groupBy { it.localeKey }) {
            val composedByProductOptionToken = try {
                localizedVariationFieldsProvider.getComposedFields(
                    productOptions = keysForLocale.mapNotNull { productOptionsByToken[it.token] },
                    localeKey = locale,
                )
            } catch (e: Exception) {
                // Left out of the result entirely rather than composed from source text. The batch loader's
                // return value is what gets cached, so a source-text value written here would be served for
                // the full TTL with nothing to invalidate it. Omitted keys are not cached, so the next read
                // retries the translation store.
                logger.warn(e, "Dynamo localization read failed for $locale, skipping ${keysForLocale.size} keys")
                continue
            }

            for (cacheKey in keysForLocale) {
                val composed = composedByProductOptionToken[cacheKey.token] ?: continue
                result[cacheKey] = composed.toVariationFields()
            }
        }

        return result
    }

    /**
     * Populates the composed cache for keys the pre-composed path just missed on, so an opted-in session
     * finds them already there. Off the request thread and best effort: a session on the pre-composed path
     * must not wait on composition, and a failed warm only means the next opted-in read composes on demand.
     */
    private fun warmComposedProductOptionNames(cacheKeys: Set<ProductOptionCacheKey>) {
        if (!settings.get(ENABLE_COMPOSED_OPTION_STYLE_CACHE_WARMING_260821)) {
            return
        }

        composedStyleCacheWarmingExecutor.submit {
            try {
                productOptionComposedNameCache.getAll(cacheKeys)
            } catch (e: Exception) {
                logger.warn(e, "Failed to warm composed option style cache for ${cacheKeys.size} keys")
            }
        }
    }

    private fun ComposedVariationFields.toVariationFields(): VariationFields {
        return VariationFields(styleName = styleName, styleGroupName = styleGroupName)
    }

    private fun loadLocalizedProductOptionNamesFromCrdb(
        cacheKeys: Set<ProductOptionCacheKey>,
    ): Map<ProductOptionCacheKey, VariationFields> {
        return transactor.callPrimaryReadOnly { session ->
            cacheKeys.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { cacheKeysChunk ->
                    session.createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { variationFields ->
                        addIn(variationFields.cid.productOptionToken, cacheKeysChunk.mapToSet { it.token })
                        addIn(variationFields.cid.localeId, cacheKeysChunk.mapToSet { it.localeKey })
                    }
                        .set()
                }
                .groupBy { ProductOptionCacheKey(it.cid.productOptionToken, it.cid.localeId) }
                .mapValues { (_, dbProductOptionLocalizedVariationFields) ->
                    // There's actually only one `DbProductOptionLocalizedVariationFields` row per `ProductOptionCacheKey`,
                    // but in theory the way the query above expands `cacheKeys` can create duplicates,
                    // such as if we ever try to load the cache for the same product option token across multiple locales
                    val dbProductOptionLocalizedVariationField = dbProductOptionLocalizedVariationFields.first()
                    VariationFields(
                        styleGroupName = dbProductOptionLocalizedVariationField.styleGroupName,
                        styleName = dbProductOptionLocalizedVariationField.styleName,
                    )
                }
        }
    }

    private fun findPrePacksByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Collection<DbProductCollection> {
        return productTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { productTokensChunk ->
                session.createYawnCriteria(DbProductCollectionTable) { productCollections ->
                    val items = join(productCollections.items)
                    val productOptions = join(items.productOption)
                    addIn(productOptions.productToken, productTokensChunk)
                    addEq(productCollections.type, ProductCollection.Type.PREPACK)
                    addEq(productCollections.state, ProductCollection.State.PUBLISHED)
                    orderAsc(productCollections.token)
                }.list()
            }
            .asReadOnly(session)
            .distinctBy { it.token }
    }

    /** Takes the caller's [cache] so the English keys come from the same side of the switch as the rest. */
    private fun getEnglishLocalizedData(
        cache: LoadingCache<ProductOptionCacheKey, VariationFields>,
        localeKey: LocaleKey,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        localizedNamesByCacheKey: Map<ProductOptionCacheKey, VariationFields>,
    ): Map<Token<PRODUCT_OPTION>, VariationFields> {
        return if (localeKey != ENGLISH) {
            cache.getAll(
                productOptionTokens.mapToSet { ProductOptionCacheKey(it, ENGLISH) },
            )
        } else {
            localizedNamesByCacheKey
        }.mapKeys { (key, _) -> key.token }
    }

    /**
     * The two `products` columns needed to resolve a product's name translation, so the localized
     * name cache loader can skip hydrating the rest of [DbProduct].
     */
    @YawnProjection
    data class ProductNameStringId(
        val token: Token<PRODUCT>,
        val nameLocalizableStringId: LocalizableStringIdentifier?,
    )
}

private data class ProductCacheKey(val token: Token<PRODUCT>, val localeKey: LocaleKey)

private data class ProductOptionCacheKey(val token: Token<PRODUCT_OPTION>, val localeKey: LocaleKey)

internal fun CartProduct.toCartProductForCartRetrieval(localizedName: String?): CartProductForCartRetrieval {
    return CartProductForCartRetrieval(
        token = token,
        brandToken = brandToken,
        name = localizedName?.nullIfBlank() ?: untranslatedName,
        taxonomyTypeToken = taxonomyTypeToken,
        isOpenSizing = isOpenSizing,
        perStyleMinOrderQuantity = perStyleMinOrderQuantity,
        unitMultiplier = unitMultiplier,
        minOrderQuantity = minOrderQuantity,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        nonReturnableReason = nonReturnableReason,
        customizations = customizations,
        bestImage = bestImage,
        testerPrices = testerPrices,
        preorderable = preorderable,
        makerBestSeller = makerBestSeller == true, // TODO (jean): Update when CartProduct#makerBestSeller is non-nullable
        firstPurchasableAt = firstPurchasableAt,
        merchandisingType = merchandisingType,
        madeInCountry = madeInCountry,
        isSalesPaused = isSalesPaused == true,
        images = images.orEmpty(),
    )
}

internal fun CartProduct.toCartProductForCartUpdate(localizedName: String?): CartProductForCartUpdate {
    return CartProductForCartUpdate(
        token = token,
        brandToken = brandToken,
        name = localizedName?.nullIfBlank() ?: untranslatedName,
        isOpenSizing = isOpenSizing,
        perStyleMinOrderQuantity = perStyleMinOrderQuantity,
        customizations = customizations,
        testerPrices = testerPrices,
        preorderable = preorderable,
        custom = custom,
        isDeleted = isDeleted,
        lifecycleState = lifecycleState,
        expectedShipWindow = expectedShipWindow,
        merchandisingType = merchandisingType,
    )
}

internal fun CartProductOption.toCartProductOptionForCartRetrieval(
    localizedVariationFields: VariationFields?,
    englishVariationFields: VariationFields?,
    availableQuantity: InventoryQuantity,
): CartProductOptionForCartRetrieval {
    val styleName = localizedVariationFields?.styleName?.nullIfEmpty() ?: englishVariationFields?.styleName?.nullIfEmpty()
    val styleGroupName = localizedVariationFields?.styleGroupName?.nullIfEmpty() ?: englishVariationFields?.styleGroupName?.nullIfEmpty()

    return CartProductOptionForCartRetrieval(
        token = token,
        brandToken = brandToken,
        styleName = styleName,
        styleGroupName = styleGroupName,
        expectedShipDate = expectedShipWindow?.start?.millis,
        expectedShipWindowDays = expectedShipWindow?.durationDays?.toLong(),
        orderabilityType = orderabilityType,
        availableUnits = availableQuantity,
        brandCode = brandCode,
        isPrepack = isPrepack,
        isDeleted = isDeleted,
        bestImage = bestImage,
        sizeIndex = sizeIndex,
        soldInPrePacks = soldInPrePacks,
        measurements = measurements,
        caseMeasurements = caseMeasurements,
        isForSale = isForSale,
        isSalesPaused = isSalesPaused == true,
    )
}

internal fun CartProductOption.toCartProductOptionForCartUpdate(
    localizedVariationFields: VariationFields?,
    englishVariationFields: VariationFields?,
): CartProductOptionForCartUpdate {
    val localizedName = localizedVariationFields?.styleGroupName?.nullIfEmpty() ?: untranslatedName

    return CartProductOptionForCartUpdate(
        token = token,
        styleName = localizedVariationFields?.styleName?.nullIfEmpty(),
        englishStyleName = englishVariationFields?.styleName?.nullIfEmpty(),
        orderabilityType = orderabilityType,
        name = localizedName,
        productToken = productToken,
        brandToken = brandToken,
        isPreorder = isPreorder,
        expectedShipWindow = expectedShipWindow,
        isDeleted = isDeleted,
        lifecycleState = lifecycleState,
        hasTesters = hasTesters,
        isForSale = isForSale,
        tariffCode = tariffCode,
        predictedTariffCode = predictedTariffCode,
        prices = prices,
    )
}
