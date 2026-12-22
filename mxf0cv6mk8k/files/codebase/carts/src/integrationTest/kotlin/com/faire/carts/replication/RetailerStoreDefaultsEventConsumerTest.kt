package com.faire.carts.replication

import com.faire.address.AddressFixtures.USA_ADDRESS_SAN_FRANCISCO
import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAddressTable
import com.faire.carts.persistence.DbRetailerStoreDefaultsTable
import com.faire.carts.persistence.DbRetailerStoreTable
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerStoreDefaultsEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creates retailer store defaults event`() {
        val retailerToken = Token.of<RETAILER>("r_123123", RETAILER)
        val retailerStoreEvent = testSetupHelper.createRetailerStore(
            retailerToken = retailerToken,
        )

        val addressToken = Token.of<ADDRESS>("a_123123", ADDRESS)
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreEvent.token,
            defaultShippingAddress = USA_ADDRESS_SAN_FRANCISCO.copy(token = addressToken.id),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRetailerStore = session.createYawnCriteria(DbRetailerStoreTable) { retailerStore ->
                addEq(retailerStore.token, retailerStoreEvent.token)
            }.uniqueResult()!!

            assertThat(dbRetailerStore.retailerToken).isEqualTo(retailerToken)
            assertThat(dbRetailerStore.deleted).isFalse()

            val dbRetailerStoreDefaults = session.createYawnCriteria(DbRetailerStoreDefaultsTable) { retailerStoreDefaults ->
                addEq(retailerStoreDefaults.retailerStoreToken, dbRetailerStore.token)
            }.uniqueResult()!!

            assertThat(dbRetailerStoreDefaults.defaultShippingAddressToken).isEqualTo(addressToken)

            val dbAddress = session.createYawnCriteria(DbAddressTable) { address ->
                addEq(address.token, addressToken)
            }.uniqueResult()!!

            with(dbAddress) {
                assertThat(country).isEqualTo(Country.from(USA_ADDRESS_SAN_FRANCISCO.country))
                assertThat(city).isEqualTo(USA_ADDRESS_SAN_FRANCISCO.city)
                assertThat(postalCode).isEqualTo(USA_ADDRESS_SAN_FRANCISCO.postalCode)
                assertThat(stateOrProvince).isEqualTo(USA_ADDRESS_SAN_FRANCISCO.stateOrProvince)
                assertThat(latitude).isEqualTo(USA_ADDRESS_SAN_FRANCISCO.latitude)
                assertThat(longitude).isEqualTo(USA_ADDRESS_SAN_FRANCISCO.longitude)
            }
        }
    }

    @Test
    fun `does not roll back an address already synced from AddressEvent`() {
        // The versioned AddressEvent stream is the authoritative writer of these columns.
        val addressEvent = testSetupHelper.createAddress(
            address = USA_ADDRESS_SAN_FRANCISCO.copy(
                postalCode = "94103",
                city = "San Francisco",
            ),
        )

        val retailerStoreEvent = testSetupHelper.createRetailerStore(
            retailerToken = Token.of<RETAILER>("r_rollback", RETAILER),
        )

        // A delayed or replayed defaults event carries an older, unversioned inline snapshot of the same address.
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreEvent.token,
            defaultShippingAddress = USA_ADDRESS_SAN_FRANCISCO.copy(
                token = addressEvent.token.id,
                postalCode = "00000",
                city = "Stale City",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAddress = session.createYawnCriteria(DbAddressTable) { address ->
                addEq(address.token, addressEvent.token)
            }.uniqueResult()!!

            with(dbAddress) {
                assertThat(postalCode).isEqualTo("94103")
                assertThat(city).isEqualTo("San Francisco")
            }

            // The defaults row must still link to the address even though the row itself was left untouched.
            val dbRetailerStoreDefaults = session.createYawnCriteria(DbRetailerStoreDefaultsTable) { defaults ->
                addEq(defaults.retailerStoreToken, retailerStoreEvent.token)
            }.uniqueResult()!!
            assertThat(dbRetailerStoreDefaults.defaultShippingAddressToken).isEqualTo(addressEvent.token)
        }
    }
}
