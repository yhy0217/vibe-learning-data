package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobHandlerScopedRunner
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ActionScopedSqlObservabilityModule
import com.faire.persistence.Id
import com.faire.persistence.QueryCountAtomicInteger
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullerService
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJobHandler
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlan
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlanGroup
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanProductPullTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @MiskTestModule
    val sqlObservabilityModule = ActionScopedSqlObservabilityModule()

    @Inject
    private lateinit var handler: ShopifyProductPullerJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var timestampIteratorManager: TimestampIteratorManager

    @Inject
    private lateinit var productPuller: ShopifyProductPullerService

    @Inject
    private lateinit var jobHandlerScopedRunner: JobHandlerScopedRunner

    @Inject
    private lateinit var queryCount: ActionScopedOptional<QueryCountAtomicInteger>

    @Inject
    private lateinit var refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
        posLinkId = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findByToken(session, posLinkToken).id
        }
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.PREORDER_APP)
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)
    }

    private fun countQueriesBeforeSellingPlanFetch(): Int {
        var queryCountAtFetch = 0
        sellingPlanGroupsGraphQLClient.onVariantGroupIdsFetch = { queryCountAtFetch = queryCount.getOrThrow().get() }
        try {
            posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
                jobHandlerScopedRunner.runWithContextSeed(
                    job = ShopifyProductPullerJob(identifierToken = posLinkToken),
                    handler = handler,
                ) {
                    productPuller.pullProductUpdates(
                        posLinkToken = posLinkToken,
                        posLinkId = posLinkId,
                        updatedAtMin = null,
                        cursor = null,
                    )
                }
            }
        } finally {
            sellingPlanGroupsGraphQLClient.onVariantGroupIdsFetch = null
        }
        return queryCountAtFetch
    }

    @Test
    fun `new products save selling plans and variant links`() {
        val first = shopifyClient.addProduct()
        val group = addGroup(setOf(first.id!!))

        pull()

        assertThat(memberships(first.variants.map { it.id!!.toString() }))
            .containsExactlyInAnyOrderEntriesOf(first.variants.associate { it.id!!.toString() to group.id.toString() })
        assertThat(first.variants.flatMap { variant -> helper.findSellingPlanRefetchRequestsForOption(posLinkId, variant.id!!.toString()) }).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.findByExternalIds(session, posLinkId, setOf(ExternalSellingPlanGroupId(group.id.toString()))).single()
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().externalId)
                .isEqualTo(group.plans.single().id.toString())
        }
    }

    @Test
    fun `repeat pull of unchanged products does not refetch selling plans`() {
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))
        pull()
        val fetchCalls = sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()

        pull()
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(fetchCalls)
        assertThat(memberships(product.variants.map { it.id!!.toString() }))
            .containsExactlyInAnyOrderEntriesOf(product.variants.associate { it.id!!.toString() to group.id.toString() })
    }

    @Test
    fun `new product added to an existing group reuses the group and plan rows`() {
        val first = shopifyClient.addProduct()
        val group = addGroup(setOf(first.id!!))
        pull()
        val originalRowIds = groupAndPlanRowIds(group.id.toString())
        val second = shopifyClient.addProduct()
        group.productIds.add(second.id!!)

        pull()

        assertThat(groupAndPlanRowIds(group.id.toString())).isEqualTo(originalRowIds)
        assertThat(memberships(first.variants.map { it.id!!.toString() }))
            .containsExactlyInAnyOrderEntriesOf(first.variants.associate { it.id!!.toString() to group.id.toString() })
        assertThat(memberships(second.variants.map { it.id!!.toString() }))
            .containsExactlyInAnyOrderEntriesOf(second.variants.associate { it.id!!.toString() to group.id.toString() })
    }

    @Test
    fun `pull links only the new variant and leaves existing variant links unchanged`() {
        val original = shopifyClient.addProduct()
        val oldGroup = addGroup(setOf(original.id!!))
        pull()
        oldGroup.productIds.clear()
        oldGroup.optionIds.addAll(original.variants.map { it.id!! })
        sellingPlanGroupsGraphQLClient.groupIdsOmittedFromDetails.add(oldGroup.id)
        val newGroup = addGroup(setOf(original.id!!))
        val updated = shopifyClient.updateProduct(
            original.copy(variants = original.variants + ShopifyProductVariant(title = "New", option1 = "New")),
        )

        pull()

        val oldOptionIds = original.variants.map { it.id!!.toString() }
        val newOptionId = updated.variants.single { it.id !in original.variants.map { option -> option.id } }.id!!.toString()
        assertThat(memberships(oldOptionIds)).containsExactlyInAnyOrderEntriesOf(oldOptionIds.associateWith { oldGroup.id.toString() })
        assertThat(memberships(listOf(newOptionId))).containsEntry(newOptionId, newGroup.id.toString())
    }

    @Test
    fun `selecting new variants has constant query cost as existing product count grows`() {
        val original = shopifyClient.addProduct()
        pull()
        shopifyClient.updateProduct(
            original.copy(variants = original.variants + ShopifyProductVariant(title = "New", option1 = "New")),
        )

        val singleProductQueryCount = countQueriesBeforeSellingPlanFetch()

        val addedProducts = List(3) { shopifyClient.addProduct() }
        pull()
        val addedProduct = addedProducts.first()
        shopifyClient.updateProduct(
            addedProduct.copy(variants = addedProduct.variants + ShopifyProductVariant(title = "New", option1 = "New")),
        )

        val multipleProductsQueryCount = countQueriesBeforeSellingPlanFetch()

        assertThat(singleProductQueryCount).isPositive()
        assertThat(multipleProductsQueryCount).isEqualTo(singleProductQueryCount)
    }

    @Test
    fun `soft-deleted variants are fetched and their group product options replaced while active variants are not refetched`() {
        val original = shopifyClient.addProduct()
        val activeVariantId = original.variants.single().id!!
        val activeGroup = addGroup(setOf())
        activeGroup.optionIds.add(activeVariantId)
        pull()
        val updated = shopifyClient.updateProduct(
            original.copy(variants = original.variants + ShopifyProductVariant(title = "New", option1 = "New")),
        )
        val deletedVariantId = updated.variants.single { it.id != activeVariantId }.id!!
        pull()
        transactor.callPrimary { session ->
            val dbOption = PosProductOptionQueries.singleByExternalId(session, posLinkId, deletedVariantId.toString())
            dbOption.delete()
            session.update(dbOption)
        }
        val newGroup = addGroup(setOf())
        newGroup.optionIds.add(deletedVariantId)
        sellingPlanGroupsGraphQLClient.groupIdsOmittedFromDetails.add(activeGroup.id)

        pull()

        assertThat(memberships(listOf(activeVariantId.toString(), deletedVariantId.toString())))
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    activeVariantId.toString() to activeGroup.id.toString(),
                    deletedVariantId.toString() to newGroup.id.toString(),
                ),
            )
    }

    @Test
    fun `relisted product refetches and replaces its group product options`() {
        val product = shopifyClient.addProduct()
        val variantId = product.variants.single().id!!.toString()
        val oldGroup = addGroup(setOf(product.id!!))
        pull()
        shopifyClient.unlistProduct(product.id!!)
        pull()
        oldGroup.productIds.remove(product.id!!)
        val newGroup = addGroup(setOf(product.id!!))
        shopifyClient.listProduct(product.id!!)

        pull()

        assertThat(memberships(listOf(variantId))).containsExactlyEntriesOf(mapOf(variantId to newGroup.id.toString()))
    }

    @Test
    fun `relisted product removed from every group while unlisted has no group product options`() {
        val product = shopifyClient.addProduct()
        val variantId = product.variants.single().id!!.toString()
        val oldGroup = addGroup(setOf(product.id!!))
        pull()
        shopifyClient.unlistProduct(product.id!!)
        pull()
        oldGroup.productIds.remove(product.id!!)
        shopifyClient.listProduct(product.id!!)

        pull()

        assertThat(memberships(listOf(variantId))).isEmpty()
    }

    @Test
    fun `brand without the preorder app signal makes no selling plan request and persists no group`() {
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.TAGS)
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))

        pull()

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        assertGroupMissing(group.id.toString())
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, product.variants.single().id!!.toString())).isEmpty()
    }

    @Test
    fun `a brand link that is still linking fetches selling plans without preorder sync with selling plans selected`() {
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.TAGS)
        helper.moveBrandLinkToLinking(posLinkId)
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))

        pull()

        val variantId = product.variants.single().id!!.toString()
        assertThat(memberships(listOf(variantId))).isEqualTo(mapOf(variantId to group.id.toString()))
    }

    @Test
    fun `unpublished products do not fetch selling plans or create local rows`() {
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))
        shopifyClient.unlistProduct(product.id!!)

        pull()

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        assertGroupMissing(group.id.toString())
        transactor.callPrimaryReadOnly { session ->
            assertThat(PosProductQueries.singleOrNullByExternalId(session, posLinkId, product.id!!.toString())).isNull()
        }
    }

    @Test
    fun `variant is saved without a link to a group missing from the group details`() {
        val product = shopifyClient.addProduct()
        val presentGroup = addGroup(setOf(product.id!!))
        val missingGroup = addGroup(setOf(product.id!!))
        sellingPlanGroupsGraphQLClient.groupIdsOmittedFromDetails.add(missingGroup.id)

        pull()

        transactor.callPrimaryReadOnly { session ->
            assertThat(PosProductQueries.singleOrNullByExternalId(session, posLinkId, product.id!!.toString())).isNotNull()
        }
        assertGroupMissing(missingGroup.id.toString())
        val variantId = product.variants.single().id!!.toString()
        assertThat(memberships(listOf(variantId))).isEqualTo(mapOf(variantId to presentGroup.id.toString()))
    }

    @Test
    fun `api failure while fetching selling plans saves the chunk without selling plans and advances the watermark`() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")

        assertChunkSavedWithoutSellingPlans()
    }

    @Test
    fun `graphql error while fetching selling plans saves the chunk without selling plans and advances the watermark`() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch =
            FakeGraphQLKtorClient.FakeGraphQLSimpleError("Selling plan query failed")

        assertChunkSavedWithoutSellingPlans()
    }

    private fun assertChunkSavedWithoutSellingPlans() {
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))
        val job = ShopifyProductPullerJob(identifierToken = posLinkToken)
        val before = timestampIteratorManager.getNextMinTime(job, ShopifyProductPullerConfig.uniqueIdentifierName)

        pull()

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to fetch Shopify selling plans for new variants")).isTrue()
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(1)
        assertGroupMissing(group.id.toString())
        val variantId = product.variants.single().id!!.toString()
        transactor.callPrimaryReadOnly { session ->
            assertThat(PosProductQueries.singleOrNullByExternalId(session, posLinkId, product.id!!.toString())).isNotNull()
            assertThat(PosProductOptionQueries.findIdsByExternalIds(session, posLinkId, listOf(variantId))).hasSize(1)
        }
        assertThat(memberships(listOf(variantId))).isEmpty()
        assertThat(timestampIteratorManager.getNextMinTime(job, ShopifyProductPullerConfig.uniqueIdentifierName))
            .isNotEqualTo(before)
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId).single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(0)
            assertThat(lastFailure).isNotBlank()
        }
    }

    @Test
    fun `a failed fetch records refetch requests only for the published products of the chunk`() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        val published = shopifyClient.addProduct()
        val unpublished = shopifyClient.addProduct()
        shopifyClient.unlistProduct(unpublished.id!!)

        pull()

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to fetch Shopify selling plans for new variants")).isTrue()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, published.variants.single().id!!.toString())).hasSize(1)
        transactor.callPrimaryReadOnly { session ->
            val unpublishedVariantId = unpublished.variants.single().id!!.toString()
            assertThat(PosProductOptionQueries.findIdsByExternalIds(session, posLinkId, listOf(unpublishedVariantId))).isEmpty()
        }
    }

    @Test
    fun `a relisted product whose fetch fails gets a refetch request and keeps its old group product options`() {
        val product = shopifyClient.addProduct()
        val variantId = product.variants.single().id!!.toString()
        val group = addGroup(setOf(product.id!!))
        pull()
        shopifyClient.unlistProduct(product.id!!)
        pull()
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        shopifyClient.listProduct(product.id!!)

        pull()

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to fetch Shopify selling plans for new variants")).isTrue()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId).map { request -> request.status })
            .containsExactly(ShopifySellingPlanRefetchRequestStatus.PENDING)
        assertThat(memberships(listOf(variantId))).containsExactlyEntriesOf(mapOf(variantId to group.id.toString()))
    }

    @Test
    fun `a second failed fetch while a refetch request is pending keeps one request`() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        val product = shopifyClient.addProduct()
        val variantId = product.variants.single().id!!.toString()
        pull()

        relistProduct(product.id!!)

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(2)
        assertThat(TestErrorAppender.removeMessagesContaining("Failed to fetch Shopify selling plans for new variants")).isTrue()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId).map { request -> request.status })
            .containsExactly(ShopifySellingPlanRefetchRequestStatus.PENDING)
    }

    @Test
    fun `a failed fetch after the previous refetch request succeeded starts a new request`() {
        sellingPlanGroupsGraphQLClient.throwOnVariantGroupIdsFetch = IllegalStateException("Selling plan fetch failed")
        val product = shopifyClient.addProduct()
        val variantId = product.variants.single().id!!.toString()
        pull()
        transactor.callPrimary { session ->
            refetchRequestPersistor.markSucceeded(session, setOf(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId).single().id))
        }

        relistProduct(product.id!!)

        assertThat(TestErrorAppender.removeMessagesContaining("Failed to fetch Shopify selling plans for new variants")).isTrue()
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, variantId).map { request -> request.status }).containsExactly(
            ShopifySellingPlanRefetchRequestStatus.SUCCEEDED,
            ShopifySellingPlanRefetchRequestStatus.PENDING,
        )
    }

    private fun relistProduct(productId: Long) {
        shopifyClient.unlistProduct(productId)
        pull()
        shopifyClient.listProduct(productId)
        pull()
    }

    @Test
    fun `a group removed locally after Shopify still lists it is not restored by the product pull or linked`() {
        val first = shopifyClient.addProduct()
        val group = addGroup(setOf(first.id!!))
        pull()
        transactor.callPrimary { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalIdForUpdate(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(group.id.toString()),
            )!!
            dbSellingPlanGroup.deleted = true
            session.update(dbSellingPlanGroup)
        }
        val second = shopifyClient.addProduct()
        group.productIds.add(second.id!!)

        pull()

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkId,
                externalId = ExternalSellingPlanGroupId(group.id.toString()),
            )!!
            assertThat(dbSellingPlanGroup.deleted).isTrue()
        }
        assertThat(memberships(second.variants.map { it.id!!.toString() })).isEmpty()
    }

    @Test
    fun `no active brand prevents selling plan fetch while ordinary product pull still works`() {
        val product = shopifyClient.addProduct()
        val group = addGroup(setOf(product.id!!))
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        pull()

        assertThat(TestErrorAppender.removeMessagesContaining("Could not find Faire brand currency")).isTrue()

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        assertGroupMissing(group.id.toString())
        transactor.callPrimaryReadOnly { session ->
            assertThat(PosProductQueries.singleOrNullByExternalId(session, posLinkId, product.id!!.toString())).isNotNull()
        }
    }

    private fun pull() {
        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(ShopifyProductPullerJob(identifierToken = posLinkToken))
        }
    }

    private fun addGroup(productIds: Set<Long>): SellingPlanGroup {
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(),
            productIds = productIds,
        )
        group.plans.add(SellingPlan(group.id, "Plan", "PRE_ORDER", "ASAP", null))
        return group
    }

    private fun memberships(optionExternalIds: List<String>): Map<String, String> {
        return transactor.callPrimaryReadOnly { session ->
            val optionIds = PosProductOptionQueries.findIdsByExternalIds(session, posLinkId, optionExternalIds).toSet()
            ShopifySellingPlanGroupProductOptionQueries.findByPosProductOptionIds(session, optionIds)
                .associate { dbLink -> dbLink.posProductOption.external_id to dbLink.sellingPlanGroup.externalId }
        }
    }

    private fun groupAndPlanRowIds(externalId: String): Pair<Id<DbShopifySellingPlanGroup>, Id<DbShopifySellingPlan>> {
        return transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.findByExternalIds(session, posLinkId, setOf(ExternalSellingPlanGroupId(externalId))).single()
            dbSellingPlanGroup.id to ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id).single().id
        }
    }

    private fun assertGroupMissing(externalId: String) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(externalId))).isNull()
        }
    }
}
