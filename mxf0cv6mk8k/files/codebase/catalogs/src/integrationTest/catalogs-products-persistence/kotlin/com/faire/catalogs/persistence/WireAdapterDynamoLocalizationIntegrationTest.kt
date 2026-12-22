package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireCache
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireResult
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.seedMap
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class WireAdapterDynamoLocalizationIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var dynamoLocalizableWireCache: DynamoLocalizableWireCache

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire caches products raw and localizes them from dynamo`() {
        val product = buildProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)

        val wiredProduct = wireInLocale(LocaleKey.FRENCH, listOf(productToken)).single()

        assertThat(wiredProduct.name).isEqualTo("$DYNAMO_PREFIX${product.name}")
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.name).isEqualTo(product.name)
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWireResult returns the raw proto alongside the dynamo localized one`() {
        val product = buildProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)

        val wireResult = wireResultInLocale(LocaleKey.FRENCH, productToken)

        assertThat(wireResult).isInstanceOf(WireResult.DynamoLocalized::class.java)
        val dynamoLocalized = wireResult as WireResult.DynamoLocalized
        assertThat(dynamoLocalized.message.name).isEqualTo("$DYNAMO_PREFIX${product.name}")
        assertThat(dynamoLocalized.nonLocalized.name).isEqualTo(product.name)
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `raw lookups cache products raw without writing the user locale`() {
        val product = buildProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)

        val raw = rawInLocale(LocaleKey.FRENCH, productToken)

        assertThat(raw?.name).isEqualTo(product.name)
        assertThat(cachedProduct(productToken, LocaleKey.RAW)).isEqualTo(raw)
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `raw lookups serve the raw entry toWire keeps`() {
        val productToken = buildProduct().token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)
        wireInLocale(LocaleKey.FRENCH, listOf(productToken))
        val cachedRaw = requireNotNull(cachedProduct(productToken, LocaleKey.RAW))

        assertThat(rawInLocale(LocaleKey.FRENCH, productToken)).isEqualTo(cachedRaw)
    }

    @Test
    fun `raw lookups omit tokens without a product`() {
        val missingToken = "p_missing".toToken<PRODUCT>()

        assertThat(rawInLocale(LocaleKey.ENGLISH, missingToken)).isNull()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `token lookups localize products from dynamo without caching the user locale`() {
        val product = buildProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)

        val lookedUp = lookUpInLocale(LocaleKey.FRENCH, listOf(productToken)).getValue(productToken)

        assertThat(lookedUp.name).isEqualTo("$DYNAMO_PREFIX${product.name}")
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.name).isEqualTo(product.name)
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `single token lookups localize products from dynamo without caching the user locale`() {
        val product = buildProduct()
        val productToken = product.token!!.toToken<PRODUCT>()
        seedFrenchTranslations(productToken)

        val lookedUp = inLocale(LocaleKey.FRENCH) {
            wireCache.getEntity(
                localeKey = LocaleKey.FRENCH,
                cacheName = DbCatalogProduct.WIRE_CACHE_NAME,
                entityClass = DbCatalogProduct::class.java,
                adapter = Product.ADAPTER,
                cacheKey = productToken.id,
            )
        }

        assertThat(lookedUp.name).isEqualTo("$DYNAMO_PREFIX${product.name}")
        assertThat(cachedProduct(productToken, LocaleKey.RAW)?.name).isEqualTo(product.name)
        assertThat(cachedProduct(productToken, LocaleKey.FRENCH)).isNull()
    }

    private fun lookUpInLocale(localeKey: LocaleKey, productTokens: List<Token<PRODUCT>>): Map<Token<PRODUCT>, Product> {
        return inLocale(localeKey) { wireCache.getProductsByTokens(productTokens) }
    }

    private fun <T> inLocale(localeKey: LocaleKey, block: () -> T): T {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = localeKey.seedMap(),
        ) {
            block()
        }
    }

    private fun rawInLocale(localeKey: LocaleKey, productToken: Token<PRODUCT>): Product? {
        return inLocale(localeKey) {
            dynamoLocalizableWireCache.getRawEntitiesBatchedToken(
                cacheName = DbCatalogProduct.WIRE_CACHE_NAME,
                entityClass = DbCatalogProduct::class.java,
                adapter = Product.ADAPTER,
                cacheKeys = listOf(productToken),
            )[productToken]
        }
    }

    private fun buildProduct(): Product {
        return productBuilderProvider.get()
            .addVariations("Color", "Red")
            .build(brand)
    }

    private fun seedFrenchTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = "$DYNAMO_PREFIX$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.FRENCH,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }

    private fun cachedProduct(productToken: Token<PRODUCT>, localeKey: LocaleKey): Product? {
        return wireCache.getProductsByTokens(
            localeKey = localeKey,
            productTokens = listOf(productToken),
            useBestEffortLookup = true,
        )[productToken]
    }

    private fun wireInLocale(localeKey: LocaleKey, productTokens: List<Token<PRODUCT>>): List<Product> {
        return inPrimarySessionInLocale(localeKey) { session ->
            wireAdapter.toWire(productTokens.map { ProductQueries.findByToken(session, it) })
        }
    }

    private fun wireResultInLocale(localeKey: LocaleKey, productToken: Token<PRODUCT>): WireResult<Product> {
        return inPrimarySessionInLocale(localeKey) { session ->
            wireAdapter.toWireResult(ProductQueries.findByToken(session, productToken))
        }
    }

    private fun <T> inPrimarySessionInLocale(localeKey: LocaleKey, block: (WriteSession) -> T): T {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = localeKey.seedMap(),
        ) {
            transactor.callPrimary { session -> block(session) }
        }
    }
}

private const val DYNAMO_PREFIX = "dynamo:"
