package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ACTIVE_POSTAL_CODE = "60601"
private const val DEFAULT_POSTAL_CODE = "10001"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerShipToAddressPrecedenceTest {
    private val precedence = RecordingPrecedence()

    private val retailerToken = Token.generate<RETAILER>()
    private val userToken = Token.generate<USER>()
    private val retailer = Retailer(token = retailerToken.id)

    @Test
    fun `does not read the user address for a logged-out session`() {
        assertThat(precedence.resolve(retailer, userToken = null)?.postalCode).isEqualTo(DEFAULT_POSTAL_CODE)
        assertThat(precedence.lookups).containsExactly(Lookup.DEFAULT)
    }

    @Test
    fun `reads no address for a token-less retailer`() {
        assertThat(precedence.resolve(Retailer(token = null), userToken)).isNull()
        assertThat(precedence.lookups).isEmpty()
    }

    @Test
    fun `reads no address for a null retailer`() {
        assertThat(precedence.resolve(null, userToken)).isNull()
        assertThat(precedence.lookups).isEmpty()
    }

    @Test
    fun `resolves only the user address for a logged-in session`() {
        assertThat(precedence.resolve(retailer, userToken)?.postalCode).isEqualTo(ACTIVE_POSTAL_CODE)
        assertThat(precedence.lookups).containsExactly(Lookup.ACTIVE)
    }
}

private enum class Lookup { ACTIVE, DEFAULT }

private class RecordingPrecedence : RetailerShipToAddressPrecedence() {
    val lookups = mutableListOf<Lookup>()

    override fun getUserActiveAddress(userToken: Token<USER>): ShippingCostAddressData {
        lookups += Lookup.ACTIVE
        return address(ACTIVE_POSTAL_CODE)
    }

    override fun getDefaultShipToAddress(retailerToken: Token<RETAILER>): ShippingCostAddressData {
        lookups += Lookup.DEFAULT
        return address(DEFAULT_POSTAL_CODE)
    }

    private fun address(postalCode: String): ShippingCostAddressData {
        return ShippingCostAddressData.fromAddress(Address(postalCode = postalCode, country = "USA"))
    }
}
