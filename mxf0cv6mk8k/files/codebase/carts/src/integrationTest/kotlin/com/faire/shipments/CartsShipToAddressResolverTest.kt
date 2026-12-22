package com.faire.shipments

import com.faire.address.AddressFixtures.CANADA_ADDRESS_MANITOBA
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder.State.CANCELED
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsShipToAddressResolverTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var resolver: CartsShipToAddressResolver

    @Test
    fun `getDefaultShipToAddress returns the store default shipping address when present`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        val store = testSetupHelper.createRetailerStore(retailerToken = retailerUser.retailerToken, default = true)
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = store.token,
            defaultShippingAddress = CANADA_ADDRESS_MANITOBA.copy(token = Token.generate<ADDRESS>().id),
        )

        val result = resolve(retailerUser)

        assertThat(result?.country).isEqualTo(CANADA_ADDRESS_MANITOBA.country)
        assertThat(result?.stateOrProvince).isEqualTo(CANADA_ADDRESS_MANITOBA.stateOrProvince)
    }

    @Test
    fun `getDefaultShipToAddress falls back to last completed order when no store default`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        val brandToken = Token.generate<BRAND>()
        val lastOrderAddress = testSetupHelper.createAddress(UK_ADDRESS)
        val brandOrder = testSetupHelper.createBrandOrder(retailerToken = retailerUser.retailerToken, brandToken = brandToken)
        testSetupHelper.updateBrandOrder(brandOrder.copy(shippingAddressToken = lastOrderAddress.token))

        val result = resolve(retailerUser)

        assertThat(result?.country).isEqualTo(UK_ADDRESS.country)
        assertThat(result?.stateOrProvince).isEqualTo(UK_ADDRESS.stateOrProvince)
    }

    @Test
    fun `getDefaultShipToAddress skips canceled orders when checking last order`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        val brandToken = Token.generate<BRAND>()

        val earlierOrderAddress = testSetupHelper.createAddress(UK_ADDRESS)
        val earlierOrder = testSetupHelper.createBrandOrder(retailerToken = retailerUser.retailerToken, brandToken = brandToken)
        testSetupHelper.updateBrandOrder(earlierOrder.copy(shippingAddressToken = earlierOrderAddress.token))

        val canceledOrderAddress = testSetupHelper.createAddress(CANADA_ADDRESS_MANITOBA)
        val canceledOrder = testSetupHelper.createBrandOrder(retailerToken = retailerUser.retailerToken, brandToken = brandToken)
        testSetupHelper.updateBrandOrder(
            canceledOrder.copy(
                shippingAddressToken = canceledOrderAddress.token,
                state = CANCELED,
                createdAt = earlierOrder.createdAt.plusDays(1),
            ),
        )

        val result = resolve(retailerUser)

        assertThat(result?.country).isEqualTo(UK_ADDRESS.country)
        assertThat(result?.stateOrProvince).isEqualTo(UK_ADDRESS.stateOrProvince)
    }

    @Test
    fun `getDefaultShipToAddress falls back to storefront address when no store default or last order`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        val storefrontAddress = testSetupHelper.createAddress(UK_ADDRESS)
        testSetupHelper.createRetailerStore(
            retailerToken = retailerUser.retailerToken,
            default = true,
            storefrontAddressToken = storefrontAddress.token,
        )

        val result = resolve(retailerUser)

        assertThat(result?.country).isEqualTo(UK_ADDRESS.country)
        assertThat(result?.stateOrProvince).isEqualTo(UK_ADDRESS.stateOrProvince)
    }

    @Test
    fun `getDefaultShipToAddress falls back to owner default when nothing else resolves`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)

        val result = resolve(retailerUser)

        assertThat(result?.country).isEqualTo(USA_ADDRESS_NEW_YORK.country)
        assertThat(result?.stateOrProvince).isEqualTo(USA_ADDRESS_NEW_YORK.stateOrProvince)
    }

    @Test
    fun `getDefaultShipToAddress returns null when nothing resolves`() {
        val retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        testSetupHelper.updateUser(retailerUser.userToken) { it.copy(defaultShippingAddressToken = null) }

        val result = resolve(retailerUser)

        assertThat(result).isNull()
    }

    private fun resolve(retailerUser: RetailerUserTester) = transactor.callPrimaryReadOnly { session ->
        resolver.getDefaultShipToAddress(session, retailerUser.retailerToken)
    }
}
