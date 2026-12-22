package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.ProtectedZipCodeQueries
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProtectedZipCodeEventConsumerTest {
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
        val event = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate(),
        )
        transactor.callReplicaReadOnly { session ->
            with(ProtectedZipCodeQueries.findByToken(session, event.token)) {
                assertThat(zipCode).isEqualTo("12345")
                assertThat(expiresAt).isNull()
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(version).isEqualTo(0L)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        testSetupHelper.updateProtectedZipCode(event.token) { event ->
            event.copy(
                zipCode = "54321",
                expiresAt = clock.currentDateTime(),
            )
        }

        transactor.callReplicaReadOnly { session ->
            with(ProtectedZipCodeQueries.findByToken(session, event.token)) {
                assertThat(zipCode).isEqualTo("54321")
                assertThat(expiresAt).isEqualTo(clock.currentDateTime())
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }

    @Test
    @RunJobs
    fun `ignore event with retailer token`() {
        val event = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate(),
            retailerToken = Token.generate(),
        )
        transactor.callReplicaReadOnly { session ->
            assertThat(ProtectedZipCodeQueries.findByTokenOrNull(session, event.token)).isNull()
        }
    }
}
