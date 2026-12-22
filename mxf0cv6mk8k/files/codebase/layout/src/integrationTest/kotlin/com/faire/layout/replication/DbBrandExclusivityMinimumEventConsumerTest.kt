package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandExclusivityMinimum
import com.faire.layout.persistence.DbBrandExclusivityMinimumTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class DbBrandExclusivityMinimumEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `event is consumed correctly when exclusivity is enabled`() {
        val brand = testSetupHelper.createBrand()
        val expectedLatestExclusivityOptInAt = clock.currentDateTime()

        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 10L,
                brandToken = brand.token,
                amountMinor = 2000_00L,
                currency = "USD",
                brandExclusivityEnabled = true,
                globalExclusivityThresholdEnabled = true,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = expectedLatestExclusivityOptInAt,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val entity = findByBrandToken(session, brand.token)!!

            with(entity) {
                assertThat(sourceVersion).isEqualTo(10L)
                assertThat(amountMinor).isEqualTo(2000_00L)
                assertThat(brandExclusivityEnabled).isTrue()
                assertThat(globalExclusivityThresholdEnabled).isTrue()
                assertThat(exclusivityRequestsEnabled).isFalse()
                assertThat(latestExclusivityOptInAt).isEqualTo(expectedLatestExclusivityOptInAt)
            }
        }
    }

    @Test
    fun `event is consumed correctly when the brand has opted out of exclusivity`() {
        val brand = testSetupHelper.createBrand()

        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 10L,
                brandToken = brand.token,
                amountMinor = null,
                currency = null,
                brandExclusivityEnabled = false,
                globalExclusivityThresholdEnabled = false,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = null,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val entity = findByBrandToken(session, brand.token)!!

            assertThat(entity.brandExclusivityEnabled).isFalse()
        }
    }

    @Test
    fun `republishing with a higher version updates the existing row`() {
        val brand = testSetupHelper.createBrand()

        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 10L,
                brandToken = brand.token,
                amountMinor = 2000_00L,
                currency = "USD",
                brandExclusivityEnabled = true,
                globalExclusivityThresholdEnabled = true,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = clock.currentDateTime(),
            ),
        )

        eventBus.simulatePublish(
            BrandExclusivityMinimumEvent(
                version = 20L,
                brandToken = brand.token,
                amountMinor = null,
                currency = null,
                brandExclusivityEnabled = false,
                globalExclusivityThresholdEnabled = false,
                exclusivityRequestsEnabled = false,
                latestExclusivityOptInAt = null,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val entities = session.createYawnCriteria(DbBrandExclusivityMinimumTable) { row ->
                addEq(row.brandToken, brand.token)
            }.list()

            assertThat(entities).hasSize(1)
            with(entities.single()) {
                assertThat(sourceVersion).isEqualTo(20L)
                assertThat(brandExclusivityEnabled).isFalse()
            }
        }
    }

    private fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBrandExclusivityMinimum? {
        return session.createYawnCriteria(DbBrandExclusivityMinimumTable) { row ->
            addEq(row.brandToken, brandToken)
        }.uniqueResult()
    }
}
