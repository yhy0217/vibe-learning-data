package com.faire.brand

import com.faire.brands.BrandWalkthroughEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbBrandWalkthroughTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class BrandWalkthroughEventsConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `upserting walkthroughs works correctly`() {
        val brandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            BrandWalkthroughEvent(
                brandToken = brandToken,
                version = 0L,
                completedAt = null,
            ),
        )

        transactor.callPrimaryReadOnly { session ->

            val dbBrandWalkthrough = session.createYawnCriteria(DbBrandWalkthroughTable) { row ->
                addEq(row.brandToken, brandToken)
            }.uniqueResult()
            assertThat(dbBrandWalkthrough).isNotNull()
            assertThat(dbBrandWalkthrough!!.completedAt).isNull()
        }

        val now = clock.currentDateTime()
        eventBus.simulatePublish(
            BrandWalkthroughEvent(
                brandToken = brandToken,
                version = 1L,
                completedAt = now,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandWalkthrough = session.createYawnCriteria(DbBrandWalkthroughTable) { row ->
                addEq(row.brandToken, brandToken)
            }.uniqueResult()
            assertThat(dbBrandWalkthrough).isNotNull()
            assertThat(dbBrandWalkthrough!!.completedAt).isEqualTo(now)
        }
    }
}
