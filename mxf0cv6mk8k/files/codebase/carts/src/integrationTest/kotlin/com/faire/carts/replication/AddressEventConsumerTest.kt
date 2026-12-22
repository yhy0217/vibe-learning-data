package com.faire.carts.replication

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.AddressQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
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
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `address event is correctly processed`() {
        val addressEvent = testSetupHelper.createAddress(
            address = USA_ADDRESS.copy(
                stateOrProvince = StateOrProvince.USA_CA,
                uspsType = Address.UspsType.COMMERCIAL,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAddress = AddressQueries.findByToken(session, addressEvent.token)

            with(dbAddress) {
                assertThat(this.country).isEqualTo(Country.USA)
                assertThat(this.postalCode).isEqualTo("94106")
                assertThat(this.stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(this.city).isEqualTo("San Francisco")
                assertThat(this.latitude).isEqualTo(37.783170)
                assertThat(this.longitude).isEqualTo(-122.407690)
                assertThat(this.uspsType).isEqualTo(Address.UspsType.COMMERCIAL)
                assertThat(this.active).isTrue()
            }
        }
    }
}
