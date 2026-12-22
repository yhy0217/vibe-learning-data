package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val PAGE_SIZE = 200
private val FULL_PAGE_PULL_DELAY: Duration = Duration.ofSeconds(800)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanGroupPagedPullServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var pagedPullService: ShopifySellingPlanGroupPagedPullService

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
        posLinkId = posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) { posLinkScoping.posLinkId }
        jobPublisher.immediatelyProcessJobsWithZeroDelay = false
    }

    @Test
    fun `existing groups page queues staggered pulls for this link's non-deleted groups only`() {
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf("b", "a", "c"))
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf("d"), deleted = true)
        helper.storeSellingPlanGroups(createOtherPosLinkId(), externalIds = listOf("e"))

        val result = publishExistingGroupsPage(cursor = null)

        assertThat(result).isNull()
        assertThat(queuedPullDelaysByExternalId()).containsExactly(
            "a" to Duration.ZERO,
            "b" to Duration.ofSeconds(4),
            "c" to Duration.ofSeconds(8),
        )
    }

    @Test
    fun `a full existing groups page returns its last external id and stagger, and the next page resumes after it`() {
        val externalIds = (1..PAGE_SIZE + 1).map { index -> "%03d".format(index) }
        helper.storeSellingPlanGroups(posLinkId, externalIds = externalIds)

        val firstPage = publishExistingGroupsPage(cursor = null)!!
        jobPublisher.clearDelayedJobQueue()
        val secondPage = publishExistingGroupsPage(cursor = ExternalSellingPlanGroupId(firstPage.nextCursor))

        assertThat(firstPage).isEqualTo(
            SellingPlanGroupPageResult(nextCursor = externalIds[PAGE_SIZE - 1], nextPullDelay = FULL_PAGE_PULL_DELAY),
        )
        assertThat(secondPage).isNull()
        assertThat(queuedPullDelaysByExternalId()).containsExactly(externalIds.last() to Duration.ZERO)
    }

    @Test
    fun `new groups page queues pulls only for listed groups without a non-deleted row on this link`() {
        val notStored = addShopifyGroup()
        val storedNonDeleted = addShopifyGroup()
        val storedDeleted = addShopifyGroup()
        val storedOnOtherLinkOnly = addShopifyGroup()
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf(storedNonDeleted))
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf(storedDeleted), deleted = true)
        helper.storeSellingPlanGroups(createOtherPosLinkId(), externalIds = listOf(storedOnOtherLinkOnly))

        val result = publishNewGroupsPage(cursor = null)

        assertThat(result).isNull()
        assertThat(queuedPullDelaysByExternalId().map { (externalId, _) -> externalId })
            .containsExactlyInAnyOrder(notStored, storedDeleted, storedOnOtherLinkOnly)
        assertThat(queuedPullDelaysByExternalId().map { (_, delay) -> delay })
            .containsExactly(Duration.ZERO, Duration.ofSeconds(4), Duration.ofSeconds(8))
    }

    @Test
    fun `a full new groups page returns the Shopify cursor and stagger, and the next page resumes from it`() {
        val externalIds = List(PAGE_SIZE + 1) { addShopifyGroup() }

        val firstPage = publishNewGroupsPage(cursor = null)!!
        jobPublisher.clearDelayedJobQueue()
        val secondPage = publishNewGroupsPage(cursor = firstPage.nextCursor)

        assertThat(firstPage.nextPullDelay).isEqualTo(FULL_PAGE_PULL_DELAY)
        assertThat(secondPage).isNull()
        assertThat(queuedPullDelaysByExternalId()).containsExactly(externalIds.last() to Duration.ZERO)
    }

    private fun publishExistingGroupsPage(cursor: ExternalSellingPlanGroupId?): SellingPlanGroupPageResult? {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            pagedPullService.publishPullsForNextExistingGroupsPage(
                posLinkToken = posLinkToken,
                lastFetchedExistingGroupCursor = cursor,
            )
        }
    }

    private fun publishNewGroupsPage(cursor: String?): SellingPlanGroupPageResult? {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            pagedPullService.publishPullsForNextNewGroupsPage(
                posLinkToken = posLinkToken,
                lastFetchedShopifyGroupCursor = cursor,
            )
        }
    }

    private fun queuedPullDelaysByExternalId(): List<Pair<String, Duration>> {
        val now = clock.currentDateTime()
        return jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()
            .sortedBy { it.publishAt }
            .map { delayedJob ->
                assertThat(delayedJob.job.posLinkToken).isEqualTo(posLinkToken)
                delayedJob.job.sellingPlanGroupExternalId.id to
                    Duration.ofMillis(delayedJob.publishAt.millis - now.millis)
            }
    }

    private fun addShopifyGroup(): String {
        return sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Group",
            plans = listOf(),
        ).id.toString()
    }

    private fun createOtherPosLinkId(): Id<DbPosLink> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            posLinkFactory.create(session, posType = dbPosLink.posType, linkingData = null).id
        }
    }
}
