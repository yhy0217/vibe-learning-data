package com.faire.shipments.pickups

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SCHEDULED_PICKUP
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.protos.streetAddress
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.shipping.api.Dimensions
import com.faire.proto.shipping.api.Phone
import com.faire.proto.shipping.api.ShipmentPickupCarrier
import com.faire.proto.shipping.api.ShipmentPickupCustomerInfo
import com.faire.proto.shipping.api.ShipmentPickupInfo
import com.faire.proto.shipping.api.ShipmentPickupItem
import com.faire.proto.shipping.api.ShipmentPickupLocation
import com.faire.proto.shipping.api.ShipmentPickupLocation.PickupPoint
import com.faire.proto.shipping.api.ShipmentPickupWindow
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.ScheduledPickupQueries
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit

@Singleton
class ScheduledPickupTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: TestClock,
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingAddressSeeder: ShippingAddressSeeder,
    private val shippingBrandSeeder: ShippingBrandSeeder,
    private val shippingBrandOrderSeeder: ShippingBrandOrderSeeder,
    private val shippingRetailerSeeder: ShippingRetailerSeeder,
    private val dbShippingShipmentFactory: DbShippingShipment.Factory,
) {
    data class PickupOrder(
        val brandToken: Token<BRAND>,
        val brandOrderToken: Token<BRAND_ORDER>,
        val shipmentToken: Token<SHIPMENT>,
    )

    fun createBrand(): Token<BRAND> = shippingBrandSeeder.create()

    fun createPickupAddress(address: Address): Address {
        val country = Country.fromIsoCode(address.country)!!
        val addressToken = shippingAddressSeeder.create(
            address1 = address.address1!!,
            address2 = address.address2,
            city = address.city!!,
            state = address.stateOrProvince?.let(LegacyStateOrProvince::from),
            stateOrProvince = address.stateOrProvince,
            postalCode = address.postalCode!!,
            country = country,
        )
        return address.copy(token = addressToken.id, iso3CountryCode = country.iso3166alpha3)
    }

    fun createPickupOrder(
        brandToken: Token<BRAND>,
        shipmentService: String? = null,
    ): PickupOrder {
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = brandToken,
        )
        val shipmentToken = transactor.callPrimary { session ->
            dbShippingShipmentFactory.create(session = session, service = shipmentService).token
        }
        return PickupOrder(
            brandToken = brandToken,
            brandOrderToken = brandOrderToken,
            shipmentToken = shipmentToken,
        )
    }

    fun pickupWindow(
        timezone: String,
        daysFromNow: Int = 1,
    ): ShipmentPickupWindow {
        val earliestPickupAt = clock.currentDateTime().plusDays(daysFromNow)
        return ShipmentPickupWindow(
            earliestPickupAtTime = earliestPickupAt.millis,
            latestPickupAtTime = earliestPickupAt.plusHours(2).millis,
            timezone = timezone,
        )
    }

    fun createPickup(
        pickupOrder: PickupOrder,
        pickupCarrier: ShipmentPickupCarrier,
        pickupAddress: Address,
        pickupWindow: ShipmentPickupWindow,
        pickupPoint: PickupPoint? = null,
        pickupItems: List<ShipmentPickupItem> = DEFAULT_PICKUP_ITEMS,
        pickupCustomerInfo: ShipmentPickupCustomerInfo = DEFAULT_PICKUP_CUSTOMER_INFO,
        brandCurrency: CurrencyUnit = CurrencyUnit.USD,
    ): ShipmentPickupInfo {
        return scheduledPickupService.createPickup(
            brandOrderToken = pickupOrder.brandOrderToken,
            brandToken = pickupOrder.brandToken,
            shipmentTokens = listOf(pickupOrder.shipmentToken),
            pickupAddress = pickupAddress,
            pickupCarrier = pickupCarrier,
            pickupLocation = ShipmentPickupLocation(
                pickupAddress = pickupAddress,
                isResidence = false,
                pickupPoint = pickupPoint,
                addressToken = pickupAddress.token,
            ),
            pickupWindow = pickupWindow,
            pickupItems = pickupItems,
            pickupCustomerInfo = pickupCustomerInfo,
            customsValue = null,
            brandCurrency = brandCurrency,
        )
    }

    fun cancelPickup(
        pickupOrder: PickupOrder,
        scheduledPickupToken: String,
    ): Boolean {
        return scheduledPickupService.cancelPickup(
            brandOrderToken = pickupOrder.brandOrderToken,
            brandToken = pickupOrder.brandToken,
            shipmentTokens = listOf(pickupOrder.shipmentToken),
            scheduledPickupToken = scheduledPickupToken.toToken<SCHEDULED_PICKUP>(),
            shouldCancelEntirePickup = true,
        )
    }

    fun assertScheduledPickup(
        shipmentPickupInfo: ShipmentPickupInfo,
        assertions: DbScheduledPickup.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            ScheduledPickupQueries.findByToken(session, shipmentPickupInfo.scheduledPickupToken!!).assertions()
        }
    }

    fun assertUpcomingPickupAddress(shipmentPickupInfo: ShipmentPickupInfo, expected: Address) {
        with(shipmentPickupInfo.pickupLocation!!.pickupAddress!!) {
            assertThat(streetAddress).isEqualTo(expected.streetAddress)
            assertThat(city).isEqualTo(expected.city)
            assertThat(stateOrProvince).isEqualTo(expected.stateOrProvince)
            assertThat(postalCode).isEqualTo(expected.postalCode)
            assertThat(country).isEqualTo(expected.country)
        }
    }

    fun assertUpcomingPickupWindow(shipmentPickupInfo: ShipmentPickupInfo, expected: ShipmentPickupWindow) {
        with(shipmentPickupInfo.pickupWindow!!) {
            assertThat(earliestPickupAtTime).isEqualTo(expected.earliestPickupAtTime)
            assertThat(latestPickupAtTime).isEqualTo(expected.latestPickupAtTime)
            assertThat(timezone).isEqualTo(expected.timezone)
        }
    }

    companion object {
        val DEFAULT_PICKUP_ITEMS = listOf(
            ShipmentPickupItem(
                quantity = "1",
                destinationCountryCode = "US",
                weight = "5.5",
                unitOfMeasurement = "imperial",
                dimensions = Dimensions(length = 10.123f, width = 11.235f, height = 12.346f),
            ),
        )

        val DEFAULT_PICKUP_CUSTOMER_INFO = ShipmentPickupCustomerInfo(
            companyName = "Pickup Proxy",
            contactName = "Pickup Manager",
            email = "pickup@faire.com",
            phone = Phone(number = "6785851399"),
        )
    }
}
