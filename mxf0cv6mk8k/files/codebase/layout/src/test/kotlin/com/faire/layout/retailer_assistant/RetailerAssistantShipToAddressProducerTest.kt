package com.faire.layout.retailer_assistant

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.shipments.RetailerShipToAddressResolver
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val USER_TOKEN = Token.generate<USER>()
private val RETAILER_PROTO = Retailer(token = RETAILER_TOKEN.id)
private val RESOLVED_ADDRESS = ShippingCostAddressData(
    token = null,
    country = Country.USA,
    state = null,
    city = null,
    postalCode = "10001",
    latLong = null,
    uspsType = null,
)

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantShipToAddressProducerTest {
    private val shipToAddressResolver = mockk<RetailerShipToAddressResolver>()
    private val producer = RetailerAssistantShipToAddressProducer(shipToAddressResolver)

    @Test
    fun `delegates to resolver with the retailer and session user token`() {
        every { shipToAddressResolver.resolve(RETAILER_PROTO, USER_TOKEN) } returns RESOLVED_ADDRESS

        val result = producer.produces(
            sessionData = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN, userToken = USER_TOKEN),
            retailer = RETAILER_PROTO,
        )

        assertThat(result).isEqualTo(RESOLVED_ADDRESS)
    }

    @Test
    fun `delegates with null user token for a logged-out session`() {
        every { shipToAddressResolver.resolve(RETAILER_PROTO, null) } returns RESOLVED_ADDRESS

        val result = producer.produces(
            sessionData = FakeLoggedOutSessionData,
            retailer = RETAILER_PROTO,
        )

        assertThat(result).isEqualTo(RESOLVED_ADDRESS)
    }

    @Test
    fun `returns null without calling resolver when retailer is null`() {
        val result = producer.produces(
            sessionData = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN, userToken = USER_TOKEN),
            retailer = null,
        )

        assertThat(result).isNull()
    }
}
