package com.faire.carts.loaders

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENHANCED_SHIPPING_ESTIMATE_UX_260505
import com.faire.shipments.client.FakeShipToAddressClient
import com.faire.shipments.cost_prediction.CartShippingEstimateService
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsCartShippingEstimateServiceDataLoaderTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var dataLoader: CartShippingEstimateService.DataLoader

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var shipToAddressClient: FakeShipToAddressClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `no explicit address, RPC returns address - uses RPC result`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS)
        // This test exercises the retailer-level ShipToAddressResolver path, so keep the enhanced-UX
        // (user-level getActiveAddress) experiment off.
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, false)
        // The RPC fake returns a Canadian address; this differs from the retailer's storefront so we can confirm
        // that the RPC result is what gets used.
        val rpcAddress = Address(
            country = "CAN",
            stateOrProvince = CANADA_ADDRESS.stateOrProvince,
            city = CANADA_ADDRESS.city,
            postalCode = CANADA_ADDRESS.postalCode,
        )
        shipToAddressClient.setDefaultShipToAddress(retailerUser.retailerToken, rpcAddress)

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = null,
        )

        assertThat(result.country).isEqualTo(Country.CAN.iso3166alpha3)
        assertThat(result.stateOrProvince).isEqualTo(rpcAddress.stateOrProvince)
        assertThat(result.city).isEqualTo(rpcAddress.city)
        assertThat(result.postalCode).isEqualTo(rpcAddress.postalCode)
    }

    @Test
    fun `no explicit address, RPC returns null - falls back to retailer country`() {
        val retailerUser = retailerUserTesterFactory.create(country = Country.USA, shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, false)
        // RetailerUserTester seeds the fake by default; clear it so getDefaultShipToAddress returns null.
        shipToAddressClient.reset()

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = null,
        )

        assertThat(result.country).isEqualTo(Country.USA.iso3166alpha3)
        assertThat(result.city).isNull()
        assertThat(result.postalCode).isNull()
    }

    @Test
    fun `explicit shippingAddressToken provided - uses explicit address (RPC not consulted)`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, false)
        // Set a different value on the fake to verify it's NOT consulted when an explicit token is supplied.
        shipToAddressClient.setDefaultShipToAddress(
            retailerUser.retailerToken,
            Address(country = "CAN", city = "Toronto"),
        )
        val explicitAddressToken = createExplicitAddress(CANADA_ADDRESS, retailerUser.retailerToken)

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = explicitAddressToken,
        )

        assertThat(result.country).isEqualTo(Country.CAN.iso3166alpha3)
        assertThat(result.city).isEqualTo(CANADA_ADDRESS.city)
        assertThat(result.postalCode).isEqualTo(CANADA_ADDRESS.postalCode)
    }

    @Test
    fun `enhanced UX on, no explicit address, active address present - uses active address`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, true)
        // The user's active (user-level default) ship-to address is Canadian; the retailer storefront is
        // USA, so a Canadian result confirms the active address was used.
        val activeAddress = Address(
            country = "CAN",
            stateOrProvince = CANADA_ADDRESS.stateOrProvince,
            city = CANADA_ADDRESS.city,
            postalCode = CANADA_ADDRESS.postalCode,
        )
        shipToAddressClient.setActiveAddress(retailerUser.userToken, activeAddress)

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = null,
        )

        assertThat(result.country).isEqualTo(Country.CAN.iso3166alpha3)
        assertThat(result.stateOrProvince).isEqualTo(activeAddress.stateOrProvince)
        assertThat(result.city).isEqualTo(activeAddress.city)
        assertThat(result.postalCode).isEqualTo(activeAddress.postalCode)
    }

    @Test
    fun `enhanced UX on, no explicit address, active address null - falls back to retailer country`() {
        val retailerUser = retailerUserTesterFactory.create(country = Country.USA, shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, true)
        // RetailerUserTester seeds the default ship-to fake but never the user-level active address, so
        // getActiveAddress returns null here and we should fall back to the retailer country only.
        shipToAddressClient.reset()

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = null,
        )

        assertThat(result.country).isEqualTo(Country.USA.iso3166alpha3)
        assertThat(result.city).isNull()
        assertThat(result.postalCode).isNull()
    }

    @Test
    fun `enhanced UX on, explicit shippingAddressToken provided - uses explicit address (active not consulted)`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, true)
        // Set a different active address to verify it is NOT consulted when an explicit token is supplied.
        shipToAddressClient.setActiveAddress(
            retailerUser.userToken,
            Address(country = "CAN", city = "Toronto"),
        )
        val explicitAddressToken = createExplicitAddress(CANADA_ADDRESS, retailerUser.retailerToken)

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = explicitAddressToken,
        )

        assertThat(result.country).isEqualTo(Country.CAN.iso3166alpha3)
        assertThat(result.city).isEqualTo(CANADA_ADDRESS.city)
        assertThat(result.postalCode).isEqualTo(CANADA_ADDRESS.postalCode)
    }

    @Test
    fun `enhanced UX active address takes precedence over retailer-level ship-to address`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS)
        settingsMutator.writeSingleValue(ENHANCED_SHIPPING_ESTIMATE_UX_260505, true)
        // The user-level active address (CAN) must win over the retailer-level default ship-to (USA seeded
        // by RetailerUserTester) while enhanced UX is on.
        val activeAddress = Address(
            country = "CAN",
            stateOrProvince = CANADA_ADDRESS.stateOrProvince,
            city = CANADA_ADDRESS.city,
            postalCode = CANADA_ADDRESS.postalCode,
        )
        shipToAddressClient.setActiveAddress(retailerUser.userToken, activeAddress)

        val result = dataLoader.getRetailerShippingAddress(
            retailerToken = retailerUser.retailerToken,
            userToken = retailerUser.userToken,
            shippingAddressToken = null,
        )

        assertThat(result.country).isEqualTo(Country.CAN.iso3166alpha3)
        assertThat(result.city).isEqualTo(activeAddress.city)
        assertThat(result.postalCode).isEqualTo(activeAddress.postalCode)
    }

    private fun createExplicitAddress(address: Address, retailerToken: Token<TokenType.RETAILER>): Token<ADDRESS> {
        val event = testSetupHelper.createAddress(address, retailerToken = retailerToken)
        return event.token
    }
}
