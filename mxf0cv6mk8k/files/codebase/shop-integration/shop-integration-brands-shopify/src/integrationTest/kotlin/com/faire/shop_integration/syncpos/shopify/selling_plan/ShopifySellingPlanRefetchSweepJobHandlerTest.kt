package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanRefetchSweepJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifySellingPlanRefetchSweepJobHandler

    @Inject
    private lateinit var refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @BeforeEach
    fun setUp() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `each link with due requests gets one refetch job`() {
        val firstPosLink = createPosLink()
        val secondPosLink = createPosLink()
        recordFailedFetch(firstPosLink.id, setOf("101", "102"))
        recordFailedFetch(secondPosLink.id, setOf("201"))
        clock.advance(Duration.ofMinutes(30))

        assertThat(handle().state).isEqualTo(RunState.DONE)

        assertThat(jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>().map { job -> job.posLinkToken })
            .containsExactlyInAnyOrder(firstPosLink.token, secondPosLink.token)
    }

    @Test
    fun `links are taken oldest due request first`() {
        val newestPosLink = createPosLink()
        val oldestPosLink = createPosLink()
        val middlePosLink = createPosLink()
        recordFailedFetch(oldestPosLink.id, setOf("101"))
        clock.advance(Duration.ofMinutes(5))
        recordFailedFetch(middlePosLink.id, setOf("201"))
        clock.advance(Duration.ofMinutes(5))
        recordFailedFetch(newestPosLink.id, setOf("301"))
        clock.advance(Duration.ofMinutes(30))

        assertThat(findDuePosLinkTokens(maxResults = 3)).containsExactly(oldestPosLink.token, middlePosLink.token, newestPosLink.token)
        assertThat(findDuePosLinkTokens(maxResults = 1)).containsExactly(oldestPosLink.token)
    }

    @Test
    fun `no refetch job is published for requests that are not due or are finished`() {
        val finishedPosLink = createPosLink()
        val notDuePosLink = createPosLink()
        recordFailedFetch(finishedPosLink.id, setOf("201"))
        markAllSucceeded(finishedPosLink.id, setOf("201"))
        clock.advance(Duration.ofMinutes(30))
        recordFailedFetch(notDuePosLink.id, setOf("101"))
        clock.advance(Duration.ofMinutes(20))

        handle()

        assertThat(jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>()).isEmpty()
    }

    @Test
    fun `with no requests no refetch job is published`() {
        handle()

        assertThat(jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>()).isEmpty()
    }

    @Test
    fun `completed requests older than a year are deleted and newer or pending ones are kept`() {
        val posLink = createPosLink()
        recordFailedFetch(posLink.id, setOf("101", "102"))
        markAllSucceeded(posLink.id, setOf("101"))
        clock.advance(Duration.ofDays(2))
        recordFailedFetch(posLink.id, setOf("103"))
        markAllSucceeded(posLink.id, setOf("103"))
        clock.advance(Duration.ofDays(364))

        handle()

        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLink.id, "101")).isEmpty()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLink.id, "102").single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLink.id, "103").single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
    }

    private fun findDuePosLinkTokens(maxResults: Int): List<Token<RETAILER_POS_LINK>> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanRefetchRequestQueries.findDuePosLinkTokens(
                session = session,
                maxLastAttemptAtForDueRequestByAttemptCount = ShopifySellingPlanRefetchBackoffCalculator
                    .maxLastAttemptAtForDueRequestByAttemptCount(clock.currentInstant()),
                maxResults = maxResults,
            )
        }
    }

    private data class LocalPosLink(val id: Id<DbPosLink>, val token: Token<RETAILER_POS_LINK>)

    private fun createPosLink(): LocalPosLink {
        return transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            LocalPosLink(id = dbPosLink.id, token = dbPosLink.token)
        }
    }

    private fun recordFailedFetch(posLinkId: Id<DbPosLink>, variantExternalIds: Set<String>) {
        val optionIdsByExternalId = helper.createProduct(posLinkId, "p-${variantExternalIds.first()}", variantExternalIds)
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = optionIdsByExternalId.values.map { optionId -> session.load(optionId) },
                failure = IllegalStateException("Selling plan fetch failed"),
            )
        }
    }

    private fun markAllSucceeded(posLinkId: Id<DbPosLink>, variantExternalIds: Set<String>) {
        val refetchRequestIds = variantExternalIds.mapToSet { externalId ->
            helper.findSellingPlanRefetchRequestsForOption(posLinkId, externalId).single().id
        }
        transactor.callPrimary { session ->
            refetchRequestPersistor.markSucceeded(session = session, requestIds = refetchRequestIds)
        }
    }

    private fun handle(): JobRun = handler.handle(ShopifySellingPlanRefetchSweepJob())
}
