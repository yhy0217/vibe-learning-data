package com.faire.shipments

import com.faire.address.AddressFixtures.USA_ADDRESS_NEW_YORK
import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.AddressQueries
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.persistence.UserQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsShippingAddressResolverTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var resolver: CartsShippingAddressResolver

    private lateinit var retailerUser: RetailerUserTester

    @Test
    fun `resolveAddress returns active default shipping address`() {
        retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)

        val result = transactor.callPrimaryReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerUser.retailerToken)
            resolver.resolveAddress(session, dbRetailer)
        }

        assertThat(result.city).isEqualTo(USA_ADDRESS_NEW_YORK.city)
        assertThat(result.postalCode).isEqualTo(USA_ADDRESS_NEW_YORK.postalCode)
        assertThat(result.country).isEqualTo(USA_ADDRESS_NEW_YORK.country)
    }

    @Test
    fun `resolveAddress skips inactive default shipping address`() {
        retailerUser = retailerUserTesterFactory.create(shippingAddress = USA_ADDRESS_NEW_YORK)
        markDefaultShippingAddressInactive()

        val result = transactor.callPrimaryReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerUser.retailerToken)
            resolver.resolveAddress(session, dbRetailer)
        }

        assertThat(result.city).isNull()
        assertThat(result.postalCode).isNull()
        assertThat(result.country).isEqualTo("USA")
    }

    private fun markDefaultShippingAddressInactive() {
        transactor.callPrimary { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerUser.retailerToken)
            val dbUser = UserQueries.findByToken(session, dbRetailer.ownerUserToken!!)
            dbUser.defaultShippingAddressToken?.let { addressToken ->
                val dbAddress = AddressQueries.findByToken(session, addressToken)
                dbAddress.active = false
                session.update(dbAddress)
            }
        }
    }
}
