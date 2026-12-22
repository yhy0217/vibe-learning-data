package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlan
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val GROUP_MISSING_IN_SHOPIFY = "999"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPullAllSellingPlanGroupsJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifyPullAllSellingPlanGroupsJobHandler

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
    }

    @Test
    fun `pull-all links stored groups' products, removes groups gone from Shopify and creates groups only in Shopify`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        helper.createProduct(posLinkId, "200", setOf("201"))
        val storedGroup = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        val shopifyOnlyGroup = helper.addSellingPlanGroupOnShopify(productIds = setOf(200))
        shopifyOnlyGroup.plans.clear()
        shopifyOnlyGroup.plans.add(SellingPlan(shopifyOnlyGroup.id, "Plan", "PRE_ORDER", "ASAP", null))
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf(storedGroup.id.toString(), GROUP_MISSING_IN_SHOPIFY))
        jobPublisher.runJobs(true)

        jobPublisher.publish(ShopifyPullAllSellingPlanGroupsJob(posLinkToken = posLinkToken))
        clock.advance(Duration.ofMinutes(1))
        jobPublisher.processDelayedJobs()

        assertThat(helper.linkedOptionExternalIds(posLinkId, storedGroup.id.toString()))
            .containsExactlyInAnyOrder("101", "102")
        assertThat(helper.findGroup(posLinkId, GROUP_MISSING_IN_SHOPIFY)!!.deleted).isTrue()
        assertThat(helper.findGroup(posLinkId, shopifyOnlyGroup.id.toString())!!.deleted).isFalse()
        assertThat(helper.linkedOptionExternalIds(posLinkId, shopifyOnlyGroup.id.toString())).containsExactly("201")
    }

    @Test
    fun `a brand with selling plan sync off skips and publishes neither child`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        val run = posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(ShopifyPullAllSellingPlanGroupsJob(posLinkToken = posLinkToken))
        }

        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.publishedJobsCount(ShopifyPullNewSellingPlanGroupsJob::class.java)).isEqualTo(0)
        assertThat(jobPublisher.publishedJobsCount(ShopifyPullExistingSellingPlanGroupsJob::class.java)).isEqualTo(0)
        assertThat(sellingPlanGroupsGraphQLClient.groupListFetchCalls.get()).isEqualTo(0)
    }
}
