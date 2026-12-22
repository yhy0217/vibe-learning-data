package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.GROW_WITH_FAIRE_ENROLMENT
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbGrowWithFaireEnrolmentTable
import com.faire.orders.events.GrowWithFaireEnrolmentEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.GROW_WITH_FAIRE)
internal class GrowWithFaireEnrolmentConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate grow with Faire enrolments`() {
        val now = clock.currentDateTime()

        val event = GrowWithFaireEnrolmentEvent(
            token = Token.generate<GROW_WITH_FAIRE_ENROLMENT>(),
            version = 3L,
            retailerToken = Token.generate<TokenType.RETAILER>(),
            active = true,
            targetSpendMinor = 10000L,
            currentSpendMinor = 5000L,
            periodStart = now.plusDays(1),
            periodEnd = now.plusMonths(1),
            enrolledAt = now.plusDays(1),
            lastTipSeen = "test",
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGrowWithFaireEnrolmentTable) { enrolment ->
                addEq(enrolment.token, event.token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(active).isEqualTo(event.active)
                assertThat(targetSpendMinor).isEqualTo(event.targetSpendMinor)
                assertThat(currentSpendMinor).isEqualTo(event.currentSpendMinor)
                assertThat(periodStart).isEqualTo(event.periodStart)
                assertThat(periodEnd).isEqualTo(event.periodEnd)
                assertThat(enrolledAt).isEqualTo(event.enrolledAt)
                assertThat(lastTipSeen).isEqualTo(event.lastTipSeen)
                assertThat(sourceVersion).isEqualTo(event.version)
                assertThat(createdAt).isEqualTo(now)
                assertThat(updatedAt).isEqualTo(now)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update grow with Faire enrolments`() {
        val now = clock.currentDateTime()

        val originalEvent = GrowWithFaireEnrolmentEvent(
            token = Token.generate<GROW_WITH_FAIRE_ENROLMENT>(),
            version = 3L,
            retailerToken = Token.generate<TokenType.RETAILER>(),
            active = true,
            targetSpendMinor = 10000L,
            currentSpendMinor = 5000L,
            periodStart = now.plusDays(1),
            periodEnd = now.plusMonths(1),
            enrolledAt = now.plusDays(1),
            lastTipSeen = null,
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 4L,
            active = false,
            currentSpendMinor = 8000L,
            lastTipSeen = "tip-1",
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGrowWithFaireEnrolmentTable) { enrolment ->
                addEq(enrolment.token, originalEvent.token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(active).isEqualTo(updatedEvent.active)
                assertThat(currentSpendMinor).isEqualTo(updatedEvent.currentSpendMinor)
                assertThat(lastTipSeen).isEqualTo(updatedEvent.lastTipSeen)
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }
}
