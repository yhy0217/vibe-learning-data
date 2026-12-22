package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandOrderQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var transactor: Transactor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        brandToken = Token.generate()
    }

    private fun createBrandOrder(shippingAddressCountry: Country, shipFromCountry: Country?) {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            shippingAddressCountry = shippingAddressCountry,
            shipFromCountry = shipFromCountry,
        )
    }

    private fun count(retailerDomesticCountries: Set<Country> = setOf()): Long =
        transactor.callReplicaReadOnly { session ->
            BrandOrderQueries.countInternationalBrandOrdersForRetailer(
                session = session,
                retailerToken = retailerToken,
                retailerDomesticCountries = retailerDomesticCountries,
            )
        }

    @Test
    fun `counts orders shipped from a different country than the shipping address`() {
        createBrandOrder(shippingAddressCountry = Country.CAN, shipFromCountry = Country.USA)
        createBrandOrder(shippingAddressCountry = Country.CAN, shipFromCountry = Country.CHN)

        assertThat(count()).isEqualTo(2L)
    }

    @Test
    fun `does not count orders shipped from the shipping address country`() {
        createBrandOrder(shippingAddressCountry = Country.CAN, shipFromCountry = Country.CAN)

        assertThat(count()).isEqualTo(0L)
    }

    @Test
    fun `does not count orders with no ship from country`() {
        createBrandOrder(shippingAddressCountry = Country.CAN, shipFromCountry = null)

        assertThat(count()).isEqualTo(0L)
    }

    @Test
    fun `treats the retailer's domestic countries as one market`() {
        createBrandOrder(shippingAddressCountry = Country.FRA, shipFromCountry = Country.DEU)
        createBrandOrder(shippingAddressCountry = Country.FRA, shipFromCountry = Country.CHN)

        assertThat(count(retailerDomesticCountries = setOf(Country.FRA, Country.DEU))).isEqualTo(1L)
        assertThat(count()).isEqualTo(2L)
    }

    @Test
    fun `only counts orders for the given retailer`() {
        createBrandOrder(shippingAddressCountry = Country.CAN, shipFromCountry = Country.USA)
        testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = brandToken,
            shippingAddressCountry = Country.CAN,
            shipFromCountry = Country.USA,
        )

        assertThat(count()).isEqualTo(1L)
    }

    @Test
    fun `returns zero when the retailer has no orders`() {
        assertThat(count()).isEqualTo(0L)
    }
}
