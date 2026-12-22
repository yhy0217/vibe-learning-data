package com.faire.catalogs.inventory

import com.faire.address.Country
import com.faire.api.NotFoundException
import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.endpoint.InternalFindOrCreateFaireInventoryLocationAction
import com.faire.catalogs.inventory.events.CatalogsBrandShippingOriginEventConsumer
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOrigin
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.catalogs.test.inventory.InventoryUnitEntitiesTestModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private val EVENT_CREATED_AT = DateTime("2026-01-15")

@MiskTest(startService = false)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class InternalFindOrCreateFaireInventoryLocationActionTest {
    @MiskTestModule
    private val module = internalFindOrCreateFaireInventoryLocationActionTestModule()

    @Inject
    private lateinit var action: InternalFindOrCreateFaireInventoryLocationAction

    @Inject
    private lateinit var brandReferenceFetcher: FakeBrandReferenceFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var consumer: CatalogsBrandShippingOriginEventConsumer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `creates the FAIRE-managed location on the live FAIRE default origin`() {
        val brandToken = Token.generate<BRAND>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        consumer.consumeBatch(listOf(faireShippingOriginEvent(brandToken, faireOriginToken)))

        val response = findOrCreate(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
            assertThat(dbFaireLocation).isNotNull()
            with(dbFaireLocation!!) {
                assertThat(token.id).isEqualTo(response.inventoryLocationToken)
                assertThat(brandShippingOriginToken).isEqualTo(faireOriginToken)
                assertThat(displayName).isEqualTo("Faire")
            }
        }
    }

    @Test
    fun `returns the existing FAIRE-managed location without creating another`() {
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(faireShippingOriginEvent(brandToken, Token.generate())))
        val firstResponse = findOrCreate(brandToken)

        val secondResponse = findOrCreate(brandToken)

        assertThat(secondResponse.inventoryLocationToken).isEqualTo(firstResponse.inventoryLocationToken)
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                InventoryLocationQueries.findByBrandTokenAndManagedBy(
                    session = session,
                    brandToken = brandToken,
                    managedBy = InventoryLocationManagedBy.FAIRE,
                ),
            ).hasSize(1)
        }
    }

    @Test
    fun `returns no location when the brand has no live FAIRE default origin`() {
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session -> inventoryLocationService.findOrCreate(session, brandToken) }

        val response = findOrCreate(brandToken)

        assertThat(response.inventoryLocationToken).isNull()
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                InventoryLocationQueries.findByBrandTokenAndManagedBy(
                    session = session,
                    brandToken = brandToken,
                    managedBy = InventoryLocationManagedBy.FAIRE,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `returns no location when multi-location inventory is off for the brand`() {
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(listOf(faireShippingOriginEvent(brandToken, Token.generate())))
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)

        val response = findOrCreate(brandToken)

        assertThat(response.inventoryLocationToken).isNull()
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                InventoryLocationQueries.findByBrandTokenAndManagedBy(
                    session = session,
                    brandToken = brandToken,
                    managedBy = InventoryLocationManagedBy.FAIRE,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `rejects a brand catalogs does not have yet`() {
        val brandToken = Token.generate<BRAND>()
        brandReferenceFetcher.brandExists = false

        assertThatThrownBy { findOrCreate(brandToken) }.isInstanceOf(NotFoundException::class.java)
    }

    private fun findOrCreate(brandToken: Token<BRAND>) = action.InternalFindOrCreateFaireInventoryLocation(
        InternalFindOrCreateFaireInventoryLocationRequest(brandToken = brandToken.id),
    )
}

private fun faireShippingOriginEvent(
    brandToken: Token<BRAND>,
    token: Token<BRAND_SHIPPING_ORIGIN>,
): BrandShippingOriginEvent {
    return BrandShippingOriginEvent(
        token = token,
        version = 1L,
        brandToken = brandToken,
        isDefault = true,
        managedByEnum = ShippingOriginManagedBy.FAIRE,
        shipFromCountry = Country.USA,
        deletedAt = null,
        createdAt = EVENT_CREATED_AT,
    )
}

private fun internalFindOrCreateFaireInventoryLocationActionTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(InventoryQuantityAdaptersModule)
            install(SyncInventoryLocationsToDefaultShippingOriginJobModule)
            install(InventoryUnitEntitiesTestModule)
            install(EntitiesModule(DbCatalogsBrandShippingOrigin::class))
            bind<BrandReferenceFetcher>().to<FakeBrandReferenceFetcher>()
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
