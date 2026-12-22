package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private fun productOptionOwnershipQueriesTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

private object NoopImageUpdater : ImageUpdater {
    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: Token<USER>?,
    ) = Unit

    override fun setTags(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tags: Set<String>,
    ) = Unit

    override fun removeTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit

    override fun setType(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        type: Image.Type?,
    ) = Unit

    override fun addTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionOwnershipQueriesTest {
    @MiskTestModule
    private val module = productOptionOwnershipQueriesTestModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @BeforeEach
    fun setUp() {
        TestWarningAppender.reset()
    }

    @Test
    fun `brandOwnsAllProductOptions returns true for chunked tokens and ignores duplicates`() {
        val seededProduct = seedProductWithOptions(count = BATCH_FETCH_CHUNK_SIZE + 1)
        val optionTokensWithDuplicate = seededProduct.optionTokens + seededProduct.optionTokens.first()

        val result = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.brandOwnsAllProductOptions(session, seededProduct.brandToken, optionTokensWithDuplicate)
        }

        assertThat(result).isTrue()
        assertThat(TestWarningAppender.takeLastMessageContaining("Unbounded query returned")).isNull()
    }

    @Test
    fun `brandOwnsAllProductOptions returns false when another brand owns a token in a later chunk`() {
        val seededProduct = seedProductWithOptions(count = BATCH_FETCH_CHUNK_SIZE)
        val otherBrandOptionToken = seedProductWithOptions(count = 1).optionTokens.single()

        val result = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.brandOwnsAllProductOptions(
                session,
                seededProduct.brandToken,
                seededProduct.optionTokens + otherBrandOptionToken,
            )
        }

        assertThat(result).isFalse()
        assertThat(TestWarningAppender.takeLastMessageContaining("Unbounded query returned")).isNull()
    }

    @Test
    fun `brandOwnsAllProductOptions returns true for empty tokens`() {
        val brandToken = Token.generate<BRAND>()

        val result = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.brandOwnsAllProductOptions(session, brandToken, listOf())
        }

        assertThat(result).isTrue()
    }

    private fun seedProductWithOptions(count: Int): SeededProduct {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-339712") {
            transactor.callPrimary { session ->
                val dbBrand = seedBrand(session)
                val productToken = Token.generate<PRODUCT>()
                val dbVariationMap = DbCatalogProductVariationMap(
                    productToken = productToken,
                    brandToken = dbBrand.token,
                )
                session.save(dbVariationMap)

                val dbProduct = DbCatalogProduct(
                    token = productToken,
                    brand = dbBrand,
                    name = "Test Product",
                    idempotenceToken = null,
                    dbProductVariationMap = dbVariationMap,
                )
                session.save(dbProduct)

                val optionTokens = List(count) { index ->
                    val dbProductOption = dbProductOptionFactory.create(
                        session = session,
                        dbProduct = dbProduct,
                        productOption = BrandProductOptionUpdate(brandCode = "SKU-$index"),
                    )
                    dbProduct.addOption(dbProductOption)
                    dbProductOption.token
                }
                session.update(dbProduct)

                SeededProduct(
                    brandToken = dbBrand.token,
                    optionTokens = optionTokens,
                )
            }
        }
    }

    private fun seedBrand(session: WriteSession): DbCatalogBrand {
        val brandToken = Token.generate<BRAND>()
        val event = brandEvent(brandToken, clock.currentDateTime())
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }

    private data class SeededProduct(
        val brandToken: Token<BRAND>,
        val optionTokens: List<Token<PRODUCT_OPTION>>,
    )

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpClass() {
            Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        }
    }
}

private fun brandEvent(brandToken: Token<BRAND>, now: DateTime): com.faire.brands.BrandEvent {
    return com.faire.brands.BrandEvent(
        id = now.millis,
        token = brandToken,
        version = 1L,
        name = "Test Brand",
        active = true,
        state = Brand.State.NEW,
        accessToken = null,
        score = null,
        profileImage = null,
        hideChat = false,
        vacationStartDate = null,
        vacationEndDate = null,
        vacationBannerText = null,
        vacation = null,
        createdAt = now,
        updatedAt = now,
        firstActiveAt = now,
        numberOfStockists = null,
        selectedForInternationalBestSellers = null,
        isInternal = false,
        leadTimeDays = null,
        lowerBoundLeadTimeDays = null,
        upperBoundLeadTimeDays = null,
        shipsFromState = null,
        shipsFromCountry = null,
        inferredShipsFromCountry = null,
        basedInState = null,
        madeInState = null,
        basedInCountry = null,
        madeInCountry = null,
        defaultShippingCountry = null,
        defaultShippingState = null,
        brandValues = com.faire.brands.BrandEvent.BrandValues(
            notSoldOnAmazon = null,
            handMade = null,
            ecoFriendly = null,
            charitable = null,
            womenOwned = null,
            smallBatch = null,
            organic = null,
            givesBack = null,
        ),
        madeInEurope = null,
        commissionBps = null,
        minimums = null,
        forbidsOnlineOnlyRetailers = null,
        forbidsSocialMediaOnlyRetailers = null,
        forbidsBusinessUseBuyers = null,
        forbiddenStates = listOf(),
        restrictedGeoConstraints = listOf(),
        activeProductsCount = null,
        squaredImage = null,
        images = setOf(),
        isZipCodeProtectionEnabled = null,
        shopCurrency = "USD",
        primaryCategory = Brand.PrimaryCategory.OTHER_CATEGORY,
        isCurrentlyTopShop = false,
        allowsScheduledOrders = false,
        businessIdentifiers = listOf(),
        shipsFromAddress = null,
        catalogBuildLocaleKey = null,
        ownerUserToken = null,
    )
}
