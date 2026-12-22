package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Retailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * The ship-to precedence every Layout caller must resolve identically, whichever lookups back it. Each subclass
 * arranges a [RetailerShipToAddressScenario] with its own lookups and returns the postal code it resolves.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
abstract class RetailerShipToAddressPrecedenceContractTest {
    protected abstract fun resolvePostalCode(scenario: RetailerShipToAddressScenario): String?

    @Test
    fun `ships only to the user's own address for a logged-in session`() {
        assertThat(resolvePostalCode(RetailerShipToAddressScenario())).isEqualTo(ACTIVE_POSTAL_CODE)
    }

    @Test
    fun `resolves no address when the logged-in user has none`() {
        val scenario = RetailerShipToAddressScenario(userHasActiveAddress = false)

        assertThat(resolvePostalCode(scenario)).isNull()
    }

    @Test
    fun `ships a logged-out session to the retailer default`() {
        val scenario = RetailerShipToAddressScenario(isLoggedIn = false)

        assertThat(resolvePostalCode(scenario)).isEqualTo(DEFAULT_POSTAL_CODE)
    }

    @Test
    fun `falls back to the retailer best location when there is no default ship-to address`() {
        val scenario = RetailerShipToAddressScenario(isLoggedIn = false, retailerHasDefaultAddress = false)

        assertThat(resolvePostalCode(scenario)).isEqualTo(BEST_LOCATION_POSTAL_CODE)
    }

    @Test
    fun `ships a token-less retailer to its best location`() {
        val scenario = RetailerShipToAddressScenario(retailerHasToken = false)

        assertThat(resolvePostalCode(scenario)).isEqualTo(BEST_LOCATION_POSTAL_CODE)
    }

    protected fun retailerOf(scenario: RetailerShipToAddressScenario, retailerToken: Token<RETAILER>): Retailer {
        return Retailer(
            token = retailerToken.id.takeIf { scenario.retailerHasToken },
            address = Address(postalCode = BEST_LOCATION_POSTAL_CODE, country = "USA"),
        )
    }

    companion object {
        const val BEST_LOCATION_POSTAL_CODE = "94103"
        const val DEFAULT_POSTAL_CODE = "10001"
        const val ACTIVE_POSTAL_CODE = "60601"
    }
}

data class RetailerShipToAddressScenario(
    val isLoggedIn: Boolean = true,
    val userHasActiveAddress: Boolean = true,
    val retailerHasDefaultAddress: Boolean = true,
    val retailerHasToken: Boolean = true,
)
