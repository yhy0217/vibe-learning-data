package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProductOption
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout.persistence.LocalizedProductDataProvider.OriginalLocaleKeys
import com.faire.layout.persistence.ProductsQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.TaxonomyType
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.translations.OnDemandTranslatable
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TAXONOMY_TYPE_TOKEN = "tt_1"
private const val BRAND_WRITTEN_NAME = "Bougie"
private const val BRAND_WRITTEN_DESCRIPTION = "Une belle bougie"
private const val TRANSLATED_NAME = "Candle"
private const val TRANSLATED_DESCRIPTION = "A lovely candle"
private const val CUSTOMIZATIONS_LOADED = "product_customizations was loaded"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BaseProductProducerTest {
    private val wireAdapter = mockk<WireAdapter>()
    private val uncachedWireAdapter = mockk<UncachedWireAdapter>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()
    private val localizedProductDataProvider = mockk<LocalizedProductDataProvider>()
    private val productOptionsWireCacheHealEnqueuer = mockk<ProductOptionsWireCacheHealEnqueuer>()
    private val enqueuedHeals = mutableListOf<EnqueuedHealCall>()

    private val producer = BaseProductProducer(
        wireAdapter = wireAdapter,
        uncachedWireAdapter = uncachedWireAdapter,
        transactor = transactor,
        localeKeyProvider = localeKeyProvider,
        localizedProductDataProvider = localizedProductDataProvider,
        productOptionsWireCacheHealEnqueuer = productOptionsWireCacheHealEnqueuer,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val layoutProduct = LayoutProduct(token = productToken.id, brandToken = brandToken.id)

    private val dbProduct = mockk<DbProduct>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductsQueries)
        mockkObject(AdminDelistedProductQueries)
        mockkObject(BrandQueries)
        enqueuedHeals.clear()

        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val block = firstArg<(ReadSession) -> Any>()
            block(session)
        }
        every { wireAdapter.toWire(any<DbProduct>()) } returns layoutProduct
        every { uncachedWireAdapter.toWire(any<DbProduct>()) } returns layoutProduct
        every { AdminDelistedProductQueries.isProductDelisted(session, productToken) } returns false
        every { BrandQueries.getMadeIn(session, brandToken) } returns null
        every { productOptionsWireCacheHealEnqueuer.enqueueIfNeeded(any(), any(), any(), any()) } answers {
            enqueuedHeals.add(
                EnqueuedHealCall(
                    productToken = firstArg(),
                    reason = secondArg(),
                    cachedOptionsCount = thirdArg(),
                    dbOptionsCount = arg(3),
                ),
            )
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductsQueries)
        unmockkObject(AdminDelistedProductQueries)
        unmockkObject(BrandQueries)
    }

    private fun mockSessionData(
        isBrand: Boolean = false,
        isRetailer: Boolean = false,
        isLoggedOut: Boolean = false,
        sessionBrandToken: Token<BRAND>? = null,
    ): SessionData {
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.isBrand } returns isBrand
        every { sessionData.isRetailer } returns isRetailer
        every { sessionData.isLoggedOut } returns isLoggedOut
        every { sessionData.brandToken } returns sessionBrandToken
        return sessionData
    }

    private fun stubProduct(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        madeInCountry: Country? = null,
        localizedData: LocalizedData? = null,
        description: String? = null,
        originalLocaleKeys: OriginalLocaleKeys? = null,
        viewerLocaleKey: LocaleKey = LocaleKey.ENGLISH,
    ) {
        every { localeKeyProvider.get() } returns viewerLocaleKey
        every {
            localizedProductDataProvider.getLocalizedData(listOf(productToken), viewerLocaleKey, false)
        } returns listOfNotNull(localizedData?.let { productToken to it }).toMap()
        every {
            localizedProductDataProvider.fetchOriginalLocaleKeys(listOf(productToken))
        } returns listOfNotNull(originalLocaleKeys?.let { productToken to it }).toMap()
        every {
            localizedProductDataProvider.fetchProductStringTranslations(productToken, listOf(), viewerLocaleKey)
        } returns mapOf()

        every { dbProduct.productOrderabilityCounts } returns null
        every { dbProduct.nonDeletedOptions } returns listOf()
        every { dbProduct.variationMap } returns null
        every { dbProduct.customizations } throws IllegalStateException(CUSTOMIZATIONS_LOADED)
        every { dbProduct.token } returns productToken
        every { dbProduct.brandToken } returns brandToken
        every { dbProduct.lifecycleState } returns lifecycleState
        every { dbProduct.madeInCountry } returns madeInCountry
        every { dbProduct.name } returns BRAND_WRITTEN_NAME
        every { dbProduct.description } returns description
        every { dbProduct.taxonomyType } returns null

        every { ProductsQueries.findByTokenOrNull(session, productToken) } returns dbProduct
    }

    @Test
    fun `produces returns base product data for an available product`() {
        stubProduct(localizedData = LocalizedData(name = TRANSLATED_NAME, description = null))

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product).isEqualTo(layoutProduct)
        assertThat(result.userTranslatedProductName.translated).isEqualTo(TRANSLATED_NAME)
        assertThat(result.productMadeIn).isNull()
    }

    /**
     * `nonDeletedOptionMeasurements` is read from the entity's non-deleted options, not from the wired product,
     * whose `options` list is narrowed to the purchasable ones. Pinning it here because a consumer that gates on
     * "does any option carry a measurement" disagrees with the monolith if the narrower list is ever substituted.
     */
    @Test
    fun `produces carries measurements for non-deleted options that the wired product omits`() {
        val measurements = Measurements(massUnit = MassUnit.GRAMS, weight = 150.0)
        stubProduct()
        val dbOption = mockk<DbProductOption> { every { this@mockk.measurements } returns measurements }
        every { dbProduct.nonDeletedOptions } returns listOf(dbOption)

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product.options).isEmpty()
        assertThat(result.nonDeletedOptionMeasurements).containsExactly(measurements)
    }

    @Test
    fun `produces does not load the product_customizations collection when the wired product has none`() {
        stubProduct()

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product.customizations).isEmpty()
    }

    @Test
    fun `produces falls back to the brand-written name when no localized row exists for the locale`() {
        stubProduct()

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.userTranslatedProductName.translated).isEqualTo(BRAND_WRITTEN_NAME)
    }

    @Test
    fun `produces fills the original name from the brand-written text in the name's source locale`() {
        stubProduct(
            localizedData = LocalizedData(name = TRANSLATED_NAME, description = null),
            originalLocaleKeys = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = LocaleKey.GERMAN),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        with(result.userTranslatedProductName) {
            assertThat(original).isEqualTo(BRAND_WRITTEN_NAME)
            assertThat(originalLocaleId).isEqualTo(LocaleKey.FRENCH.toLocaleId())
        }
    }

    @Test
    fun `produces takes the name's original locale from the description when the name has none`() {
        stubProduct(
            localizedData = LocalizedData(name = TRANSLATED_NAME, description = null),
            originalLocaleKeys = OriginalLocaleKeys(name = null, description = LocaleKey.GERMAN),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.userTranslatedProductName.originalLocaleId).isEqualTo(LocaleKey.GERMAN.toLocaleId())
    }

    @Test
    fun `produces leaves the original name empty when Dynamo has no brand-written translation`() {
        stubProduct(localizedData = LocalizedData(name = TRANSLATED_NAME, description = null))

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        with(result.userTranslatedProductName) {
            assertThat(original).isNull()
            assertThat(originalLocaleId).isNull()
        }
    }

    @Test
    fun `produces leaves the original name empty when the viewer reads the brand-written language`() {
        stubProduct(
            localizedData = LocalizedData(name = BRAND_WRITTEN_NAME, description = null),
            originalLocaleKeys = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = null),
            viewerLocaleKey = LocaleKey.FRENCH,
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        with(result.userTranslatedProductName) {
            assertThat(translated).isEqualTo(BRAND_WRITTEN_NAME)
            assertThat(original).isNull()
            assertThat(originalLocaleId).isNull()
        }
    }

    @Test
    fun `produces fills the original description from the brand-written text in the description's source locale`() {
        stubProduct(
            localizedData = LocalizedData(name = TRANSLATED_NAME, description = TRANSLATED_DESCRIPTION),
            description = BRAND_WRITTEN_DESCRIPTION,
            originalLocaleKeys = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = LocaleKey.GERMAN),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        with((result.description as OnDemandTranslatable.Translated).translation) {
            assertThat(original).isEqualTo(BRAND_WRITTEN_DESCRIPTION)
            assertThat(originalLocaleId).isEqualTo(LocaleKey.GERMAN.toLocaleId())
        }
    }

    @Test
    fun `produces takes the description's original locale from the name when the description has none`() {
        stubProduct(
            localizedData = LocalizedData(name = TRANSLATED_NAME, description = TRANSLATED_DESCRIPTION),
            description = BRAND_WRITTEN_DESCRIPTION,
            originalLocaleKeys = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = null),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        val translation = (result.description as OnDemandTranslatable.Translated).translation
        assertThat(translation.originalLocaleId).isEqualTo(LocaleKey.FRENCH.toLocaleId())
    }

    @Test
    fun `produces falls back to the brand-written name when the localized name is empty`() {
        stubProduct(localizedData = LocalizedData(name = "", description = null))

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.userTranslatedProductName.translated).isEqualTo(BRAND_WRITTEN_NAME)
    }

    @Test
    fun `produces throws not found when the product does not exist`() {
        every { ProductsQueries.findByTokenOrNull(session, productToken) } returns null

        assertThatThrownBy { producer.produces(productToken, mockSessionData(isRetailer = true)) }
            .isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `produces throws not found when the product is soft deleted`() {
        stubProduct(lifecycleState = Product.LifecycleState.SOFT_DELETED)

        assertThatThrownBy { producer.produces(productToken, mockSessionData(isRetailer = true)) }
            .isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `produces throws not found when a retailer session views a delisted product`() {
        stubProduct()
        every { AdminDelistedProductQueries.isProductDelisted(session, productToken) } returns true

        assertThatThrownBy { producer.produces(productToken, mockSessionData(isRetailer = true)) }
            .isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `produces does not check delisting for a session type that cannot be delisted for`() {
        stubProduct()
        every {
            AdminDelistedProductQueries.isProductDelisted(session, productToken)
        } throws IllegalStateException("should not be called for this session type")

        val result = producer.produces(productToken, mockSessionData())

        assertThat(result.product).isEqualTo(layoutProduct)
    }

    @Test
    fun `produces throws not found when a brand session views another brand's product`() {
        stubProduct()
        val otherBrandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            producer.produces(productToken, mockSessionData(isBrand = true, sessionBrandToken = otherBrandToken))
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `produces succeeds when a brand session views its own product`() {
        stubProduct()

        val result = producer.produces(productToken, mockSessionData(isBrand = true, sessionBrandToken = brandToken))

        assertThat(result.product).isEqualTo(layoutProduct)
    }

    @Test
    fun `produces falls back to the brand's made-in country when the product has none`() {
        stubProduct(madeInCountry = null)
        every { BrandQueries.getMadeIn(session, brandToken) } returns Country.CHN

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.productMadeIn).isEqualTo(Country.CHN)
    }

    @Test
    fun `produces prefers the product's own made-in country over the brand's`() {
        stubProduct(madeInCountry = Country.USA)
        every { BrandQueries.getMadeIn(session, brandToken) } returns Country.CHN

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.productMadeIn).isEqualTo(Country.USA)
    }

    @Test
    fun `produces returns a Translated description when a stored translation exists for the locale`() {
        stubProduct(localizedData = LocalizedData(name = TRANSLATED_NAME, description = TRANSLATED_DESCRIPTION))

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.description).isInstanceOf(OnDemandTranslatable.Translated::class.java)
        val translated = result.description as OnDemandTranslatable.Translated
        assertThat(translated.translation.translated).isEqualTo(TRANSLATED_DESCRIPTION)
    }

    @Test
    fun `produces returns an Untranslated description of the brand-written text when no localized row exists`() {
        stubProduct(
            description = BRAND_WRITTEN_DESCRIPTION,
            originalLocaleKeys = OriginalLocaleKeys(name = null, description = LocaleKey.FRENCH),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.description).isInstanceOf(OnDemandTranslatable.Untranslated::class.java)
        with(result.description as OnDemandTranslatable.Untranslated) {
            assertThat(source).isEqualTo(BRAND_WRITTEN_DESCRIPTION)
            assertThat(sourceLocaleKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(entityToken).isEqualTo(productToken)
        }
    }

    @Test
    fun `produces takes an Untranslated description's source locale from the name when the description has none`() {
        stubProduct(
            description = BRAND_WRITTEN_DESCRIPTION,
            originalLocaleKeys = OriginalLocaleKeys(name = LocaleKey.FRENCH, description = null),
        )

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat((result.description as OnDemandTranslatable.Untranslated).sourceLocaleKey)
            .isEqualTo(LocaleKey.FRENCH)
    }

    @Test
    fun `produces returns a null description when no description text exists`() {
        stubProduct()

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.description).isNull()
    }

    @Test
    fun `produces maps the separately replicated orderability counts onto the base product data`() {
        stubProduct()
        every { dbProduct.productOrderabilityCounts } returns mockk {
            every { preorderableOptionsCount } returns 2L
            every { immediatelyOrderableOptionsCount } returns 3L
        }

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.productOrderabilityCounts).isEqualTo(
            ProductOrderabilityCounts(
                preorderableOptionsCount = 2L,
                immediatelyOrderableOptionsCount = 3L,
            ),
        )
    }

    @Test
    fun `produces leaves the orderability counts null when the product has no counts row`() {
        stubProduct()

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.productOrderabilityCounts).isNull()
    }

    @Test
    fun `produces replaces the non-localized taxonomy type with the one wired for the user's locale`() {
        val dbTaxonomyType = mockk<DbTaxonomyType>()
        val localizedTaxonomyType = TaxonomyType(token = TAXONOMY_TYPE_TOKEN, name = "Bougies")
        every { wireAdapter.toWire(any<DbProduct>()) } returns layoutProduct.copy(
            taxonomyType = TaxonomyType(token = TAXONOMY_TYPE_TOKEN, name = "Candles"),
        )
        every { wireAdapter.toWire(dbTaxonomyType) } returns localizedTaxonomyType
        stubProduct()
        every { dbProduct.taxonomyType } returns dbTaxonomyType

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product.taxonomyType).isEqualTo(localizedTaxonomyType)
    }

    @Test
    fun `produces uses cached product without enqueueing a heal job when options match db`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val cachedProduct = layoutProduct.copy(
            options = listOf(ProductOptionsWireCacheTestFixtures.layoutProductOption(optionToken.id)),
        )
        every { wireAdapter.toWire(any<DbProduct>()) } returns cachedProduct
        every { uncachedWireAdapter.toWire(any<DbProduct>()) } throws IllegalStateException("should not rewire")
        stubProduct()
        stubNonDeletedOption(optionToken)

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product).isEqualTo(cachedProduct)
        assertThat(enqueuedHeals).isEmpty()
    }

    @Test
    fun `produces serves fresh option state and enqueues a heal job when cached option state is stale`() {
        val dbTaxonomyType = mockk<DbTaxonomyType>()
        val localizedTaxonomyType = TaxonomyType(token = TAXONOMY_TYPE_TOKEN, name = "Bougies")
        val englishTaxonomyType = TaxonomyType(token = TAXONOMY_TYPE_TOKEN, name = "Candles")
        stubStaleOptionState(taxonomyType = englishTaxonomyType)
        every { dbProduct.taxonomyType } returns dbTaxonomyType
        every { wireAdapter.toWire(dbTaxonomyType) } returns localizedTaxonomyType

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        with(result.product) {
            assertThat(options.single().state).isEqualTo(Product.State.FOR_SALE)
            assertThat(taxonomyType).isEqualTo(localizedTaxonomyType)
        }
        assertThat(enqueuedHeals).containsExactly(
            EnqueuedHealCall(
                productToken = productToken,
                reason = MismatchReason.FIELD_DIFFERS_SAME_VERSION,
                cachedOptionsCount = 1,
                dbOptionsCount = 1,
            ),
        )
    }

    @Test
    fun `produces serves fresh product when cached options omit an option present in db`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every { wireAdapter.toWire(any<DbProduct>()) } returns layoutProduct.copy(options = listOf())
        every { uncachedWireAdapter.toWire(any<DbProduct>()) } returns layoutProduct.copy(
            options = listOf(ProductOptionsWireCacheTestFixtures.layoutProductOption(optionToken.id)),
        )
        stubProduct()
        stubNonDeletedOption(optionToken)

        val result = producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(result.product.options.map { it.token }).containsExactly(optionToken.id)
        assertThat(enqueuedHeals).containsExactly(
            EnqueuedHealCall(
                productToken = productToken,
                reason = MismatchReason.OPTION_SET_DIFFERS,
                cachedOptionsCount = 0,
                dbOptionsCount = 1,
            ),
        )
    }

    @Test
    fun `produces enqueues the heal job after the replica read transaction completes`() {
        var inReplicaTransaction = false
        var enqueuedInsideTransaction: Boolean? = null
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            inReplicaTransaction = true
            try {
                firstArg<(ReadSession) -> Any>()(session)
            } finally {
                inReplicaTransaction = false
            }
        }
        every { productOptionsWireCacheHealEnqueuer.enqueueIfNeeded(any(), any(), any(), any()) } answers {
            enqueuedInsideTransaction = inReplicaTransaction
        }
        stubStaleOptionState()

        producer.produces(productToken, mockSessionData(isRetailer = true))

        assertThat(enqueuedInsideTransaction).isFalse()
    }

    private data class EnqueuedHealCall(
        val productToken: Token<PRODUCT>,
        val reason: MismatchReason,
        val cachedOptionsCount: Int,
        val dbOptionsCount: Int,
    )

    private fun stubStaleOptionState(taxonomyType: TaxonomyType? = null) {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every { wireAdapter.toWire(any<DbProduct>()) } returns layoutProduct.copy(
            options = listOf(
                ProductOptionsWireCacheTestFixtures.layoutProductOption(
                    token = optionToken.id,
                    state = Product.State.SALES_PAUSED,
                ),
            ),
            taxonomyType = taxonomyType,
        )
        every { uncachedWireAdapter.toWire(any<DbProduct>()) } returns layoutProduct.copy(
            options = listOf(ProductOptionsWireCacheTestFixtures.layoutProductOption(optionToken.id)),
            taxonomyType = taxonomyType,
        )
        stubProduct()
        stubNonDeletedOption(optionToken)
    }

    private fun stubNonDeletedOption(token: Token<PRODUCT_OPTION>) {
        val snapshot = ProductOptionsWireCacheTestFixtures.optionSnapshot(token)
        every { dbProduct.nonDeletedOptions } returns listOf(
            mockk {
                every { this@mockk.token } returns token
                every { version } returns snapshot.version
                every { this@mockk.state } returns snapshot.state
                every { lifecycleState } returns snapshot.lifecycleState
                every { brandAvailability } returns snapshot.brandAvailability
                every { orderabilityType } returns snapshot.orderabilityType
                every { soldInPrePacks } returns snapshot.soldInPrePacks
                every { expectedShipDate } returns snapshot.expectedShipDateMillis?.toDateTime()
                every { expectedShipWindowDays } returns snapshot.expectedShipWindowDays?.toInt()
                every { backorderedUntilDate } returns snapshot.backorderedUntilDateMillis?.toDateTime()
                every { stopSellingAt } returns snapshot.stopSellingAtMillis?.toDateTime()
                every { measurements } returns Measurements()
            },
        )
    }
}
