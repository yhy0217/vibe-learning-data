package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder.State
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val EARLIER_ORDER_AT = DateTime(2026, 3, 4, 5, 6)
private val LATER_ORDER_AT = EARLIER_ORDER_AT.plusDays(1)

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class LayoutShipToAddressResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `the default store's default shipping address wins over every later fallback`() {
        val retailerToken = Token.generate<RETAILER>()
        val storeDefaultAddress = testSetupHelper.createAddress(city = "Store Default")
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        givenDefaultStoreWithShippingAddress(retailerToken, storeDefaultAddress.token)
        givenNonCanceledOrderWithShippingAddress(retailerToken)

        assertThat(resolve(retailerToken)?.city).isEqualTo("Store Default")
    }

    @Test
    fun `falls back to the most recent non-canceled order when the store has no default`() {
        val retailerToken = Token.generate<RETAILER>()
        val olderAddress = testSetupHelper.createAddress(city = "Older Order")
        val newerAddress = testSetupHelper.createAddress(city = "Newer Order")
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        givenNonCanceledOrderWithShippingAddress(retailerToken, olderAddress.token, EARLIER_ORDER_AT)
        givenNonCanceledOrderWithShippingAddress(retailerToken, newerAddress.token, LATER_ORDER_AT)

        assertThat(resolve(retailerToken)?.city).isEqualTo("Newer Order")
    }

    /**
     * The monolith breaks this tie on DbBrandOrder.id, which Layout's replica does not carry, so the winner here
     * is whichever token sorts highest rather than whichever row was inserted last. What matters is that it is
     * the same row on every read: without a secondary key the database may return either, and the retailer's
     * shipping zone would flap.
     */
    @Test
    fun `orders sharing a creation time resolve deterministically by token`() {
        val retailerToken = Token.generate<RETAILER>()
        val firstAddress = testSetupHelper.createAddress(city = "First Order")
        val secondAddress = testSetupHelper.createAddress(city = "Second Order")

        val firstOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            createdAt = EARLIER_ORDER_AT,
            shippingAddressToken = firstAddress.token,
        )
        val secondOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            createdAt = EARLIER_ORDER_AT,
            shippingAddressToken = secondAddress.token,
        )

        val expectedCity = if (firstOrder.token.id > secondOrder.token.id) "First Order" else "Second Order"
        assertThat(resolve(retailerToken)?.city).isEqualTo(expectedCity)
        assertThat(resolve(retailerToken)?.city).isEqualTo(expectedCity)
    }

    @Test
    fun `canceled orders are skipped when picking the most recent order`() {
        val retailerToken = Token.generate<RETAILER>()
        val shippedAddress = testSetupHelper.createAddress(city = "Shipped Order")
        val canceledAddress = testSetupHelper.createAddress(city = "Canceled Order")

        givenNonCanceledOrderWithShippingAddress(retailerToken, shippedAddress.token, EARLIER_ORDER_AT)
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            state = State.CANCELED,
            createdAt = LATER_ORDER_AT,
            shippingAddressToken = canceledAddress.token,
        )

        assertThat(resolve(retailerToken)?.city).isEqualTo("Shipped Order")
    }

    @Test
    fun `falls back to the default store's storefront address when there is no store default or order`() {
        val retailerToken = Token.generate<RETAILER>()
        val storefrontAddress = testSetupHelper.createAddress(city = "Storefront")
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            default = true,
            storefrontAddressToken = storefrontAddress.token,
        )

        assertThat(resolve(retailerToken)?.city).isEqualTo("Storefront")
    }

    @Test
    fun `the storefront address loses to a more recent non-canceled order`() {
        val retailerToken = Token.generate<RETAILER>()
        val storefrontAddress = testSetupHelper.createAddress(city = "Storefront")
        val orderAddress = testSetupHelper.createAddress(city = "Order")

        testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            default = true,
            storefrontAddressToken = storefrontAddress.token,
        )
        givenNonCanceledOrderWithShippingAddress(retailerToken, orderAddress.token)

        assertThat(resolve(retailerToken)?.city).isEqualTo("Order")
    }

    @Test
    fun `falls back to the retailer owner's default shipping address when there are no stores or orders`() {
        val retailerToken = Token.generate<RETAILER>()
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)

        assertThat(resolve(retailerToken)?.city).isEqualTo("Owner Default")
    }

    @Test
    fun `a non-default store's default shipping address is ignored`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherStoreAddress = testSetupHelper.createAddress(city = "Other Store")
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        val otherStore = testSetupHelper.createRetailerStore(retailerToken = retailerToken, default = false)
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = otherStore.token,
            defaultShippingAddress = Address(token = otherStoreAddress.token.id, country = Country.USA.name),
        )

        assertThat(resolve(retailerToken)?.city).isEqualTo("Owner Default")
    }

    @Test
    fun `a deleted default store's default shipping address is ignored`() {
        val retailerToken = Token.generate<RETAILER>()
        val deletedStoreAddress = testSetupHelper.createAddress(city = "Deleted Store")
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        val deletedStore = testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
            default = true,
            deleted = true,
        )
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = deletedStore.token,
            defaultShippingAddress = Address(token = deletedStoreAddress.token.id, country = Country.USA.name),
        )

        assertThat(resolve(retailerToken)?.city).isEqualTo("Owner Default")
    }

    @Test
    fun `resolves to null when no fallback produces an address`() {
        val retailerToken = Token.generate<RETAILER>()
        testSetupHelper.createRetailer(token = retailerToken)

        assertThat(resolve(retailerToken)).isNull()
    }

    @Test
    fun `resolves to null rather than a later fallback when the winning address has not replicated yet`() {
        val retailerToken = Token.generate<RETAILER>()
        val ownerAddress = testSetupHelper.createAddress(city = "Owner Default")
        val unreplicatedAddressToken = Token.generate<ADDRESS>()

        givenOwnerWithDefaultShippingAddress(retailerToken, ownerAddress.token)
        givenNonCanceledOrderWithShippingAddress(retailerToken, unreplicatedAddressToken)

        assertThat(resolve(retailerToken)).isNull()
    }

    @Test
    fun `resolves a user's active address from their default shipping address`() {
        val userToken = Token.generate<USER>()
        val userAddress = testSetupHelper.createAddress(city = "User Default")
        testSetupHelper.createUser(
            retailerToken = Token.generate(),
            userToken = userToken,
            defaultShippingAddressToken = userAddress.token,
        )

        assertThat(resolveUserActiveAddress(userToken)?.city).isEqualTo("User Default")
    }

    @Test
    fun `resolves no user active address when the user has no default shipping address`() {
        val userToken = Token.generate<USER>()
        testSetupHelper.createUser(retailerToken = Token.generate(), userToken = userToken)

        assertThat(resolveUserActiveAddress(userToken)).isNull()
    }

    private fun resolveUserActiveAddress(userToken: Token<USER>) = transactor.callPrimaryReadOnly { session ->
        LayoutShipToAddressResolver.getUserActiveAddress(session, userToken)
    }

    private fun resolve(retailerToken: Token<RETAILER>) = transactor.callPrimaryReadOnly { session ->
        LayoutShipToAddressResolver.getDefaultShipToAddress(session, retailerToken)
    }

    private fun givenOwnerWithDefaultShippingAddress(
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
    ) {
        val ownerUser = testSetupHelper.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = addressToken,
        )
        testSetupHelper.createRetailer(token = retailerToken, ownerTokens = listOf(ownerUser.token))
    }

    private fun givenDefaultStoreWithShippingAddress(
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
    ) {
        val defaultStore = testSetupHelper.createRetailerStore(retailerToken = retailerToken, default = true)
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = defaultStore.token,
            defaultShippingAddress = Address(token = addressToken.id, country = Country.USA.name),
        )
    }

    private fun givenNonCanceledOrderWithShippingAddress(
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS> = testSetupHelper.createAddress().token,
        createdAt: DateTime = EARLIER_ORDER_AT,
    ) {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = Token.generate(),
            createdAt = createdAt,
            shippingAddressToken = addressToken,
        )
    }
}
