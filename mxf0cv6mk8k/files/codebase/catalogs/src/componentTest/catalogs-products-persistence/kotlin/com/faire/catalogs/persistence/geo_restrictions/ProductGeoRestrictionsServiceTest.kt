package com.faire.catalogs.persistence.geo_restrictions

import com.faire.address.Country
import com.faire.api.isNotFound
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.geo_restrictions.queries.ProductGeoRestrictionQueries
import com.faire.catalogs.persistence.geo_restrictions.service.ProductGeoRestrictionsService
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.EventPublisherModule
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
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val SEED_WRITE_TICKET = "FD-349897"

private fun productGeoRestrictionsServiceTestModule(): KAbstractModule {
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
            install(EventPublisherModule.create<ProductGeoRestrictionEvent>())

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

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionsServiceTest {
    @MiskTestModule
    private val module = productGeoRestrictionsServiceTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var productGeoRestrictionsService: ProductGeoRestrictionsService

    @Inject
    private lateinit var productGeoRestrictionTestHelper: ProductGeoRestrictionTestHelper

    @Inject
    private lateinit var catalogProductFetcher: CatalogProductFetcher

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val seeded = seedBrandAndProduct()
        brandToken = seeded.brandToken
        productToken = seeded.productToken
    }

    @Test
    fun `batch reads active restrictions only for requested products`() {
        val secondProduct = seedBrandAndProduct()
        val unrequestedProduct = seedBrandAndProduct()
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.CAN)
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.MEX, isActive = false)
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = secondProduct.productToken,
            brandToken = secondProduct.brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
        )
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = unrequestedProduct.productToken,
            brandToken = unrequestedProduct.brandToken,
            country = Country.MEX,
        )

        val result = transactor.callPrimaryReadOnly { session ->
            ProductGeoRestrictionQueries.findActiveByProductTokens(
                session,
                setOf(productToken, secondProduct.productToken),
            ).map { it.productToken to it.toGeoConstraint() }
        }

        assertThat(result).containsExactlyInAnyOrder(
            productToken to GeoConstraint(country = Country.CAN.iso3166alpha3),
            secondProduct.productToken to GeoConstraint(
                country = Country.CAN.iso3166alpha3,
                stateOrProvince = StateOrProvince.CAN_BC,
            ),
        )
    }

    @Test
    fun `empty product tokens never match any restrictions`() {
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.CAN)

        val result = transactor.callPrimaryReadOnly { session ->
            ProductGeoRestrictionQueries.findActiveByProductTokens(session, setOf())
        }

        assertThat(result).isEmpty()
    }

    @Test
    fun `batch service returns an entry for each requested product and only active restrictions`() {
        val unrestrictedProduct = seedBrandAndProduct()
        val unrequestedProduct = seedBrandAndProduct()
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.CAN)
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.MEX, isActive = false)
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = unrequestedProduct.productToken,
            brandToken = unrequestedProduct.brandToken,
            country = Country.MEX,
        )

        val result = productGeoRestrictionsService.getActiveGeoRestrictionsForProducts(
            setOf(productToken, unrestrictedProduct.productToken),
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                productToken to listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
                unrestrictedProduct.productToken to listOf(),
            ),
        )
    }

    @Test
    fun `batch service returns an empty map for an empty request`() {
        productGeoRestrictionTestHelper.createCountryRestriction(productToken, brandToken, Country.CAN)

        assertThat(productGeoRestrictionsService.getActiveGeoRestrictionsForProducts(setOf())).isEmpty()
    }

    @Test
    fun `deactivates all restrictions when given an empty list`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = listOf(),
        )

        assertThat(result).isEmpty()
        assertThat(productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)).isEmpty()
    }

    @Test
    fun `creates state-level restrictions from scratch`() {
        val constraints = listOf(
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_AB),
        )

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = constraints,
        )

        assertThat(result).hasSize(2)
        for (constraint in result) {
            assertThat(constraint.country).isEqualTo(Country.CAN.iso3166alpha3)
            assertThat(constraint.stateOrProvince).isIn(StateOrProvince.CAN_BC, StateOrProvince.CAN_AB)
            assertThat(constraint.countryGroup).isNull()
        }
    }

    @Test
    fun `transitions from country-level to state-level restrictions atomically`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        val constraints = listOf(
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_AB),
        )

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = constraints,
        )

        assertThat(result).hasSize(2)
        assertThat(result.map { it.stateOrProvince }).containsExactlyInAnyOrder(
            StateOrProvince.CAN_BC,
            StateOrProvince.CAN_AB,
        )

        val remaining = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)
        assertThat(remaining).noneMatch { it.stateOrProvince == null }
    }

    @Test
    fun `transitions from state-level to country-level restrictions atomically`() {
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
        )
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_AB,
        )

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
        )

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(country).isEqualTo(Country.CAN.iso3166alpha3)
            assertThat(stateOrProvince).isNull()
        }
    }

    @Test
    fun `replaces restrictions completely with mixed country and state restrictions`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.USA,
        )

        val constraints = listOf(
            GeoConstraint(country = Country.MEX.iso3166alpha3),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_BC),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_AB),
        )

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = constraints,
        )

        assertThat(result).hasSize(3)
        assertThat(result.map { it.country }).doesNotContain(Country.USA.iso3166alpha3)

        val mexicoConstraint = result.filter { it.country == Country.MEX.iso3166alpha3 }
        assertThat(mexicoConstraint).hasSize(1)
        assertThat(mexicoConstraint.single().stateOrProvince).isNull()

        val canadaConstraints = result.filter { it.country == Country.CAN.iso3166alpha3 }
        assertThat(canadaConstraints).hasSize(2)
        assertThat(canadaConstraints.map { it.stateOrProvince })
            .containsExactlyInAnyOrder(StateOrProvince.CAN_BC, StateOrProvince.CAN_AB)
    }

    @Test
    fun `allows updating same restrictions multiple times (idempotent)`() {
        val constraints = listOf(GeoConstraint(country = Country.CAN.iso3166alpha3))

        val result1 = productGeoRestrictionsService.updateGeoRestrictions(productToken, brandToken, constraints)
        assertThat(result1).hasSize(1)

        val result2 = productGeoRestrictionsService.updateGeoRestrictions(productToken, brandToken, constraints)
        assertThat(result2).hasSize(1)
        assertThat(result2.single().country).isEqualTo(Country.CAN.iso3166alpha3)
    }

    @Test
    fun `keeps existing restrictions without recreating them when adding new ones`() {
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_AB,
        )

        val initialIds = productGeoRestrictionTestHelper.getActiveRestrictionIds(productToken)
        val albertaInitialId = initialIds[Country.CAN to StateOrProvince.CAN_AB]
        assertThat(albertaInitialId).isNotNull()

        val constraints = listOf(
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_AB),
            GeoConstraint(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_QC),
        )
        val result = productGeoRestrictionsService.updateGeoRestrictions(productToken, brandToken, constraints)

        assertThat(result).hasSize(2)

        val updatedIds = productGeoRestrictionTestHelper.getActiveRestrictionIds(productToken)
        assertThat(updatedIds[Country.CAN to StateOrProvince.CAN_AB]).isEqualTo(albertaInitialId)
        assertThat(updatedIds[Country.CAN to StateOrProvince.CAN_QC]).isNotNull()
    }

    @Test
    fun `reactivates previously deactivated restriction instead of creating duplicate`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )
        val canadaInitialId = productGeoRestrictionTestHelper.getActiveRestrictionIds(productToken)[Country.CAN to null]
        assertThat(canadaInitialId).isNotNull()

        productGeoRestrictionsService.updateGeoRestrictions(productToken, brandToken, listOf())
        assertThat(productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)).isEmpty()

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken,
            brandToken,
            listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
        )

        assertThat(result).hasSize(1)
        val canadaFinalId = productGeoRestrictionTestHelper.getActiveRestrictionIds(productToken)[Country.CAN to null]
        assertThat(canadaFinalId).isEqualTo(canadaInitialId)
    }

    @Test
    fun `returns multiple country-level restrictions`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.MEX,
        )

        val result = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.country })
            .containsExactlyInAnyOrder(Country.CAN.iso3166alpha3, Country.MEX.iso3166alpha3)
        for (constraint in result) {
            assertThat(constraint.stateOrProvince).isNull()
            assertThat(constraint.countryGroup).isNull()
        }
    }

    @Test
    fun `returns multiple state-level restrictions`() {
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
        )
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_AB,
        )

        val result = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)

        assertThat(result).hasSize(2)
        for (constraint in result) {
            assertThat(constraint.country).isEqualTo(Country.CAN.iso3166alpha3)
            assertThat(constraint.stateOrProvince).isIn(StateOrProvince.CAN_BC, StateOrProvince.CAN_AB)
            assertThat(constraint.countryGroup).isNull()
        }
    }

    @Test
    fun `returns a mix of country-level and state-level restrictions`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.MEX,
        )
        productGeoRestrictionTestHelper.createStateRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_BC,
        )

        val result = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)

        assertThat(result).hasSize(2)

        val countryOnlyConstraints = result.filter { it.stateOrProvince == null }
        assertThat(countryOnlyConstraints).hasSize(1)
        assertThat(countryOnlyConstraints.single().country).isEqualTo(Country.MEX.iso3166alpha3)

        val stateConstraints = result.filter { it.stateOrProvince != null }
        assertThat(stateConstraints).hasSize(1)
        with(stateConstraints.single()) {
            assertThat(country).isEqualTo(Country.CAN.iso3166alpha3)
            assertThat(stateOrProvince).isEqualTo(StateOrProvince.CAN_BC)
        }
    }

    @Test
    fun `excludes inactive restrictions when reading active restrictions`() {
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
            isActive = true,
        )
        productGeoRestrictionTestHelper.createCountryRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.MEX,
            isActive = false,
        )

        val result = productGeoRestrictionsService.getActiveGeoRestrictionsForProduct(productToken)

        assertThat(result).containsExactly(GeoConstraint(country = Country.CAN.iso3166alpha3))
    }

    /**
     * The ownership guard deliberately includes deleted products. The browser endpoint resolves the
     * owning brand from `OwningBrandCache`, which matches on token alone, so excluding them here would
     * reject a portal call that succeeds today.
     */
    @Test
    fun `includes a soft-deleted product owned by the brand`() {
        transactor.callPrimary { session ->
            val product = catalogProductFetcher.findMutableByToken(session, productToken)
            product.delete()
            session.update(product)
        }

        val result = productGeoRestrictionsService.updateGeoRestrictions(
            productToken = productToken,
            brandToken = brandToken,
            geoRestrictions = listOf(GeoConstraint(country = Country.CAN.iso3166alpha3)),
        )

        assertThat(result).containsExactly(GeoConstraint(country = Country.CAN.iso3166alpha3))
    }

    @Test
    fun `throws notFound when product is not owned by brand`() {
        val otherBrandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            productGeoRestrictionsService.updateGeoRestrictions(
                productToken = productToken,
                brandToken = otherBrandToken,
                geoRestrictions = listOf(),
            )
        }.isNotFound()
    }

    @Test
    fun `throws IllegalArgumentException when invalid country code is provided`() {
        assertThatThrownBy {
            productGeoRestrictionsService.updateGeoRestrictions(
                productToken = productToken,
                brandToken = brandToken,
                geoRestrictions = listOf(GeoConstraint(country = null, stateOrProvince = StateOrProvince.CAN_BC)),
            )
        }.hasMessageContaining("Country code must be provided")
    }

    private fun seedBrandAndProduct(): SeededProduct {
        return replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites(SEED_WRITE_TICKET) {
            transactor.callPrimary { session ->
                val dbBrand = seedBrand(session)
                val newProductToken = Token.generate<PRODUCT>()
                val dbVariationMap = DbCatalogProductVariationMap(
                    productToken = newProductToken,
                    brandToken = dbBrand.token,
                )
                session.save(dbVariationMap)

                val dbProduct = DbCatalogProduct(
                    token = newProductToken,
                    brand = dbBrand,
                    name = "Test Product",
                    idempotenceToken = null,
                    dbProductVariationMap = dbVariationMap,
                )
                session.save(dbProduct)

                SeededProduct(productToken = newProductToken, brandToken = dbBrand.token)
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
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
    )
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
