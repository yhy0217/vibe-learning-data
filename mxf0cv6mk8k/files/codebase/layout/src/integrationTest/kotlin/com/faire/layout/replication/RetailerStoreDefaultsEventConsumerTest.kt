package com.faire.layout.replication

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbAddressTable
import com.faire.layout.persistence.DbRetailerStoreDefaultsTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerStoreDefaultsEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates defaults and materializes the default shipping address`() {
        val retailerStoreToken = Token.generate<RETAILER_STORE>()
        val addressToken = Token.generate<ADDRESS>()
        val address = Address(
            token = addressToken.id,
            country = "USA",
            postalCode = "94103",
            city = "San Francisco",
            active = true,
        )

        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = address,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbDefaults = session.createYawnCriteria(DbRetailerStoreDefaultsTable) { defaults ->
                addEq(defaults.retailerStoreToken, retailerStoreToken)
            }.uniqueResult()!!
            assertThat(dbDefaults.defaultShippingAddressToken).isEqualTo(addressToken)

            val dbAddress = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, addressToken)
            }.uniqueResult()!!
            with(dbAddress) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(postalCode).isEqualTo("94103")
                assertThat(city).isEqualTo("San Francisco")
                assertThat(active).isTrue()
            }
        }
    }

    @Test
    fun `clears the default shipping address when a later event carries none`() {
        val retailerStoreToken = Token.generate<RETAILER_STORE>()
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = Address(
                token = addressToken.id,
                country = "USA",
                postalCode = "94103",
            ),
            version = 0L,
        )

        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = null,
            version = 1L,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbDefaults = session.createYawnCriteria(DbRetailerStoreDefaultsTable) { defaults ->
                addEq(defaults.retailerStoreToken, retailerStoreToken)
            }.uniqueResult()!!
            assertThat(dbDefaults.defaultShippingAddressToken).isNull()
        }
    }

    @Test
    fun `does not roll back an address already synced from AddressEvent`() {
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            country = Country.USA,
            postalCode = "94103",
            city = "San Francisco",
            version = 5L,
        )

        val retailerStoreToken = Token.generate<RETAILER_STORE>()
        testSetupHelper.createRetailerStoreDefaults(
            retailerStoreToken = retailerStoreToken,
            defaultShippingAddress = Address(
                token = addressToken.id,
                country = "USA",
                postalCode = "00000",
                city = "Stale City",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAddress = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, addressToken)
            }.uniqueResult()!!
            with(dbAddress) {
                assertThat(postalCode).isEqualTo("94103")
                assertThat(city).isEqualTo("San Francisco")
                assertThat(sourceVersion).isEqualTo(5L)
            }

            val dbDefaults = session.createYawnCriteria(DbRetailerStoreDefaultsTable) { defaults ->
                addEq(defaults.retailerStoreToken, retailerStoreToken)
            }.uniqueResult()!!
            assertThat(dbDefaults.defaultShippingAddressToken).isEqualTo(addressToken)
        }
    }
}
