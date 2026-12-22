package com.faire.carts.replication

import com.faire.address.FaireEncodedH3Index
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.ExclusivityAgreementQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.`data`.ExclusivityAgreement
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ExclusivityAgreementEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `publish create and update events`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val now = clock.currentDateTime()
        val h3 = FaireEncodedH3Index("123")

        val event = testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = now.minusDays(1),
            endAt = now.plusDays(30),
            applicableGeoIndex = h3,
        )

        transactor.callReplicaReadOnly { session ->
            with(ExclusivityAgreementQueries.findByToken(session, event.token)) {
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(state).isEqualTo(ExclusivityAgreement.State.ACTIVE)
                assertThat(startAt).isEqualTo(now.minusDays(1))
                assertThat(endAt).isEqualTo(now.plusDays(30))
                assertThat(applicableGeoIndex).isEqualTo(h3.h3Index)
                assertThat(resolution).isEqualTo(event.resolution)
                assertThat(layers).isEqualTo(event.layers)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        testSetupHelper.updateExclusivityAgreement(event.token) { event ->
            event.copy(
                state = ExclusivityAgreement.State.PROCESSING_PAYMENTS,
                endAt = now.plusDays(60),
            )
        }

        transactor.callReplicaReadOnly { session ->
            with(ExclusivityAgreementQueries.findByToken(session, event.token)) {
                assertThat(state).isEqualTo(ExclusivityAgreement.State.PROCESSING_PAYMENTS)
                assertThat(endAt).isEqualTo(now.plusDays(60))
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }
}
