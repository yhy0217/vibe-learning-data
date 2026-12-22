package com.faire.shipping.shipments.actions

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentState
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentTrackingDataUpdate
import com.faire.shipping.proto.UpdateShipmentTrackingRpcRequest
import com.faire.shipping.proto.UpdateShipmentTrackingRpcResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class UpdateShipmentTrackingRPCActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var action: UpdateShipmentTrackingRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
    }

    @Test
    fun `updates tracking code and provider`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "OLD_TRACKING",
                provider = ShipmentCarrier.USPS,
            )
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        val response = updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(
                        token = shipmentToken.id,
                        trackingCode = "NEW_TRACKING",
                        provider = "FEDEX",
                    ),
                ),
            ),
        )

        assertThat(response.shipmentEvents.single().token).isEqualTo(shipmentToken.id)

        val replicatedEvent = gson.fromJson<ShipmentEvent>(response.shipmentEvents.single().eventJson!!)
        assertThat(replicatedEvent.token).isEqualTo(shipmentToken)
        assertThat(replicatedEvent.trackingCode).isEqualTo("NEWTRACKING")
        assertThat(replicatedEvent.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(replicatedEvent.performCerReplication).isFalse()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCode).isEqualTo("NEWTRACKING")
            assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.FEDEX)
            assertThat(dbShipment.brandProvidedShippingProviderName).isNull()
            assertThat(replicatedEvent.version).isEqualTo(dbShipment.version)
        }
    }

    @Test
    fun `updates user provided shipping provider name`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "TRACK123",
                provider = ShipmentCarrier.UPS,
            )
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        val response = updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(
                        token = shipmentToken.id,
                        userProvidedShippingProviderName = "My Custom Carrier",
                    ),
                ),
            ),
        )

        assertThat(response.shipmentEvents).hasSize(1)

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.provider).isNull()
            assertThat(dbShipment.brandProvidedShippingProviderName).isEqualTo("My Custom Carrier")
        }
    }

    @Test
    fun `resolves a user provided carrier name to the provider when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, true)

        val pallet = updateWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER")

        assertThat(pallet.provider).isEqualTo(ShipmentCarrier.AAA_COOPER)
        assertThat(pallet.brandProvidedName).isEqualTo("AAACOOPER")
    }

    private data class StoredCarrier(val provider: ShipmentCarrier?, val brandProvidedName: String?)

    private fun updateWithTypedName(shipmentType: Shipment.ShipmentType, name: String): StoredCarrier {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "TRACK123",
                provider = ShipmentCarrier.UPS,
                shipmentType = shipmentType,
            )
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(token = shipmentToken.id, userProvidedShippingProviderName = name),
                ),
            ),
        )

        return transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            StoredCarrier(dbShipment.provider, dbShipment.brandProvidedShippingProviderName)
        }
    }

    @Test
    fun `throws when shipment not found`() {
        val fakeToken = Token.generate<SHIPMENT>()

        assertThatThrownBy {
            updateShipmentTracking(
                UpdateShipmentTrackingRpcRequest(
                    shipments = listOf(
                        ShipmentTrackingDataUpdate(
                            token = fakeToken.id,
                            trackingCode = "TRACK",
                        ),
                    ),
                ),
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `throws when shipment is already delivered`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session, trackingCode = "TRACK123")
            dbShipment.setOwningEntity(brandToken)
            dbShipment.deliveredAt = clock.currentDateTime()
            session.update(dbShipment)
            dbShipment.token
        }

        assertThatThrownBy {
            updateShipmentTracking(
                UpdateShipmentTrackingRpcRequest(
                    shipments = listOf(
                        ShipmentTrackingDataUpdate(
                            token = shipmentToken.id,
                            trackingCode = "NEW_TRACK",
                        ),
                    ),
                ),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("already been delivered")
    }

    @Test
    fun `throws when both provider and userProvidedShippingProviderName are set`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session)
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        assertThatThrownBy {
            updateShipmentTracking(
                UpdateShipmentTrackingRpcRequest(
                    shipments = listOf(
                        ShipmentTrackingDataUpdate(
                            token = shipmentToken.id,
                            provider = "UPS",
                            userProvidedShippingProviderName = "Custom Carrier",
                        ),
                    ),
                ),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("cannot have both")
    }

    @Test
    fun `throws when shipment token is missing`() {
        assertThatThrownBy {
            updateShipmentTracking(
                UpdateShipmentTrackingRpcRequest(
                    shipments = listOf(
                        ShipmentTrackingDataUpdate(trackingCode = "TRACK"),
                    ),
                ),
            )
        }.isInstanceOf(ApiException::class.java)
    }

    @Test
    fun `updates multiple shipments`() {
        val (token1, token2) = transactor.callPrimary { session ->
            val dbShipment1 = dbShipmentFactory.create(session = session, trackingCode = "OLD1")
            dbShipment1.setOwningEntity(brandToken)
            session.update(dbShipment1)
            val dbShipment2 = dbShipmentFactory.create(session = session, trackingCode = "OLD2")
            dbShipment2.setOwningEntity(brandToken)
            session.update(dbShipment2)
            Pair(dbShipment1.token, dbShipment2.token)
        }

        val response = updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(
                        token = token1.id,
                        trackingCode = "NEW1",
                        provider = "FEDEX",
                    ),
                    ShipmentTrackingDataUpdate(
                        token = token2.id,
                        trackingCode = "NEW2",
                        provider = "UPS",
                    ),
                ),
            ),
        )

        assertThat(response.shipmentEvents).hasSize(2)

        transactor.callPrimaryReadOnly { session ->
            val dbShipment1 = ShippingShipmentQueries.findByToken(session, token1)
            assertThat(dbShipment1.trackingCode).isEqualTo("NEW1")
            assertThat(dbShipment1.provider).isEqualTo(ShipmentCarrier.FEDEX)

            val dbShipment2 = ShippingShipmentQueries.findByToken(session, token2)
            assertThat(dbShipment2.trackingCode).isEqualTo("NEW2")
            assertThat(dbShipment2.provider).isEqualTo(ShipmentCarrier.UPS)
        }
    }

    @Test
    fun `returns event data with state information`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session, trackingCode = "OLD_CODE")
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        val response = updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(
                        token = shipmentToken.id,
                        trackingCode = "NEW_CODE",
                    ),
                ),
            ),
        )

        val event = response.shipmentEvents.single()
        assertThat(event.token).isEqualTo(shipmentToken.id)
        assertThat(event.state).isEqualTo(ShipmentState.State.NEW)
        assertThat(event.inTransitAt).isNull()
        assertThat(event.deliveredAt).isNull()
    }

    @Test
    fun `does not publish job when tracking code is unchanged`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "SAME_CODE",
                provider = ShipmentCarrier.UPS,
            )
            dbShipment.setOwningEntity(brandToken)
            session.update(dbShipment)
            dbShipment.token
        }

        val response = updateShipmentTracking(
            UpdateShipmentTrackingRpcRequest(
                shipments = listOf(
                    ShipmentTrackingDataUpdate(
                        token = shipmentToken.id,
                        trackingCode = "SAME_CODE",
                        provider = "FEDEX",
                    ),
                ),
            ),
        )

        assertThat(response.shipmentEvents).hasSize(1)

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.provider).isEqualTo(ShipmentCarrier.FEDEX)
        }
    }

    private fun updateShipmentTracking(
        request: UpdateShipmentTrackingRpcRequest,
    ): UpdateShipmentTrackingRpcResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.UpdateShipmentTrackingBackendRequest(request)
        }
}
