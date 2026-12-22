package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.images.ImageUpdater
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.product.BrandProductOptionUpdate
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
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionDormantProductsCountQueriesTest {
    @MiskTestModule
    private val module = productOptionDormantProductsCountQueriesTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    @Test
    fun `counts an out of stock option whose product is dormant eligible`() {
        val brandToken = seedBrand(SeededProduct(isInStock = false, isDormantEligible = true))

        assertThat(getDormantProductsCount(brandToken)).isEqualTo(1L)
    }

    @Test
    fun `does not count an out of stock option whose product is not dormant eligible`() {
        val brandToken = seedBrand(SeededProduct(isInStock = false, isDormantEligible = false))

        assertThat(getDormantProductsCount(brandToken)).isEqualTo(0L)
    }

    @Test
    fun `does not count an out of stock option whose product has no dormant status row`() {
        val brandToken = seedBrand(SeededProduct(isInStock = false, isDormantEligible = null))

        assertThat(getDormantProductsCount(brandToken)).isEqualTo(0L)
    }

    @Test
    fun `does not count an in stock option whose product is dormant eligible`() {
        val brandToken = seedBrand(SeededProduct(isInStock = true, isDormantEligible = true))

        assertThat(getDormantProductsCount(brandToken)).isEqualTo(0L)
    }

    @Test
    fun `stays a subset of the out of stock availability bucket`() {
        val brandToken = seedBrand(
            SeededProduct(isInStock = false, isDormantEligible = true),
            SeededProduct(isInStock = false, isDormantEligible = false),
            SeededProduct(isInStock = true, isDormantEligible = true),
        )

        val outOfStockCount = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getCountsByAvailability(
                session = session,
                brandToken = brandToken,
                query = null,
                optionLifecycleStates = null,
                shouldExcludePreorderFromAvailabilityCounts = true,
                shouldCountUnpublishedInItsOwnBucket = true,
                expandProductLifecycleFilter = false,
            )
        }.getValue(AVAILABILITY_OUT_OF_STOCK.toString())

        assertThat(outOfStockCount).isEqualTo(2L)
        assertThat(getDormantProductsCount(brandToken)).isEqualTo(1L)
    }

    private fun getDormantProductsCount(brandToken: Token<BRAND>): Long {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getDormantProductsCount(
                session = session,
                brandToken = brandToken,
                query = null,
                optionLifecycleStates = null,
                shouldExcludePreorderFromAvailabilityCounts = true,
                shouldCountUnpublishedInItsOwnBucket = true,
                expandProductLifecycleFilter = false,
            ) { this }
        }
    }

    private fun seedBrand(vararg seededProducts: SeededProduct): Token<BRAND> {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-339712") {
            importedEntityWriteEnforcer.allowImportedEntityWrites {
                transactor.callPrimary { session ->
                    val dbBrand = seedDbBrand(session)
                    for (seededProduct in seededProducts) {
                        seedPublishedProductWithSingleOption(session, dbBrand, seededProduct)
                    }
                    dbBrand.token
                }
            }
        }
    }

    private fun seedPublishedProductWithSingleOption(
        session: WriteSession,
        dbBrand: DbCatalogBrand,
        seededProduct: SeededProduct,
    ) {
        val productToken = Token.generate<PRODUCT>()
        val dbVariationMap = DbCatalogProductVariationMap(
            productToken = productToken,
            brandToken = dbBrand.token,
        )
        session.save(dbVariationMap)

        val dbProduct = DbCatalogProduct(
            token = productToken,
            brand = dbBrand,
            name = "dormant product",
            idempotenceToken = null,
            dbProductVariationMap = dbVariationMap,
        )
        dbProduct.states.publish()
        session.save(dbProduct)

        val dbProductOption = dbProductOptionFactory.create(
            session = session,
            dbProduct = dbProduct,
            productOption = BrandProductOptionUpdate(brandCode = "DORMANT-${productToken.id}"),
        )
        dbProductOption.states.publish()
        dbProductOption.setAvailability(seededProduct.isInStock)
        dbProduct.addOption(dbProductOption)
        session.update(dbProduct)

        if (seededProduct.isDormantEligible != null) {
            session.save(
                DbCatalogProductDormantStatus(
                    productToken = productToken,
                    isDormantEligible = seededProduct.isDormantEligible,
                    computedAt = TEST_TIME,
                ),
            )
        }
    }

    private fun seedDbBrand(session: WriteSession): DbCatalogBrand {
        val brandToken = Token.generate<BRAND>()
        val event = brandEvent(brandToken)
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }

    /** `isDormantEligible = null` seeds no `product_dormant_statuses` row for the product at all. */
    private data class SeededProduct(
        val isInStock: Boolean,
        val isDormantEligible: Boolean?,
    )
}

private fun productOptionDormantProductsCountQueriesTestModule(): KAbstractModule {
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

private fun brandEvent(brandToken: Token<BRAND>): BrandEvent {
    val now = TEST_TIME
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
