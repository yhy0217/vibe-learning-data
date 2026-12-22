package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.CartRetailerFixture
import com.faire.carts.ShippingCostAddressFixture
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeRetailerSessionData
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.client.FakeShipToAddressClient
import com.faire.shipments.client.FakeShipToAddressClientModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class RetailerShipToAddressProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeShipToAddressClientModule)
        }
    }

    @Inject
    private lateinit var producer: RetailerShipToAddressProducer

    @Inject
    private lateinit var shipToAddressClient: FakeShipToAddressClient

    private val retailerToken = Token.generate<RETAILER>()
    private val ownerUserToken = Token.generate<USER>()
    private val collaboratorUserToken = Token.generate<USER>()
    private val ownerSessionData = FakeRetailerSessionData(
        retailerToken = retailerToken,
        userToken = ownerUserToken,
    )
    private val collaboratorSessionData = FakeRetailerSessionData(
        retailerToken = retailerToken,
        userToken = collaboratorUserToken,
    )
    private val sessionDataWithoutUser = FakeRetailerSessionData(retailerToken = retailerToken, userToken = null)
    private val bestLocationAddress = ShippingCostAddressFixture.create(state = StateOrProvince.USA_CA)
    private val cartRetailer = CartRetailerFixture.create(
        token = retailerToken,
        bestLocation = bestLocationAddress,
        ownerUserToken = ownerUserToken,
    )

    @Test
    fun `returns the acting user's own address`() {
        shipToAddressClient.setActiveAddress(
            collaboratorUserToken,
            Address(
                country = Country.USA.name,
                iso3CountryCode = Country.USA.iso3166alpha3,
                stateOrProvince = StateOrProvince.USA_NY,
            ),
        )
        // Must not be used: the acting user's own address is the only source for a logged-in user.
        shipToAddressClient.setDefaultShipToAddress(
            retailerToken,
            Address(country = Country.CAN.name, iso3CountryCode = Country.CAN.iso3166alpha3),
        )

        val result = producer.produces(cartRetailer, collaboratorSessionData).value

        assertThat(result?.country).isEqualTo(Country.USA)
        assertThat(result?.state).isEqualTo(StateOrProvince.USA_NY)
    }

    /**
     * Deliberately no fallback for a logged-in user, not even onto bestLocation: the retailer chain would
     * surface an address the acting user never chose.
     */
    @Test
    fun `returns null when the acting user has no address`() {
        shipToAddressClient.setDefaultShipToAddress(
            retailerToken,
            Address(country = Country.CAN.name, iso3CountryCode = Country.CAN.iso3166alpha3),
        )

        assertThat(producer.produces(cartRetailer, ownerSessionData).value).isNull()
    }

    @Test
    fun `returns address from client when there is no acting user`() {
        val resolvedAddress = Address(
            country = Country.USA.name,
            iso3CountryCode = Country.USA.iso3166alpha3,
            stateOrProvince = StateOrProvince.USA_NY,
        )
        shipToAddressClient.setDefaultShipToAddress(retailerToken, resolvedAddress)

        val result = producer.produces(cartRetailer, sessionDataWithoutUser).value

        assertThat(result?.country).isEqualTo(Country.USA)
        assertThat(result?.state).isEqualTo(StateOrProvince.USA_NY)
    }

    @Test
    fun `falls back to CartRetailer bestLocation when client returns null`() {
        assertThat(producer.produces(cartRetailer, sessionDataWithoutUser).value).isEqualTo(bestLocationAddress)
    }

    @Test
    fun `returns null when client returns null and CartRetailer bestLocation is null`() {
        val retailerWithNoLocation = CartRetailerFixture.create(token = retailerToken, bestLocation = null)

        assertThat(producer.produces(retailerWithNoLocation, sessionDataWithoutUser).value).isNull()
    }
}
