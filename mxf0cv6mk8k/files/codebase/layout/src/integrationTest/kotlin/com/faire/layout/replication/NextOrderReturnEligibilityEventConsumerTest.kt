package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.NextOrderReturnEligibilityQueries
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.persistence.Transactor
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class NextOrderReturnEligibilityEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing next order return eligibilities works correctly`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedBrandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            NextOrderReturnEligibility(
                version = 1,
                retailerToken = expectedRetailerToken,
                brandToken = expectedBrandToken,
                state = NextOrderReturnEligibility.State.ACTIVE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbEligibility = NextOrderReturnEligibilityQueries.singleOrNullByRetailerAndBrand(
                session,
                retailerToken = expectedRetailerToken,
                brandToken = expectedBrandToken,
            )!!
            with(dbEligibility) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(state).isEqualTo(NextOrderReturnEligibility.State.ACTIVE)
                assertThat(sourceVersion).isEqualTo(1)
            }

            assertThat(
                NextOrderReturnEligibilityQueries.retailerHasActiveNextOrderEligibility(session, expectedRetailerToken),
            ).isTrue()
        }

        eventBus.simulatePublish(
            NextOrderReturnEligibility(
                version = 2,
                retailerToken = expectedRetailerToken,
                brandToken = expectedBrandToken,
                state = NextOrderReturnEligibility.State.CLAIMED,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbEligibility = NextOrderReturnEligibilityQueries.singleOrNullByRetailerAndBrand(
                session,
                retailerToken = expectedRetailerToken,
                brandToken = expectedBrandToken,
            )!!
            with(dbEligibility) {
                assertThat(state).isEqualTo(NextOrderReturnEligibility.State.CLAIMED)
                assertThat(sourceVersion).isEqualTo(2)
            }

            assertThat(
                NextOrderReturnEligibilityQueries.retailerHasActiveNextOrderEligibility(session, expectedRetailerToken),
            ).isFalse()
        }
    }
}
