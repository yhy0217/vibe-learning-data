package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJobHandler
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlan
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlanGroup
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val PULL_FAILURE_MESSAGE = "Failed to fetch Shopify selling plans for new variants"
private const val REFETCH_FAILURE_MESSAGE = "Failed to refetch Shopify selling plans for product options"
private const val REFETCH_BATCH_SIZE = 50
private const val FIRST_DUE_OPTION_EXTERNAL_ID = 900_000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanRefetchServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var refetchService: ShopifySellingPlanRefetchService

    @Inject
    private lateinit var refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor

    @Inject
    private lateinit var productPuller: ShopifyProductPullerJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.PREORDER_APP)
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `due options in one group are linked, marked succeeded, and their products are notified`() {
        val first = shopifyClient.addProduct()
        val second = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        val group = addGroup(productIds = setOf(first.id!!, second.id!!))
        clock.advance(Duration.ofMinutes(30))
        jobPublisher.clearAllJobs()
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)

        val hasMoreDueRequests = refetch()

        assertThat(hasMoreDueRequests).isFalse()
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(1)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString()))
            .containsExactlyInAnyOrder(variantId(first), variantId(second))
        assertThat(listOf(first, second).map { product -> helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single() })
            .allSatisfy { request ->
                assertThat(request.status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
                assertThat(request.attemptCount).isEqualTo(1)
                assertThat(request.lastAttemptAt).isEqualTo(clock.currentInstant())
            }
        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()).toSet())
            .containsExactlyInAnyOrder(first.id.toString(), second.id.toString())
    }

    @Test
    fun `a failed selling plans updated publish fails the refetch after it commits`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        val group = addGroup(productIds = setOf(product.id!!))
        clock.advance(Duration.ofMinutes(30))
        jobPublisher.clearAllJobs()
        jobPublisher.beforeNextPublish { throw IllegalStateException("Publish failed") }

        assertThatThrownBy { refetch() }.hasMessage("Publish failed")

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly(variantId(product))
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
    }

    @Test
    fun `an option now in no group loses its stale rows and its request succeeds`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        val group = addGroup(productIds = setOf(product.id!!))
        helper.createGroupLikeProductPull(posLinkId, group.id.toString())
        linkLocally(product, group)
        sellingPlanGroupsGraphQLClient.remove(PosTestDefaults.MERCHANT_ID, group.id)
        clock.advance(Duration.ofMinutes(30))
        jobPublisher.clearAllJobs()

        refetch()

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).isEmpty()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()).toSet())
            .containsExactly(product.id.toString())
    }

    @Test
    fun `an option Shopify no longer knows ends with no group product options and its request succeeds`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        val group = addGroup(productIds = setOf(product.id!!))
        helper.createGroupLikeProductPull(posLinkId, group.id.toString())
        linkLocally(product, group)
        shopifyClient.deleteProductVariants(product, product.variants.mapNotNullToSet { variant -> variant.id })
        clock.advance(Duration.ofMinutes(30))

        refetch()

        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).isEmpty()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
    }

    @Test
    fun `a request whose option was soft-deleted is marked option deleted without asking Shopify`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        transactor.callPrimary { session ->
            val dbProductOption = session.load(helper.optionId(posLinkId, variantId(product)))
            dbProductOption.delete()
            session.update(dbProductOption)
        }
        clock.advance(Duration.ofMinutes(30))
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)

        refetch()

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.OPTION_DELETED)
    }

    @Test
    fun `a failed refetch counts an attempt and the third one gives up`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")

        clock.advance(Duration.ofMinutes(30))
        refetch()
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(1)
            assertThat(lastAttemptAt).isEqualTo(clock.currentInstant())
            assertThat(lastFailure).isNotBlank()
        }

        clock.advance(Duration.ofHours(1))
        refetch()
        clock.advance(Duration.ofHours(2))
        refetch()
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)
        clock.advance(Duration.ofHours(4))
        refetch()

        assertThat(TestErrorAppender.removeMessagesContaining(REFETCH_FAILURE_MESSAGE)).isTrue()
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.MAX_ATTEMPTS_REACHED)
            assertThat(attemptCount).isEqualTo(3)
        }
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
    }

    @Test
    fun `a GraphQL error, such as a missing access scope, counts as a failed attempt`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch =
            FakeGraphQLKtorClient.FakeGraphQLSimpleError("Access denied for sellingPlanGroups field")
        clock.advance(Duration.ofMinutes(30))

        refetch()

        assertThat(TestErrorAppender.removeMessagesContaining(REFETCH_FAILURE_MESSAGE)).isTrue()
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(1)
        }
    }

    @Test
    fun `an unexpected fetch failure, such as a malformed variant id, counts as a failed attempt`() {
        val optionIdsByExternalId = helper.createProduct(posLinkId, "malformed-product", setOf("not-a-variant-id"))
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = optionIdsByExternalId.values.map { optionId -> session.load(optionId) },
                failure = IllegalStateException("Selling plan fetch failed"),
            )
        }
        clock.advance(Duration.ofMinutes(30))

        refetch()

        assertThat(TestErrorAppender.removeMessagesContaining(REFETCH_FAILURE_MESSAGE)).isTrue()
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, "not-a-variant-id").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(1)
            assertThat(lastFailure).isNotBlank()
        }
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
    }

    @Test
    fun `a request whose last attempt is too recent for its attempt count is left alone`() {
        val product = shopifyClient.addProduct()
        pullWithFailingSellingPlanFetch()
        val pulledAt = clock.currentInstant()
        clock.advance(Duration.ofMinutes(20))
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)

        refetch()

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId(product)).single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(0)
            assertThat(lastAttemptAt).isEqualTo(pulledAt)
        }
    }

    @Test
    fun `a due request on another link is left alone`() {
        val otherPosLinkId = transactor.callPrimary { session ->
            posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null).id
        }
        val otherOptionIds = helper.createProduct(otherPosLinkId, "900", setOf("901"))
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(otherPosLinkId),
                dbProductOptions = listOf(session.load(otherOptionIds.getValue("901"))),
                failure = IllegalStateException("Selling plan fetch failed"),
            )
        }
        clock.advance(Duration.ofHours(1))

        refetch()

        with(helper.findSellingPlanRefetchRequestsForOption(otherPosLinkId, "901").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(0)
        }
    }

    @Test
    fun `more due requests than the batch size are processed one batch at a time`() {
        val optionExternalIds = recordDueRefetchRequests(REFETCH_BATCH_SIZE + 1)

        val hasMoreDueRequests = refetch()

        assertThat(hasMoreDueRequests).isTrue()
        assertThat(refetchRequestStatuses(optionExternalIds).groupingBy { it }.eachCount())
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    ShopifySellingPlanRefetchRequestStatus.SUCCEEDED to REFETCH_BATCH_SIZE,
                    ShopifySellingPlanRefetchRequestStatus.PENDING to 1,
                ),
            )
    }

    private fun recordDueRefetchRequests(count: Int): List<String> {
        val optionExternalIds = List(count) { index -> (FIRST_DUE_OPTION_EXTERNAL_ID + index).toString() }
        val optionIdsByExternalId = helper.createProduct(posLinkId, "due-refetch-product", optionExternalIds.toSet())
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = optionIdsByExternalId.values.map { optionId -> session.load(optionId) },
                failure = IllegalStateException("Selling plan fetch failed"),
            )
        }
        clock.advance(Duration.ofMinutes(30))
        return optionExternalIds
    }

    private fun refetchRequestStatuses(optionExternalIds: List<String>): List<ShopifySellingPlanRefetchRequestStatus> {
        return optionExternalIds.map { optionExternalId ->
            helper.findSellingPlanRefetchRequestsForOption(posLinkId, optionExternalId).single().status
        }
    }

    private fun pullWithFailingSellingPlanFetch() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            productPuller.handleInTokenScope(ShopifyProductPullerJob(identifierToken = posLinkToken))
        }
        assertThat(TestErrorAppender.removeMessagesContaining(PULL_FAILURE_MESSAGE)).isTrue()
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = null
    }

    private fun refetch(): Boolean {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            refetchService.refetchSellingPlansForDueRequests()
        }
    }

    private fun addGroup(productIds: Set<Long>): SellingPlanGroup {
        return sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(SellingPlan(1, "Plan", "PRE_ORDER", "ASAP", null)),
            productIds = productIds,
        )
    }

    private fun linkLocally(product: ShopifyProduct, group: SellingPlanGroup) {
        helper.linkOptionLikeProductPull(posLinkId, helper.optionId(posLinkId, variantId(product)), group.id.toString())
    }

    private fun variantId(product: ShopifyProduct): String = product.variants.single().id!!.toString()
}
