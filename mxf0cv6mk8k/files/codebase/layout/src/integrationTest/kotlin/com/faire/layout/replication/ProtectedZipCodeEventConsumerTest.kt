package com.faire.layout.replication

import com.faire.common.Token
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ProtectedZipCodeQueries
import com.faire.persistence.Transactor
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ProtectedZipCodeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `publish create and update events`() {
        val event = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate(),
        )
        transactor.callReplicaReadOnly { session ->
            val protectedZipCode = ProtectedZipCodeQueries.findByToken(session, event.token)
            with(protectedZipCode) {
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
            val protectedZipCode = ProtectedZipCodeQueries.findByToken(session, event.token)
            with(protectedZipCode) {
                assertThat(zipCode).isEqualTo("54321")
                assertThat(expiresAt).isEqualTo(clock.currentDateTime())
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(version).isEqualTo(1)
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ignore event with retailer token`() {
        val event = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate(),
            retailerToken = Token.generate(),
        )
        transactor.callReplicaReadOnly { session ->
            val protectedZipCode = ProtectedZipCodeQueries.findByTokenOrNull(session, event.token)
            assertThat(protectedZipCode).isNull()
        }
    }
}
