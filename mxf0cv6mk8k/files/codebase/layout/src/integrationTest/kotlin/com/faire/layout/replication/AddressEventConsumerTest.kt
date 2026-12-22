package com.faire.layout.replication

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbAddressTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class AddressEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates an address`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val event = testSetupHelper.createAddress(
            country = Country.GBR,
            postalCode = "EC1A 1BB",
            city = "London",
            stateOrProvince = StateOrProvince.USA_CA,
            latitude = 51.5,
            longitude = -0.1,
            uspsType = Address.UspsType.COMMERCIAL,
            active = true,
            retailerToken = expectedRetailerToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAddress = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, event.token)
            }.uniqueResult()!!
            with(dbAddress) {
                assertThat(token).isEqualTo(event.token)
                assertThat(country).isEqualTo(Country.GBR)
                assertThat(postalCode).isEqualTo("EC1A 1BB")
                assertThat(city).isEqualTo("London")
                assertThat(stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(latitude).isEqualTo(51.5)
                assertThat(longitude).isEqualTo(-0.1)
                assertThat(uspsType).isEqualTo(Address.UspsType.COMMERCIAL)
                assertThat(active).isTrue()
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `later event overwrites the replicated address`() {
        val addressToken = Token.generate<ADDRESS>()
        testSetupHelper.createAddress(
            token = addressToken,
            country = Country.USA,
            postalCode = "94103",
            city = "San Francisco",
            active = true,
            version = 0L,
        )

        testSetupHelper.createAddress(
            token = addressToken,
            country = Country.CAN,
            postalCode = "M5V 2T6",
            city = "Toronto",
            active = false,
            version = 1L,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAddress = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, addressToken)
            }.uniqueResult()!!
            with(dbAddress) {
                assertThat(country).isEqualTo(Country.CAN)
                assertThat(postalCode).isEqualTo("M5V 2T6")
                assertThat(city).isEqualTo("Toronto")
                assertThat(active).isFalse()
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }
}
