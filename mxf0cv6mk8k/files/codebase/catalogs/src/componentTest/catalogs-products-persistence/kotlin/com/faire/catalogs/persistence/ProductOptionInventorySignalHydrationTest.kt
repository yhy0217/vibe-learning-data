package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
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
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.RegexQueryInterceptor
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private val selectInventorySignalsPattern = Regex(
    "SELECT\\s+.+\\bFROM\\b\\s+product_option_inventory_signals\\b",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionInventorySignalHydrationTest {
    @MiskTestModule
    private val module = productOptionInventorySignalHydrationTestModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    @field:Named("selectInventorySignals")
    private lateinit var selectInventorySignalsQueryInterceptor: RegexQueryInterceptor

    @Test
    fun `fetching option inventories hydrates signals via a single batched query without per-option selects`() {
        val optionTokens = (1..5).map { Token.generate<PRODUCT_OPTION>() }

        transactor.callPrimary { session ->
            for (optionToken in optionTokens) {
                ProductOptionInventorySignalsWriter.upsert(
                    session = session,
                    productOptionToken = optionToken,
                    inventoryStatus = ProductOptionInventoryStatus.LOW_STOCK,
                    isSellingFast = false,
                )
            }
        }

        selectInventorySignalsQueryInterceptor.resetQueries()

        val signals = transactor.callPrimaryReadOnly { session ->
            ProductOptionInventorySignalsQueries.findByTokens(session, optionTokens)
        }

        assertThat(signals).hasSize(5)
        assertThat(signals).allSatisfy { signal ->
            assertThat(signal.inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        }
        val signalSelects = selectInventorySignalsQueryInterceptor.queries
        assertThat(signalSelects).hasSize(1)
        assertThat(signalSelects.single()).containsPattern("(?i)\\bin\\s*\\(")
    }

    @Test
    fun `loading a product option outside the inventory query does not select inventory signals`() {
        val optionToken = seedProductWithOption()

        selectInventorySignalsQueryInterceptor.resetQueries()

        transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, optionToken)
        }

        assertThat(selectInventorySignalsQueryInterceptor.queries).isEmpty()
    }

    private fun seedProductWithOption(): Token<PRODUCT_OPTION> {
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
                    name = "signal hydration product",
                    idempotenceToken = null,
                    dbProductVariationMap = dbVariationMap,
                )
                session.save(dbProduct)

                val dbProductOption = dbProductOptionFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productOption = BrandProductOptionUpdate(brandCode = "HYDRATE-1"),
                )
                dbProduct.addOption(dbProductOption)
                session.update(dbProduct)

                dbProductOption.token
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
}

private fun productOptionInventorySignalHydrationTestModule(): KAbstractModule {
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
            install(
                RegexQueryInterceptor.Module(
                    Named("selectInventorySignals"),
                    selectInventorySignalsPattern,
                ),
            )

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(SignalHydrationNoopImageUpdater)
        }
    }
}

private object SignalHydrationNoopImageUpdater : ImageUpdater {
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

private fun brandEvent(brandToken: Token<BRAND>, now: DateTime): BrandEvent {
    return BrandEvent(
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
        brandValues = BrandEvent.BrandValues(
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
