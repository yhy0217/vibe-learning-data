package com.faire.carts.replication

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbShippingRegionTable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.ShippingRegionEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRegionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `event consumer successfully replicates shipping region creation with stateOrProvince`() {
        val shippingRegionEvent = createShippingRegion(Country.USA, StateOrProvince.USA_CA)

        transactor.callReplicaReadOnly { session ->
            val dbShippingRegion = session.createYawnCriteria(DbShippingRegionTable) { regions ->
                addEq(regions.country, shippingRegionEvent.country)
                addEq(regions.stateOrProvince, shippingRegionEvent.stateOrProvince!!)
            }.uniqueResult()!!
            assertThat(dbShippingRegion.country).isEqualTo(Country.USA)
            assertThat(dbShippingRegion.stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
        }
    }

    @Test
    fun `event consumer successfully replicates shipping region creation without stateOrProvince`() {
        val shippingRegionEvent = createShippingRegion(Country.LUX)

        transactor.callReplicaReadOnly { session ->
            val dbShippingRegion = session.createYawnCriteria(DbShippingRegionTable) { regions ->
                addEq(regions.country, shippingRegionEvent.country)
                addIsNull(regions.stateOrProvince)
            }.uniqueResult()!!
            assertThat(dbShippingRegion.country).isEqualTo(Country.LUX)
            assertThat(dbShippingRegion.stateOrProvince).isNull()
        }
    }

    private fun createShippingRegion(
        country: Country,
        stateOrProvince: StateOrProvince? = null,
    ): ShippingRegionEvent {
        return testSetupHelper.createShippingRegion(
            country = country,
            stateOrProvince = stateOrProvince,
        )
    }
}
