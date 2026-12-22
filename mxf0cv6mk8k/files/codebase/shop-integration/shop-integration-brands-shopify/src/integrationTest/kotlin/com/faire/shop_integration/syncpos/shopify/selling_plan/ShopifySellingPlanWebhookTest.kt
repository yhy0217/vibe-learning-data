package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toDateTime
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifySellingPlanGroupWebhookBody
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhooks
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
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
internal class ShopifySellingPlanWebhookTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var productPuller: ShopifyProductPullerJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var pullerHandler: ShopifySellingPlanGroupPullerJobHandler

    @Inject
    private lateinit var removeHandler: ShopifyWebhookSellingPlanGroupRemoveJobHandler

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
        posLinkId = transactor.callPrimaryReadOnly { PosLinkQueries.findByToken(it, posLinkToken).id }
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.PREORDER_APP)
    }

    @Test
    fun `a delete webhook removes the selling plan group`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()

        deleteWebhook(sellingPlanGroup)

        assertDeleted(sellingPlanGroup.id.toString())
        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()))
            .containsExactlyInAnyOrderElementsOf(sellingPlanGroup.productIds.map { productId -> productId.toString() })
    }

    @Test
    fun `a pending pull after a delete webhook keeps the selling plan group deleted`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()
        val scheduledAt = clock.currentInstant().plusSeconds(10)
        jobPublisher.delayedPublish(
            ShopifySellingPlanGroupPullerJob(
                posLinkToken = posLinkToken,
                sellingPlanGroupExternalId = ExternalSellingPlanGroupId(sellingPlanGroup.id.toString()),
            ),
            scheduledAt.toDateTime(),
        )

        deleteWebhook(sellingPlanGroup, runDelayedJobs = true)

        assertDeleted(sellingPlanGroup.id.toString())
        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()))
            .containsExactlyInAnyOrderElementsOf(sellingPlanGroup.productIds.map { productId -> productId.toString() })
    }

    @Test
    fun `a delete webhook that arrives during a selling plan group pull runs at once and the pull does not restore the selling plan group`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()
        val removeJob = ShopifyWebhookSellingPlanGroupRemoveJob(
            merchantId = PosTestDefaults.MERCHANT_ID,
            event = ShopifySellingPlanGroupWebhookBody(id = sellingPlanGroup.id),
            app = null,
        )
        var removeRunDuringPull: JobRun? = null
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            sellingPlanGroupsGraphQLClient.remove(PosTestDefaults.MERCHANT_ID, sellingPlanGroup.id)
            removeRunDuringPull = removeHandler.handle(removeJob)
        }

        val pullRun = posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            pullerHandler.handleInTokenScope(
                ShopifySellingPlanGroupPullerJob(
                    posLinkToken = posLinkToken,
                    sellingPlanGroupExternalId = ExternalSellingPlanGroupId(sellingPlanGroup.id.toString()),
                ),
            )
        }

        assertThat(removeRunDuringPull!!.state).isEqualTo(RunState.DONE)
        assertThat(pullRun.state).isEqualTo(RunState.DONE)
        assertDeleted(sellingPlanGroup.id.toString())
        assertThat(helper.findSellingPlansUpdatedProductExternalIds(jobPublisher.takePublishedJobs<PosSyncEventJob>()))
            .containsExactlyInAnyOrderElementsOf(sellingPlanGroup.productIds.map { productId -> productId.toString() })
    }

    @Test
    fun `with selling plan sync off a delete webhook leaves the selling plan group not deleted`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        deleteWebhook(sellingPlanGroup)

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(sellingPlanGroup.id.toString()))!!.deleted).isFalse()
        }
        assertThat(jobPublisher.takePublishedJobs<PosSyncEventJob>()).isEmpty()
    }

    @Test
    fun `a create webhook pulls the selling plan group`() {
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(PosTestDefaults.MERCHANT_ID, "Created", listOf())

        enqueue(ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUPS_CREATE_WEBHOOK, group.id)

        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.name).isEqualTo("Created")
    }

    @Test
    fun `an update webhook pulls the selling plan group`() {
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(PosTestDefaults.MERCHANT_ID, "Original", listOf())
        enqueue(ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUPS_CREATE_WEBHOOK, group.id)
        group.name = "Renamed"

        enqueue(ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUPS_UPDATE_WEBHOOK, group.id)

        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.name).isEqualTo("Renamed")
    }

    @Test
    fun `a create webhook pulls the selling plan group for a brand that has not selected preorder sync with selling plans`() {
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.TAGS)
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(PosTestDefaults.MERCHANT_ID, "Created", listOf())

        enqueue(ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUPS_CREATE_WEBHOOK, group.id)

        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.name).isEqualTo("Created")
    }

    @Test
    fun `a delete webhook removes the selling plan group for a brand that has not selected preorder sync with selling plans`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.TAGS)

        deleteWebhook(sellingPlanGroup)

        assertDeleted(sellingPlanGroup.id.toString())
    }

    private fun enqueue(topic: String, id: Long) {
        jobPublisher.runJobs(true)
        shopifyWebhookService.withWebhooks {
            shopifyWebhookService.enqueueWebhook(
                PosTestDefaults.MERCHANT_ID,
                topic,
                ShopifySellingPlanGroupWebhookBody(id = id, name = "Webhook header", merchantCode = "header-code", appId = "ignored"),
            )
        }
    }

    @Test
    fun `a delete webhook for a link with no active brand leaves the selling plan group and its product option links`() {
        val sellingPlanGroup = createSellingPlanGroupOnShopifyAndFaire()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, true)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        deleteWebhook(sellingPlanGroup)

        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(sellingPlanGroup.id.toString()))!!
            assertThat(dbSellingPlanGroup.deleted).isFalse()
            assertThat(ShopifySellingPlanGroupProductOptionQueries.findByGroupId(session, dbSellingPlanGroup.id)).isNotEmpty()
        }
        assertThat(jobPublisher.takePublishedJobs<PosSyncEventJob>()).isEmpty()
    }

    private fun createSellingPlanGroupOnShopifyAndFaire(): SellingPlanGroup {
        val product = shopifyClient.addProduct()
        val sellingPlanGroup = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(SellingPlan(1, "Plan", "PRE_ORDER", "ASAP", null)),
            productIds = setOf(product.id!!),
        )
        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            productPuller.handleInTokenScope(ShopifyProductPullerJob(identifierToken = posLinkToken))
        }
        jobPublisher.clearAllJobs()
        return sellingPlanGroup
    }

    private fun deleteWebhook(sellingPlanGroup: SellingPlanGroup, runDelayedJobs: Boolean = false) {
        sellingPlanGroupsGraphQLClient.remove(PosTestDefaults.MERCHANT_ID, sellingPlanGroup.id)
        jobPublisher.runJobs(true)
        shopifyWebhookService.withWebhooks(runDelayedJobs = runDelayedJobs) {
            shopifyWebhookService.enqueueWebhook(
                PosTestDefaults.MERCHANT_ID,
                ShopifyWebhooks.SHOPIFY_SELLING_PLAN_GROUPS_DELETE_WEBHOOK,
                ShopifySellingPlanGroupWebhookBody(id = sellingPlanGroup.id),
            )
        }
        jobPublisher.runJobs(false)
    }

    private fun assertDeleted(sellingPlanGroupExternalId: String) {
        transactor.callPrimaryReadOnly { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkId, ExternalSellingPlanGroupId(sellingPlanGroupExternalId))!!
            assertThat(dbSellingPlanGroup.deleted).isTrue()
            assertThat(ShopifySellingPlanQueries.findByGroupId(session, dbSellingPlanGroup.id)).allSatisfy { dbSellingPlan -> assertThat(dbSellingPlan.deleted).isTrue() }
            assertThat(ShopifySellingPlanGroupProductOptionQueries.findByGroupId(session, dbSellingPlanGroup.id)).isEmpty()
        }
    }
}
