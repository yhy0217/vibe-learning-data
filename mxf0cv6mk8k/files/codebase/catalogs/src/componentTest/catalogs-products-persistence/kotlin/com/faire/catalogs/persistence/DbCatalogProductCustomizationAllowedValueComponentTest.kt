package com.faire.catalogs.persistence

import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValueTable
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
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
import com.faire.core.time.TestClockModule
import com.faire.images.ImageUpdater
import com.faire.localization.LocaleKey
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private fun productCustomizationAllowedValueComponentTestModule(): KAbstractModule {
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
            install(TestClockModule())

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
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductCustomizationAllowedValueComponentTest {
    @MiskTestModule
    private val module = productCustomizationAllowedValueComponentTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbProductCustomizationAllowedValueFactory: DbCatalogProductCustomizationAllowedValue.Factory

    @Test
    fun `factory create persists value token and toWire localized text`() {
        val saved = replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("CG-3771") {
            transactor.callPrimary { session ->
                val dbProduct = seedProduct(session)
                val dbProductCustomization = DbCatalogProductCustomization(
                    dbProduct = dbProduct,
                    orderIndex = 0,
                    instructions = "",
                    fieldName = null,
                )
                session.save(dbProductCustomization)

                dbProductCustomizationAllowedValueFactory.create(
                    session = session,
                    dbProductCustomization = dbProductCustomization,
                    value = "Small",
                    orderIndex = 0,
                    localeKey = LocaleKey.ENGLISH,
                )
            }
        }

        assertThat(saved.token).isNotNull()
        assertThat(saved.value).isEqualTo("Small")
        assertThat(saved.valueLocalizableStringId).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val loaded = session.createYawnCriteria(DbCatalogProductCustomizationAllowedValueTable) { v ->
                addEq(v.token, saved.token)
            }.uniqueResult()!!
            assertThat(loaded.value).isEqualTo("Small")
            assertThat(loaded.token).isEqualTo(saved.token)
            assertThat(loaded.valueLocalizableStringId).isEqualTo(saved.valueLocalizableStringId)

            val wired = wireAdapter.toWire(loaded)
            assertThat(wired.token).isEqualTo(saved.token.id)
            assertThat(wired.value_).isEqualTo("Small")
        }
    }

    private fun seedProduct(session: WriteSession): DbCatalogProduct {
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
        return dbProduct
    }

    private fun seedBrand(session: WriteSession): DbCatalogBrand {
        val brandToken = Token.generate<BRAND>()
        val event = brandEvent(brandToken, clock)
        val dbBrand = DbCatalogBrand()
        dbBrand.initialize(session, event)
        dbBrand.sync(event)
        session.save(dbBrand)
        return dbBrand
    }
}

private fun brandEvent(brandToken: Token<BRAND>, clock: TestClock): com.faire.brands.BrandEvent {
    val now = clock.currentDateTime()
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
