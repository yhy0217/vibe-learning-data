package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanRefetchRequestPersistorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var persistor: ShopifySellingPlanRefetchRequestPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var optionIds: Map<String, Id<DbPosProductOption>>

    @BeforeEach
    fun setUp() {
        posLinkId = helper.onboardSalesChannelBrand().posLinkId
        optionIds = helper.createProduct(posLinkId, "100", setOf("101", "102"))
    }

    @Test
    fun `recording a failed fetch creates one pending request per option at attempt zero`() {
        val failedAt = clock.currentInstant()

        recordFailedFetch(setOf("101", "102"), IllegalStateException("Shopify is down"))

        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(0)
            assertThat(lastAttemptAt).isEqualTo(failedAt)
            assertThat(lastFailure).isEqualTo("IllegalStateException: Shopify is down")
        }
        assertThat(requests("102")).hasSize(1)
    }

    @Test
    fun `recording again while a request is pending keeps one request`() {
        recordFailedFetch(setOf("101"), IllegalStateException("first"))
        clock.advance(Duration.ofMinutes(5))

        recordFailedFetch(setOf("101"), IllegalStateException("second"))

        assertThat(requests("101").single().lastFailure).isEqualTo("IllegalStateException: first")
    }

    @Test
    fun `recording the same option twice in one call creates one pending request`() {
        transactor.callPrimary { session ->
            val dbProductOption = session.load(optionIds.getValue("101"))
            persistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = listOf(dbProductOption, dbProductOption),
                failure = IllegalStateException("Shopify is down"),
            )
        }

        assertThat(requests("101")).hasSize(1)
    }

    @Test
    fun `recording after the previous request finished starts a new request`() {
        recordFailedFetch(setOf("101"), IllegalStateException("first"))
        markSucceeded("101")

        recordFailedFetch(setOf("101"), IllegalStateException("second"))

        assertThat(requests("101").map { request -> request.status }).containsExactly(
            ShopifySellingPlanRefetchRequestStatus.SUCCEEDED,
            ShopifySellingPlanRefetchRequestStatus.PENDING,
        )
    }

    @Test
    fun `failed refetch attempts count up and the third one gives up`() {
        recordFailedFetch(setOf("101"), IllegalStateException("pull"))

        clock.advance(Duration.ofHours(1))
        recordRefetchAttemptFailure("101", IllegalStateException("refetch 1"))
        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(1)
            assertThat(lastAttemptAt).isEqualTo(clock.currentInstant())
            assertThat(lastFailure).isEqualTo("IllegalStateException: refetch 1")
        }

        recordRefetchAttemptFailure("101", IllegalStateException("refetch 2"))
        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(2)
        }

        recordRefetchAttemptFailure("101", IllegalStateException("refetch 3"))
        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.MAX_ATTEMPTS_REACHED)
            assertThat(attemptCount).isEqualTo(3)
        }
    }

    @Test
    fun `marking a request succeeded counts the attempt and keeps the last failure`() {
        recordFailedFetch(setOf("101"), IllegalStateException("pull"))
        clock.advance(Duration.ofHours(1))

        markSucceeded("101")

        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
            assertThat(attemptCount).isEqualTo(1)
            assertThat(lastAttemptAt).isEqualTo(clock.currentInstant())
            assertThat(lastFailure).isEqualTo("IllegalStateException: pull")
        }
    }

    @Test
    fun `marking the option deleted changes only the status`() {
        val failedAt = clock.currentInstant()
        recordFailedFetch(setOf("101"), IllegalStateException("pull"))
        clock.advance(Duration.ofHours(1))

        transactor.callPrimary { session ->
            persistor.markOptionDeleted(session, setOf(requests("101").single().id))
        }

        with(requests("101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.OPTION_DELETED)
            assertThat(attemptCount).isEqualTo(0)
            assertThat(lastAttemptAt).isEqualTo(failedAt)
        }
    }

    @Test
    fun `a finished request is left unchanged by later attempt failures, successes, and option deletions`() {
        recordFailedFetch(setOf("101"), IllegalStateException("pull"))
        clock.advance(Duration.ofHours(1))
        val requestId = pendingRequestId("101")
        markSucceeded("101")
        val finishedRequest = requests("101").single()
        clock.advance(Duration.ofHours(1))

        transactor.callPrimary { session ->
            persistor.recordRefetchAttemptFailure(session, setOf(requestId), IllegalStateException("late failure"))
            persistor.recordRefetchAttemptFailure(session, setOf(requestId), IllegalStateException("late failure"))
            persistor.markSucceeded(session, setOf(requestId))
            persistor.markOptionDeleted(session, setOf(requestId))
        }

        assertThat(requests("101").single()).isEqualTo(finishedRequest)
    }

    @Test
    fun `deleting completed requests removes only finished requests older than the cutoff, up to the cap`() {
        val moreOptionIds = helper.createProduct(posLinkId, "200", setOf("201", "202"))
        optionIds = optionIds + moreOptionIds
        recordFailedFetch(setOf("101", "102", "201"), IllegalStateException("pull"))
        markSucceeded("101")
        markSucceeded("102")
        markSucceeded("201")
        val cutoff = clock.currentInstant()
        clock.advance(Duration.ofDays(1))
        recordFailedFetch(setOf("202"), IllegalStateException("pull"))

        val firstRunDeleted = deleteCompletedBefore(cutoff, maxRows = 2)
        val secondRunDeleted = deleteCompletedBefore(cutoff, maxRows = 2)

        assertThat(firstRunDeleted).isEqualTo(2)
        assertThat(secondRunDeleted).isEqualTo(1)
        assertThat(listOf("101", "102", "201").flatMap { requests(it) }).isEmpty()
        assertThat(requests("202").single().status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
    }

    @Test
    fun `finished requests newer than the cutoff are kept`() {
        recordFailedFetch(setOf("101"), IllegalStateException("pull"))
        markSucceeded("101")

        val deleted = deleteCompletedBefore(clock.currentInstant() - Duration.ofSeconds(1), maxRows = 10)

        assertThat(deleted).isEqualTo(0)
        assertThat(requests("101")).hasSize(1)
    }

    private fun recordFailedFetch(optionExternalIds: Set<String>, failure: Throwable) {
        transactor.callPrimary { session ->
            persistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = optionExternalIds.map { optionExternalId -> session.load(optionIds.getValue(optionExternalId)) },
                failure = failure,
            )
        }
    }

    private fun recordRefetchAttemptFailure(optionExternalId: String, failure: Throwable) {
        transactor.callPrimary { session ->
            persistor.recordRefetchAttemptFailure(session, setOf(pendingRequestId(optionExternalId)), failure)
        }
    }

    private fun markSucceeded(optionExternalId: String) {
        transactor.callPrimary { session ->
            persistor.markSucceeded(session, setOf(pendingRequestId(optionExternalId)))
        }
    }

    private fun deleteCompletedBefore(cutoff: Instant, maxRows: Int): Int {
        return transactor.callPrimary { session ->
            persistor.deleteRequestsCompletedBefore(session, completedBefore = cutoff, maxRows = maxRows)
        }
    }

    private fun pendingRequestId(optionExternalId: String): Id<DbShopifySellingPlanRefetchRequest> {
        return requests(optionExternalId).single { request -> request.status == ShopifySellingPlanRefetchRequestStatus.PENDING }.id
    }

    private fun requests(optionExternalId: String): List<RefetchRequestRow> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShopifySellingPlanRefetchRequestTable) { requests ->
                addEq(requests.posProductOption.foreignKey, optionIds.getValue(optionExternalId))
                orderAsc(requests.id)
            }.list().map { dbRequest ->
                RefetchRequestRow(
                    id = dbRequest.id,
                    status = dbRequest.status,
                    attemptCount = dbRequest.attemptCount,
                    lastAttemptAt = dbRequest.lastAttemptAt,
                    lastFailure = dbRequest.lastFailure,
                )
            }
        }
    }

    private data class RefetchRequestRow(
        val id: Id<DbShopifySellingPlanRefetchRequest>,
        val status: ShopifySellingPlanRefetchRequestStatus,
        val attemptCount: Int,
        val lastAttemptAt: Instant,
        val lastFailure: String?,
    )
}
