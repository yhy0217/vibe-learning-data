package com.faire.catalogs.bulk_products.admin.product_csv

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.bulk_products.admin.product_csv.service.PaginatedProductCatalogIterator
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DatabaseBackedTestWireCache
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private val TEST_TIME = DateTime(2026, 1, 1, 0, 0)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PaginatedProductCatalogIteratorComponentTest {
    @MiskTestModule
    private val module = paginatedProductCatalogIteratorTestModule()

    @Inject
    private lateinit var dbProductVariationMapFactory: DbCatalogProductVariationMap.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    @Test
    fun `yields all products across page boundaries`() {
        val (brandToken, expectedTokens) = seedBrandWithProducts(productCount = 7)

        val iterator = PaginatedProductCatalogIterator(
            transactor,
            wireCache,
            brandToken,
            pageSize = 3,
        )
        val pages = iterator.asSequence().toList()

        assertThat(pages.map { it.size }).containsExactly(3, 3, 1)
        assertThat(pages.flatten().map { it.token }).containsExactlyInAnyOrderElementsOf(expectedTokens)
    }

    private fun seedBrandWithProducts(productCount: Int): Pair<Token<BRAND>, List<String>> {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-339712") {
            importedEntityWriteEnforcer.allowImportedEntityWrites {
                transactor.callPrimary { session ->
                    val dbBrand = seedDbBrand(session)
                    val productTokens = (1..productCount).map { seedProduct(session, dbBrand).id }
                    dbBrand.token to productTokens
                }
            }
        }
    }

    private fun seedProduct(session: WriteSession, dbBrand: DbCatalogBrand): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        val dbVariationMap = dbProductVariationMapFactory.create(
            session = session,
            productToken = productToken,
            brandToken = dbBrand.token,
            variationMap = ValidatedProductVariationMap(entries = listOf()),
            localeKey = ENGLISH,
        )
        session.save(
            DbCatalogProduct(
                token = productToken,
                brand = dbBrand,
                name = "Test Product",
                idempotenceToken = null,
                dbProductVariationMap = dbVariationMap,
            ),
        )
        return productToken
    }

    private fun seedDbBrand(session: WriteSession): DbCatalogBrand {
        val event = brandEvent(Token.generate())
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }
}

private fun paginatedProductCatalogIteratorTestModule(): KAbstractModule {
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
            bind<WireCache>().to<DatabaseBackedTestWireCache>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

private fun brandEvent(brandToken: Token<BRAND>): BrandEvent {
    return BrandEvent(
        id = TEST_TIME.millis,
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
        createdAt = TEST_TIME,
        updatedAt = TEST_TIME,
        firstActiveAt = TEST_TIME,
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
