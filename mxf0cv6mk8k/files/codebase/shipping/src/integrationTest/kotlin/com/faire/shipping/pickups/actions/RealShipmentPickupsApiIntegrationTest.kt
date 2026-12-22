package com.faire.shipping.pickups.actions

import com.faire.address.AddressFixtures.NETHERLANDS_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.Country
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.http.OkHttpClientModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.proto.CancelPickupRpcRequest
import com.faire.shipping.proto.CancelPickupRpcResponse
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.CreatePickupRpcResponse
import com.faire.shipping.proto.GetPickupRateRpcRequest
import com.faire.shipping.proto.GetPickupRateRpcResponse
import com.faire.shipping.proto.GetUpcomingPickupRpcRequest
import com.faire.shipping.proto.GetUpcomingPickupRpcResponse
import com.faire.vendor.dhl.ShippingDhlModule
import com.faire.vendor.ups.ShippingUpsModule
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * This is an integration test that uses the real DHL pickups API
 * In order to run it, set the following config vars in BackendConfigKey.kt:
 *   DHL_API_URL("https://express.api.dhl.com/mydhlapi/"),
 *   DHL_USERNAME(""),
 *   DHL_PASSWORD(""),
 *   DHL_ACCOUNT_NUMBER_NLD(""),
 * The credentials and access license number key can be found in 1Password
 *
 * This test is intended to represent a set of test cases that should be covered if any
 * DHL configurations change.
 *
 * THESE TESTS MAKES REAL REQUESTS - USE WITH CAUTION
 *
 * This test also uses the UPS Pickups sandbox environment
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@Disabled("This test calls an external sandbox environment: the UPS Pickups API and the DHL Pickups API")
internal class RealShipmentPickupsApiIntegrationTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(OkHttpClientModule)
                install(ShippingUpsModule)
                install(ShippingDhlModule)
            }
        },
    ) {}

    @Inject
    private lateinit var getPickupRateRPCAction: GetPickupRateRPCAction

    @Inject
    private lateinit var createPickupRPCAction: CreatePickupRPCAction

    @Inject
    private lateinit var cancelPickupRPCAction: CancelPickupRPCAction

    @Inject
    private lateinit var getUpcomingPickupRPCAction: GetUpcomingPickupRPCAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var dbShippingShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shippingUserSessionTestFixture: ShippingUserSessionTestFixture

    private lateinit var gbrBrand: PickupBrand
    private lateinit var nldBrand: PickupBrand
    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setup() {
        gbrBrand = createPickupBrand(
            name = "Fire walk with me",
            contactName = "Dale Cooper",
            address = UK_ADDRESS,
            country = Country.GBR,
            currency = CurrencyUnit.GBP,
            customsValue = null,
        )
        nldBrand = createPickupBrand(
            name = "DHL tester",
            contactName = "Ashton Martin",
            address = NETHERLANDS_ADDRESS,
            country = Country.NLD,
            currency = CurrencyUnit.EUR,
            customsValue = FaireMoney(amountCents = 30_00L, currency = CurrencyUnit.EUR.code),
        )
        retailerToken = shippingRetailerSeeder.create(country = Country.GBR)
    }

    @Test
    fun `get pickup rate, create pickup, and cancel pickup work as expected for UPS`() {
        val pickupCarrier = ShipmentPickupCarrier.UPS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = gbrBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestLocalPickupAtTime = DateTime(2022, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestLocalPickupAtTime = DateTime(2022, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder = createBrandOrderAndShipment(gbrBrand)

        // Get pickup rate
        val getPickupRateResponse = getPickupRate(gbrBrand, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(getPickupRateResponse.pickupRate?.pickupCost?.amountCents).isNotZero()

        // Create pickup
        val createPickupResponse = createPickup(gbrBrand, brandOrder, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse.pickupInfo?.vendorPickupId).isNotNull()

        // Cancel pickup
        val cancelPickupResponse = cancelPickup(gbrBrand, brandOrder, createPickupResponse)

        // Then
        assertThat(cancelPickupResponse.isSuccess).isTrue()
    }

    @Test
    fun `get pickup rate, create pickup, and cancel pickup work as expected for DHL`() {
        val pickupCarrier = ShipmentPickupCarrier.DHLEXPRESS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = nldBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder = createBrandOrderAndShipment(nldBrand)

        // Get pickup rate
        val getPickupRateResponse = getPickupRate(nldBrand, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(getPickupRateResponse.pickupRate?.pickupCost?.amountCents).isEqualTo(0)

        // Create pickup
        val createPickupResponse = createPickup(nldBrand, brandOrder, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse.pickupInfo?.vendorPickupId).isNotNull()

        // Cancel pickup
        val cancelPickupResponse = cancelPickup(nldBrand, brandOrder, createPickupResponse)

        // Then
        assertThat(cancelPickupResponse.isSuccess).isTrue()
    }

    @Test
    fun `get pickup rate, create pickup, and cancel pickup work for DHL when weight has more than 3 decimals`() {
        val pickupCarrier = ShipmentPickupCarrier.DHLEXPRESS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = nldBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder = createBrandOrderAndShipment(nldBrand, weight = "123.123456")

        // Get pickup rate
        val getPickupRateResponse = getPickupRate(nldBrand, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(getPickupRateResponse.pickupRate?.pickupCost?.amountCents).isEqualTo(0)

        // Create pickup
        val createPickupResponse = createPickup(nldBrand, brandOrder, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse.pickupInfo?.vendorPickupId).isNotNull()

        // Cancel pickup
        val cancelPickupResponse = cancelPickup(nldBrand, brandOrder, createPickupResponse)

        // Then
        assertThat(cancelPickupResponse.isSuccess).isTrue()
    }

    @Test
    fun `get pickup rate, create pickup, and cancel pickup work as expected for DHL when weight is in different unit`() {
        val pickupCarrier = ShipmentPickupCarrier.DHLEXPRESS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = nldBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder = createBrandOrderAndShipment(
            brand = nldBrand,
            unitOfMeasurement = "metric",
        )

        // Get pickup rate
        val getPickupRateResponse = getPickupRate(nldBrand, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(getPickupRateResponse.pickupRate?.pickupCost?.amountCents).isEqualTo(0)

        // Create pickup
        val createPickupResponse = createPickup(nldBrand, brandOrder, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse.pickupInfo?.vendorPickupId).isNotNull()

        // Cancel pickup
        val cancelPickupResponse = cancelPickup(nldBrand, brandOrder, createPickupResponse)

        // Then
        assertThat(cancelPickupResponse.isSuccess).isTrue()
    }

    @Test
    fun `creating and cancelling separate pickups works as expected for UPS`() {
        val pickupCarrier = ShipmentPickupCarrier.UPS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = gbrBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestLocalPickupAtTime = DateTime(2022, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestLocalPickupAtTime = DateTime(2022, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder1 = createBrandOrderAndShipment(gbrBrand)

        // Create first pickup
        val createPickupResponse1 = createPickup(gbrBrand, brandOrder1, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse1.pickupInfo?.vendorPickupId).isNotNull()

        // Add second pickup to first pickup
        val brandOrder2 = createBrandOrderAndShipment(gbrBrand)

        // Create first pickup
        val createPickupResponse2 = createPickup(gbrBrand, brandOrder2, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse2.pickupInfo?.vendorPickupId).isNotNull()
        assertThat(createPickupResponse2.pickupInfo?.vendorPickupId)
            .isNotEqualTo(createPickupResponse1.pickupInfo?.vendorPickupId)

        // Cancel first pickup
        val cancelPickupResponse1 = cancelPickup(gbrBrand, brandOrder1, createPickupResponse1)

        // Then
        assertThat(cancelPickupResponse1.isSuccess).isTrue()

        // There should still be a pickup scheduled
        val upcomingPickupResponse = getUpcomingPickup(gbrBrand, pickupCarrier)

        assertThat(upcomingPickupResponse.shipmentPickupInfo?.pickupLocation).isNotNull()
        assertThat(upcomingPickupResponse.shipmentPickupInfo?.pickupWindow).isNotNull()

        // Cancel second pickup
        val cancelPickupResponse2 = cancelPickup(gbrBrand, brandOrder2, createPickupResponse2)

        // Then
        assertThat(cancelPickupResponse2.isSuccess).isTrue()
    }

    @Test
    fun `creating and cancelling separate pickups works as expected for DHL`() {
        val pickupCarrier = ShipmentPickupCarrier.DHLEXPRESS
        val pickupLocation = ShipmentPickupLocation(
            pickupAddress = nldBrand.pickupAddress,
            pickupPoint = ShipmentPickupLocation.PickupPoint.SIDE_DOOR,
        )
        val pickupWindow = ShipmentPickupWindow(
            earliestPickupAtTime = DateTime(2023, 6, 6, 9, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            latestPickupAtTime = DateTime(2023, 6, 6, 16, 0, 0, DateTimes.BRITISH_TIMEZONE).millis,
            timezone = "Europe/London",
        )

        val brandOrder1 = createBrandOrderAndShipment(nldBrand)

        // Create first pickup
        val createPickupResponse1 = createPickup(nldBrand, brandOrder1, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse1.pickupInfo?.vendorPickupId).isNotNull()

        // Add second pickup to first pickup
        val brandOrder2 = createBrandOrderAndShipment(nldBrand)

        // Create first pickup
        val createPickupResponse2 = createPickup(nldBrand, brandOrder2, pickupCarrier, pickupLocation, pickupWindow)

        // Then
        assertThat(createPickupResponse2.pickupInfo?.vendorPickupId).isNotNull()
        assertThat(createPickupResponse2.pickupInfo?.vendorPickupId)
            .isNotEqualTo(createPickupResponse1.pickupInfo?.vendorPickupId)

        // Cancel first pickup
        val cancelPickupResponse1 = cancelPickup(nldBrand, brandOrder1, createPickupResponse1)

        // Then
        assertThat(cancelPickupResponse1.isSuccess).isTrue()

        // There should still be a pickup scheduled
        val upcomingPickupResponse = getUpcomingPickup(nldBrand, pickupCarrier)

        assertThat(upcomingPickupResponse.shipmentPickupInfo?.pickupLocation).isNotNull()
        assertThat(upcomingPickupResponse.shipmentPickupInfo?.pickupWindow).isNotNull()

        // Cancel second pickup
        val cancelPickupResponse2 = cancelPickup(nldBrand, brandOrder2, createPickupResponse2)

        // Then
        assertThat(cancelPickupResponse2.isSuccess).isTrue()
    }

    private fun getPickupRate(
        brand: PickupBrand,
        pickupCarrier: ShipmentPickupCarrier,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow,
    ): GetPickupRateRpcResponse {
        shippingUserSessionTestFixture.setUpBrandUserSession(brand.token)
        return getPickupRateRPCAction.GetPickupRate(
            GetPickupRateRpcRequest(
                brandToken = brand.token.id,
                pickupAddress = brand.pickupAddress,
                pickupCarrier = pickupCarrier,
                pickupCarrierService = null,
                pickupLocation = pickupLocation,
                pickupWindow = pickupWindow,
                brandCurrency = brand.currency.code,
            ),
        )
    }

    private fun createPickup(
        brand: PickupBrand,
        brandOrder: PickupBrandOrder,
        pickupCarrier: ShipmentPickupCarrier,
        pickupLocation: ShipmentPickupLocation,
        pickupWindow: ShipmentPickupWindow,
    ): CreatePickupRpcResponse {
        shippingUserSessionTestFixture.setUpBrandUserSession(brand.token)
        return createPickupRPCAction.CreatePickup(
            CreatePickupRpcRequest(
                brandOrderToken = brandOrder.brandOrderToken.id,
                brandToken = brand.token.id,
                shipmentTokens = listOf(brandOrder.shipmentToken.id),
                pickupAddress = brand.pickupAddress,
                pickupCarrier = pickupCarrier,
                pickupLocation = pickupLocation,
                pickupWindow = pickupWindow,
                pickupItems = brandOrder.pickupItems,
                pickupCustomerInfo = brand.customerInfo,
                customsValue = brand.customsValue,
                brandCurrency = brand.currency.code,
            ),
        )
    }

    private fun cancelPickup(
        brand: PickupBrand,
        brandOrder: PickupBrandOrder,
        createPickupResponse: CreatePickupRpcResponse,
    ): CancelPickupRpcResponse {
        shippingUserSessionTestFixture.setUpBrandUserSession(brand.token)
        return cancelPickupRPCAction.CancelPickup(
            CancelPickupRpcRequest(
                brandOrderToken = brandOrder.brandOrderToken.id,
                brandToken = brand.token.id,
                shipmentTokens = listOf(brandOrder.shipmentToken.id),
                scheduledPickupToken = createPickupResponse.pickupInfo!!.scheduledPickupToken,
                shouldCancelEntirePickup = true,
            ),
        )
    }

    private fun getUpcomingPickup(
        brand: PickupBrand,
        pickupCarrier: ShipmentPickupCarrier,
    ): GetUpcomingPickupRpcResponse {
        shippingUserSessionTestFixture.setUpBrandUserSession(brand.token)
        return getUpcomingPickupRPCAction.GetUpcomingPickup(
            GetUpcomingPickupRpcRequest(
                brandToken = brand.token.id,
                addressToken = brand.pickupAddress.token,
                pickupCarrier = pickupCarrier,
                pickupCarrierService = null,
            ),
        )
    }

    private fun createBrandOrderAndShipment(
        brand: PickupBrand,
        weight: String = "122.0",
        unitOfMeasurement: String = "imperial",
    ): PickupBrandOrder {
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = retailerToken,
            brandToken = brand.token,
        )
        val shipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(
                session = session,
                dbBrandCurrency = brand.currency,
                brandOwnerToken = brand.token,
            ).token
        }
        return PickupBrandOrder(
            brandOrderToken = brandOrderToken,
            shipmentToken = shipmentToken,
            pickupItems = listOf(
                ShipmentPickupItem(
                    quantity = "3",
                    destinationCountryCode = Country.GBR.iso3166alpha2.name,
                    weight = weight,
                    unitOfMeasurement = unitOfMeasurement,
                    dimensions = Dimensions(length = 12f, width = 12f, height = 12f),
                ),
            ),
        )
    }

    private fun createPickupBrand(
        name: String,
        contactName: String,
        address: Address,
        country: Country,
        currency: CurrencyUnit,
        customsValue: FaireMoney?,
    ): PickupBrand {
        val addressToken = shippingAddressSeeder.create(
            address1 = address.address1!!,
            city = address.city!!,
            postalCode = address.postalCode!!,
            country = country,
        )
        return PickupBrand(
            token = shippingBrandSeeder.create(),
            pickupAddress = address.copy(token = addressToken.id),
            currency = currency,
            customsValue = customsValue,
            customerInfo = ShipmentPickupCustomerInfo(
                companyName = name,
                contactName = contactName,
                email = "testemail@faire.com",
                phone = Phone(
                    number = "9999999999",
                ),
            ),
        )
    }

    private class PickupBrand(
        val token: Token<BRAND>,
        val pickupAddress: Address,
        val currency: CurrencyUnit,
        val customsValue: FaireMoney?,
        val customerInfo: ShipmentPickupCustomerInfo,
    )

    private class PickupBrandOrder(
        val brandOrderToken: Token<BRAND_ORDER>,
        val shipmentToken: Token<SHIPMENT>,
        val pickupItems: List<ShipmentPickupItem>,
    )
}
