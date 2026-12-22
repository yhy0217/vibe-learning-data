package com.faire.shipping.persistence

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.DatabaseSelector
import com.faire.persistence.DatabaseType
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val BRAND_EASY_POST_SHIPMENT_ID = "shp_brand_owned_easypost_id"
private const val UNKNOWN_EASY_POST_SHIPMENT_ID = "shp_unknown_easypost_id"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentOwnerRouterTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var shipmentOwnerRouter: ShipmentOwnerRouter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var databaseSelectorHolder: ActionScoped<DatabaseSelector>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `routeByShipmentOwners with unresolved owner routes via b_FAIRE sentinel`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session).token
        }

        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByShipmentOwners(listOf(shipmentToken))

            with(databaseSelectorHolder.get()) {
                assertThat(isSetExplicitly).isTrue()
                assertThat(databaseType).isEqualTo(DatabaseType.CRDB)
                assertThat(migrationConfig).isSameAs(MainShippingDbMigrationConfiguration)
            }
        }
    }

    @Test
    fun `routeByShipmentOwners with empty list is a no-op`() {
        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByShipmentOwners(listOf())
            assertThat(databaseSelectorHolder.get().isSetExplicitly).isFalse()
        }
    }

    @Test
    fun `routeByShipmentOwners rejects mixed resolved and ownerless shipments`() {
        val brandToken = shippingBrandSeeder.create()
        val (ownedToken, ownerlessToken) = transactor.callPrimary { session ->
            val owned = dbShipmentFactory.create(session = session, brandOwnerToken = brandToken)
            val ownerless = dbShipmentFactory.create(session = session)
            owned.token to ownerless.token
        }

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipmentOwnerRouter.routeByShipmentOwners(listOf(ownedToken, ownerlessToken))
            }.isBadRequest("Shipments must belong to a single owner to route, found 2")
            assertThat(databaseSelectorHolder.get().isSetExplicitly).isFalse()
        }
    }

    @Test
    fun `routeByShipmentOwners rejects shipments owned by a brand and a retailer`() {
        val brandShipment = createShipment(brandOwnerToken = brandToken)
        val retailerShipment = createShipment(retailerOwnerToken = retailerToken)

        actionScopedRequestInformationProvider.enteringActionScope {
            assertThatThrownBy {
                shipmentOwnerRouter.routeByShipmentOwners(listOf(brandShipment, retailerShipment))
            }.isBadRequest("Shipments must belong to a single owner to route, found 2")
            assertThat(databaseSelectorHolder.get().isSetExplicitly).isFalse()
        }
    }

    @Test
    fun `routeByShipmentOwners routes several shipments of one owner to that owner's database`() {
        val shipmentTokens = listOf(
            createShipment(brandOwnerToken = brandToken),
            createShipment(brandOwnerToken = brandToken),
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByShipmentOwners(shipmentTokens)

            assertThat(routedDatabase()).isEqualTo(DatabaseType.CRDB)
        }
    }

    @Test
    fun `routeByShipmentOwner routes a retailer-owned shipment by its retailer`() {
        val shipmentToken = createShipment(retailerOwnerToken = retailerToken)

        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByShipmentOwner(shipmentToken)

            assertThat(routedDatabase()).isEqualTo(DatabaseType.CRDB)
        }
    }

    @Test
    fun `forEachShipmentOwnerBucket routes unresolved items via b_FAIRE sentinel`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session).token
        }

        var ran = false
        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.forEachShipmentOwnerBucket(
                items = listOf(shipmentToken),
                shipmentTokenOf = { it },
            ) { bucket ->
                ran = true
                assertThat(bucket).containsExactly(shipmentToken)
                with(databaseSelectorHolder.get()) {
                    assertThat(isSetExplicitly).isTrue()
                    assertThat(databaseType).isEqualTo(DatabaseType.CRDB)
                }
            }
        }
        assertThat(ran).isTrue()
    }

    @Test
    fun `forEachShipmentOwnerBucket runs every owner in a single CRDB bucket`() {
        val otherBrandToken = Token.generate<BRAND>()
        val shipmentTokens = listOf(
            createShipment(brandOwnerToken = brandToken),
            createShipment(retailerOwnerToken = retailerToken),
            createShipment(brandOwnerToken = otherBrandToken),
            createShipment(brandOwnerToken = brandToken),
        )

        val buckets = mutableListOf<Pair<DatabaseType, List<Token<SHIPMENT>>>>()
        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.forEachShipmentOwnerBucket(
                items = shipmentTokens,
                shipmentTokenOf = { it },
            ) { bucket -> buckets += routedDatabase() to bucket }
        }

        assertThat(buckets).containsExactly(DatabaseType.CRDB to shipmentTokens)
    }

    @Test
    fun `mapEachShipmentOwnerBucket returns one CRDB result covering resolved and unresolved shipments`() {
        val brandShipment = createShipment(brandOwnerToken = brandToken)
        val ownerlessShipment = createShipment()
        val retailerShipment = createShipment(retailerOwnerToken = retailerToken)

        val results = actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.mapEachShipmentOwnerBucket(
                items = listOf(brandShipment, ownerlessShipment, retailerShipment),
                shipmentTokenOf = { it },
            ) { bucket -> routedDatabase() to bucket }
        }

        assertThat(results).singleElement().satisfies({ (database, bucket) ->
            assertThat(database).isEqualTo(DatabaseType.CRDB)
            assertThat(bucket).containsExactlyInAnyOrder(brandShipment, ownerlessShipment, retailerShipment)
        })
    }

    @Test
    fun `forEachEasyPostShipmentOwnerBucket runs known and unknown ids in a single CRDB bucket`() {
        createShipment(brandOwnerToken = brandToken, easyPostShipmentId = BRAND_EASY_POST_SHIPMENT_ID)

        val buckets = mutableListOf<Pair<DatabaseType, List<String>>>()
        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.forEachEasyPostShipmentOwnerBucket(
                easyPostShipmentIds = listOf(BRAND_EASY_POST_SHIPMENT_ID, UNKNOWN_EASY_POST_SHIPMENT_ID),
            ) { bucket -> buckets += routedDatabase() to bucket }
        }

        assertThat(buckets).singleElement().satisfies({ (database, bucket) ->
            assertThat(database).isEqualTo(DatabaseType.CRDB)
            assertThat(bucket).containsExactlyInAnyOrder(BRAND_EASY_POST_SHIPMENT_ID, UNKNOWN_EASY_POST_SHIPMENT_ID)
        })
    }

    @Test
    fun `routeByEasyPostShipmentOwner with unknown id routes via b_FAIRE sentinel`() {
        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByEasyPostShipmentOwner(UNKNOWN_EASY_POST_SHIPMENT_ID)

            with(databaseSelectorHolder.get()) {
                assertThat(isSetExplicitly).isTrue()
                assertThat(databaseType).isEqualTo(DatabaseType.CRDB)
                assertThat(migrationConfig).isSameAs(MainShippingDbMigrationConfiguration)
            }
        }
    }

    @Test
    fun `routeByEasyPostShipmentOwner routes a known id by its shipment's owner`() {
        createShipment(brandOwnerToken = brandToken, easyPostShipmentId = BRAND_EASY_POST_SHIPMENT_ID)

        actionScopedRequestInformationProvider.enteringActionScope {
            shipmentOwnerRouter.routeByEasyPostShipmentOwner(BRAND_EASY_POST_SHIPMENT_ID)

            assertThat(routedDatabase()).isEqualTo(DatabaseType.CRDB)
        }
    }

    private fun createShipment(
        brandOwnerToken: Token<BRAND>? = null,
        retailerOwnerToken: Token<RETAILER>? = null,
        easyPostShipmentId: String? = null,
    ): Token<SHIPMENT> = transactor.callPrimary { session ->
        dbShipmentFactory.create(
            session = session,
            brandOwnerToken = brandOwnerToken,
            retailerOwnerToken = retailerOwnerToken,
            easyPostShipmentId = easyPostShipmentId,
        ).token
    }

    private fun routedDatabase(): DatabaseType {
        val databaseSelector = databaseSelectorHolder.get()
        assertThat(databaseSelector.isSetExplicitly).isTrue()
        assertThat(databaseSelector.migrationConfig).isSameAs(MainShippingDbMigrationConfiguration)
        return databaseSelector.databaseType
    }
}
