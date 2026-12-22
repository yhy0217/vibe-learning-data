package com.faire.shipping.pickups.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.ShipmentState
import com.faire.proto.shipping.ScheduledPickupShipment.PickupState
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipments.backend_views.MonolithReplicatedShipmentQueries
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.pickups.actions.CreatePickupRPCAction
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.vendor.ups.api.FakeUpsServiceApi
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CancelPickupsForCancelledShipmentsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var createPickupRPCAction: CreatePickupRPCAction

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var dbScheduledPickupShipmentFactory: DbScheduledPickupShipment.Factory

    @Inject
    private lateinit var upsServiceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = shippingBrandSeeder.create()
        shippingUserSessionTestFixture.setUpBrandUserSession(brandToken)
        upsServiceApis.values.filterIsInstance<FakeUpsServiceApi>().forEach { it.reset() }
    }

    @Test
    fun `cancels the scheduled pickup of the cancelled shipments with the carrier`() {
        val (brandOrderToken, shipmentToken) = createBrandOrderWithShipment()
        val pickupInfo = createPickup(brandOrderToken, listOf(shipmentToken))

        cancelPickups(brandOrderToken, listOf(shipmentToken))

        assertPickupState(pickupInfo.scheduledPickupToken!!, PickupState.CANCELLED)
        assertThat(cancelledVendorPickupIds()).containsExactly(pickupInfo.vendorPickupId)
    }

    @Test
    fun `cancels the scheduled pickup even when the carrier refuses to cancel it`() {
        val (brandOrderToken, shipmentToken) = createBrandOrderWithShipment()
        val pickupInfo = createPickup(
            brandOrderToken = brandOrderToken,
            shipmentTokens = listOf(shipmentToken),
            earliestPickupAt = clock.currentDateTime().plusHours(2),
        )

        cancelPickups(brandOrderToken, listOf(shipmentToken))

        assertPickupState(pickupInfo.scheduledPickupToken!!, PickupState.CANCELLED)
        assertThat(cancelledVendorPickupIds()).isEmpty()
    }

    @Test
    fun `cancels the whole pickup when only some of its shipments are cancelled`() {
        val (brandOrderToken, shipmentToken) = createBrandOrderWithShipment()
        val otherShipmentToken = createShipment()
        val pickupInfo = createPickup(brandOrderToken, listOf(shipmentToken, otherShipmentToken))

        cancelPickups(brandOrderToken, listOf(shipmentToken))

        assertPickupState(pickupInfo.scheduledPickupToken!!, PickupState.CANCELLED)
        assertThat(cancelledVendorPickupIds()).containsExactly(pickupInfo.vendorPickupId)
    }

    @Test
    fun `cancels the pickup associations even when a shipment has more than one scheduled pickup`() {
        val (brandOrderToken, shipmentToken) = createBrandOrderWithShipment()
        val pickupInfo = createPickup(brandOrderToken, listOf(shipmentToken))
        val otherPickupInfo = createPickup(brandOrderTokenOf(brandToken), listOf(createShipment()))
        transactor.callPrimary { session ->
            dbScheduledPickupShipmentFactory.create(
                session = session,
                dbScheduledPickup = ScheduledPickupQueries.findByToken(session, otherPickupInfo.scheduledPickupToken!!),
                dbShipment = MonolithReplicatedShipmentQueries.findByToken(session, shipmentToken),
            )
        }

        cancelPickups(brandOrderToken, listOf(shipmentToken))

        assertPickupState(pickupInfo.scheduledPickupToken!!, PickupState.CANCELLED)
        assertPickupState(otherPickupInfo.scheduledPickupToken!!, PickupState.CANCELLED)
    }

    @Test
    fun `leaves a pickup that belongs to another brand alone`() {
        val (_, shipmentToken) = createBrandOrderWithShipment()
        val pickupInfo = createPickup(brandOrderToken = brandOrderTokenOf(brandToken), shipmentTokens = listOf(shipmentToken))
        val otherBrandOrderToken = brandOrderTokenOf(shippingBrandSeeder.create())

        cancelPickups(otherBrandOrderToken, listOf(shipmentToken))

        assertPickupState(pickupInfo.scheduledPickupToken!!, PickupState.SCHEDULED)
        assertThat(cancelledVendorPickupIds()).isEmpty()
    }

    private fun cancelPickups(brandOrderToken: Token<BRAND_ORDER>, shipmentTokens: List<Token<SHIPMENT>>) {
        jobPublisher.publish(
            CancelPickupsForCancelledShipmentsJob(
                brandOrderToken = brandOrderToken,
                shipmentTokens = shipmentTokens,
            ),
        )
        jobPublisher.processJobsOfType(CancelPickupsForCancelledShipmentsJob::class.java)
    }

    private fun createBrandOrderWithShipment(): Pair<Token<BRAND_ORDER>, Token<SHIPMENT>> {
        return brandOrderTokenOf(brandToken) to createShipment()
    }

    private fun brandOrderTokenOf(brandToken: Token<BRAND>): Token<BRAND_ORDER> {
        return shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = brandToken,
        )
    }

    private fun createShipment(): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session)
            dbShipment.setOwningEntity(brandToken)
            dbShipment.state = ShipmentState.State.NEW
            session.update(dbShipment)

            dbShipment.token
        }
    }

    private fun createPickup(
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentTokens: List<Token<SHIPMENT>>,
        earliestPickupAt: DateTime = clock.currentDateTime().plusDays(1),
    ): ShipmentPickupInfo {
        val addressToken = shippingAddressSeeder.create()
        val pickupAddress = PICKUP_ADDRESS.copy(token = addressToken.id)

        val request = CreatePickupRpcRequest(
            brandOrderToken = brandOrderToken.id,
            brandToken = brandToken.id,
            shipmentTokens = shipmentTokens.map { it.id },
            pickupAddress = pickupAddress,
            pickupCarrier = ShipmentPickupCarrier.UPS,
            pickupLocation = ShipmentPickupLocation(pickupAddress = pickupAddress, isResidence = false),
            pickupWindow = ShipmentPickupWindow(
                earliestPickupAtTime = earliestPickupAt.millis,
                latestPickupAtTime = earliestPickupAt.plusHours(2).millis,
                timezone = "America/Los_Angeles",
            ),
            pickupItems = PICKUP_ITEMS,
            pickupCustomerInfo = ShipmentPickupCustomerInfo(
                companyName = "Pickup Proxy",
                contactName = "Pickup Manager",
                phone = Phone(number = "6785851399"),
            ),
            brandCurrency = "USD",
        )
        val response = actionScopedRequestInformationProvider.enteringActionScope {
            createPickupRPCAction.CreatePickup(request)
        }

        return response.pickupInfo!!
    }

    private fun assertPickupState(scheduledPickupToken: String, expectedState: PickupState) {
        transactor.callPrimaryReadOnly { session ->
            val dbScheduledPickup = ScheduledPickupQueries.findByToken(session, scheduledPickupToken)
            assertThat(dbScheduledPickup.state).isEqualTo(expectedState)
            assertThat(dbScheduledPickup.scheduledPickupShipments).allMatch { it.state == expectedState }
        }
    }

    private fun cancelledVendorPickupIds(): List<String> {
        return upsServiceApis.values
            .filterIsInstance<FakeUpsServiceApi>()
            .mapNotNull { it.lastCancelPickupReferenceNumber }
    }
}

private val PICKUP_ADDRESS = Address(
    name = "Test Sender",
    address1 = "123 Test St",
    city = "San Francisco",
    state = "CA",
    postalCode = "94105",
    country = "USA",
)

private val PICKUP_ITEMS = listOf(
    ShipmentPickupItem(
        quantity = "4",
        destinationCountryCode = "US",
        weight = "5.5",
        unitOfMeasurement = "LBS",
        dimensions = Dimensions(length = 3.3f, width = 3.2f, height = 7f),
    ),
)
