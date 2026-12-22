package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Retailer.ReportedCreationTime.OPENING_SOON
import com.faire.proto.data.Retailer.ReportedCreationTime.STARTED_THIS_YEAR
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RetailerQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `findRetailerFirstOrderDatesAfter returns null firstOrderAt for a retailer with no orders`() {
        val retailer = testSetupHelper.createRetailer(firstOrderAt = null, lastOrderAt = null)

        transactor.callPrimaryReadOnly { session ->
            val (_, firstOrderAt) = RetailerQueries.findRetailerFirstOrderDatesAfter(session, after = null)
                .single { it.first == retailer.token }
            assertThat(firstOrderAt).isNull()
        }
    }

    @Test
    fun `findRetailerFirstOrderDatesAfter only returns retailers ordered after the given token`() {
        val retailers = List(2) { testSetupHelper.createRetailer() }.sortedBy { it.token }

        transactor.callPrimaryReadOnly { session ->
            val tokens = RetailerQueries.findRetailerFirstOrderDatesAfter(session, after = retailers.first().token)
                .map { it.first }
            assertThat(tokens).contains(retailers.last().token).doesNotContain(retailers.first().token)
        }
    }

    @Test
    fun `findRetailerFirstOrderDatesAfter returns firstOrderAt for a retailer with orders`() {
        val currentTime = clock.currentDateTime()
        val retailer = testSetupHelper.createRetailer(
            firstOrderAt = currentTime.minusDays(15),
            lastOrderAt = currentTime.minusDays(1),
        )

        transactor.callPrimaryReadOnly { session ->
            val (_, firstOrderAt) = RetailerQueries.findRetailerFirstOrderDatesAfter(session, after = null)
                .single { it.first == retailer.token }
            assertThat(firstOrderAt).isEqualTo(currentTime.minusDays(15))
        }
    }

    @Test
    fun `findOpeningSoonTokens includes an opening-soon retailer who signed up within the window`() {
        val retailer = testSetupHelper.createRetailer(
            reportedCreationTime = OPENING_SOON,
            createdAt = clock.currentDateTime().minusMonths(1),
        )

        transactor.callPrimaryReadOnly { session ->
            val tokens = RetailerQueries.findOpeningSoonTokens(session, signedUpSince = clock.currentDateTime().minusMonths(4))
            assertThat(tokens).contains(retailer.token)
        }
    }

    @Test
    fun `findOpeningSoonTokens excludes a non-opening-soon retailer`() {
        val retailer = testSetupHelper.createRetailer(reportedCreationTime = STARTED_THIS_YEAR)

        transactor.callPrimaryReadOnly { session ->
            val tokens = RetailerQueries.findOpeningSoonTokens(session, signedUpSince = clock.currentDateTime().minusMonths(4))
            assertThat(tokens).doesNotContain(retailer.token)
        }
    }

    @Test
    fun `findOpeningSoonTokens excludes an opening-soon retailer who signed up before the window`() {
        val retailer = testSetupHelper.createRetailer(
            reportedCreationTime = OPENING_SOON,
            createdAt = clock.currentDateTime().minusMonths(5),
        )

        transactor.callPrimaryReadOnly { session ->
            val tokens = RetailerQueries.findOpeningSoonTokens(session, signedUpSince = clock.currentDateTime().minusMonths(4))
            assertThat(tokens).doesNotContain(retailer.token)
        }
    }

    @Test
    fun `filterActiveSince includes a candidate retailer active via a brand visit only`() {
        val retailer = testSetupHelper.createRetailer()
        val since = clock.currentDateTime().minusHours(24)
        testSetupHelper.createRetailerBrandVisit(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            visitedAt = since.plusMinutes(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(retailer.token), since))
                .containsExactly(retailer.token)
        }
    }

    @Test
    fun `filterActiveSince includes a candidate retailer active via a product visit only`() {
        val retailer = testSetupHelper.createRetailer()
        val since = clock.currentDateTime().minusHours(24)
        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailer.token,
            productToken = Token.generate<PRODUCT>(),
            lastPerformedAt = since.plusMinutes(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(retailer.token), since))
                .containsExactly(retailer.token)
        }
    }

    @Test
    fun `filterActiveSince includes a candidate retailer active via a purchase only`() {
        val retailer = testSetupHelper.createRetailer()
        val since = clock.currentDateTime().minusHours(24)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            state = OrderItem.State.SHIPPED,
            now = since.plusMinutes(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(retailer.token), since))
                .containsExactly(retailer.token)
        }
    }

    @Test
    fun `filterActiveSince excludes a candidate retailer with no activity since the cutoff`() {
        val retailer = testSetupHelper.createRetailer()
        val since = clock.currentDateTime().minusHours(24)
        testSetupHelper.createRetailerBrandVisit(
            retailerToken = retailer.token,
            brandToken = Token.generate<BRAND>(),
            visitedAt = since.minusMinutes(1),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(retailer.token), since))
                .isEmpty()
        }
    }

    @Test
    fun `filterActiveSince excludes an active retailer not in the candidate set`() {
        val activeRetailer = testSetupHelper.createRetailer()
        val since = clock.currentDateTime().minusHours(24)
        testSetupHelper.createRetailerBrandVisit(
            retailerToken = activeRetailer.token,
            brandToken = Token.generate<BRAND>(),
            visitedAt = since.plusMinutes(1),
        )
        val candidateRetailer = testSetupHelper.createRetailer()

        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(candidateRetailer.token), since))
                .isEmpty()
        }
    }

    @Test
    fun `filterActiveSince returns an empty set for an empty candidate set`() {
        transactor.callPrimaryReadOnly { session ->
            assertThat(RetailerQueries.filterActiveSince(session, setOf(), clock.currentDateTime()))
                .isEmpty()
        }
    }
}
