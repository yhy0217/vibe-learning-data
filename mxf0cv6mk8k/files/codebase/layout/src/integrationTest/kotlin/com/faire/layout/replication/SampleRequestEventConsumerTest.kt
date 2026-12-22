package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbSampleRequestTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.samples.SampleRequestEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES)
internal class SampleRequestEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting sample request works correctly`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        val sampleToken = Token.generate<TokenType.SAMPLE_REQUEST>()

        val originalEvent = SampleRequestEvent(
            retailerToken = retailer.token,
            userToken = retailer.userToken,
            brandToken = brand.token,
            version = 1,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            token = sampleToken,
            state = SampleRequestEvent.State.NEW,
            deliveredAt = null,
            lovedIt = null,
        )

        eventBus.simulatePublish(originalEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbSampleRequest = session.createYawnCriteria(DbSampleRequestTable) { samples ->
                addEq(samples.token, sampleToken)
            }.uniqueResult()!!

            with(dbSampleRequest) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(state).isEqualTo(SampleRequestEvent.State.NEW)
                assertThat(version).isEqualTo(0L)
            }
        }

        val updatedEvent = originalEvent.copy(state = SampleRequestEvent.State.SHIPPED)
        eventBus.simulatePublish(updatedEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbSampleRequest = session.createYawnCriteria(DbSampleRequestTable) { samples ->
                addEq(samples.token, sampleToken)
            }.uniqueResult()!!

            with(dbSampleRequest) {
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(state).isEqualTo(SampleRequestEvent.State.SHIPPED)
                assertThat(version).isEqualTo(1)
            }
        }
    }

    @Test
    fun `created at is synced truncated to the second`() {
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()
        val createdAt = DateTime(2026, 9, 30, 23, 59, 59, 700, DateTimeZone.UTC)

        val event = SampleRequestEvent(
            retailerToken = retailer.token,
            userToken = retailer.userToken,
            brandToken = brand.token,
            version = 1,
            createdAt = createdAt,
            updatedAt = clock.currentDateTime(),
            token = Token.generate(),
            state = SampleRequestEvent.State.NEW,
            deliveredAt = null,
            lovedIt = null,
        )
        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            val dbSampleRequest = session.createYawnCriteria(DbSampleRequestTable) { samples ->
                addEq(samples.token, event.token)
            }.uniqueResult()!!

            assertThat(dbSampleRequest.createdAt!!.millis).isEqualTo(createdAt.withMillisOfSecond(0).millis)
        }
    }
}
