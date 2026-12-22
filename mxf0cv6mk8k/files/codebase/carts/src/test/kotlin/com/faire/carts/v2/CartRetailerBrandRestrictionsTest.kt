package com.faire.carts.v2

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartRetailerBrandRestrictionsTest {
    @Test
    fun `toBrandRestrictionsRetailer is confirmed only when identity is confirmed and the email is an employee`() {
        assertThat(
            cartRetailer(
                identityConfirmed = true,
                emailAddress = "retailer+employee@faire.com",
            ).toBrandRestrictionsRetailer().isConfirmedFaireEmployeeRetailer,
        ).isTrue()
        assertThat(
            cartRetailer(
                identityConfirmed = false,
                emailAddress = "retailer+employee@faire.com",
            ).toBrandRestrictionsRetailer().isConfirmedFaireEmployeeRetailer,
        ).isFalse()
        assertThat(
            cartRetailer(
                identityConfirmed = true,
                emailAddress = "retailer@example.com",
            ).toBrandRestrictionsRetailer().isConfirmedFaireEmployeeRetailer,
        ).isFalse()
        assertThat(
            cartRetailer(
                identityConfirmed = null,
                emailAddress = "retailer+employee@faire.com",
            ).toBrandRestrictionsRetailer().isConfirmedFaireEmployeeRetailer,
        ).isFalse()
    }

    private fun cartRetailer(
        identityConfirmed: Boolean?,
        emailAddress: String,
    ): CartRetailer {
        return CartRetailer(
            token = Token.generate<RETAILER>(),
            createdAt = 0L.toDateTime(),
            country = Country.USA,
            stateOrProvince = null,
            shippingCountry = null,
            ownerUserToken = null,
            shippingStateOrProvince = null,
            addressCountry = null,
            addressStateOrProvince = null,
            currencyUnit = CurrencyUnit.USD,
            firstOrderAt = null,
            lastOrderAt = null,
            firstOrderFreeShippingEnabled = false,
            employeeGrantedFreeShippingEndAt = null,
            bestLocation = null,
            taxIdentifiers = listOf(),
            insiderExperimentState = null,
            insiderMemberships = listOf(),
            orderMinimumOverrides = listOf(),
            onlineOnly = false,
            socialSeller = false,
            isReseller = true,
            cartToken = null,
            identityConfirmed = identityConfirmed,
            emailAddress = emailAddress,
        )
    }
}
