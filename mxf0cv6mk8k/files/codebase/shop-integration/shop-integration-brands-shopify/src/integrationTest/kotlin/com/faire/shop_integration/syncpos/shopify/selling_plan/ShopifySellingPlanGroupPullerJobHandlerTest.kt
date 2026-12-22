package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupPullerJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifySellingPlanGroupPullerJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.PREORDER_APP)
    }

    @Test
    fun `puller job fetches the selling plan group and its product options from Shopify`() {
        helper.createProduct(posLinkId, "100", setOf("101", "102"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))

        pullSellingPlanGroupFromShopify(group.id.toString())

        assertThat(helper.findGroup(posLinkId, group.id.toString())!!.name).isEqualTo("Preorder")
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactlyInAnyOrder("101", "102")
    }

    @Test
    fun `with selling plan sync off the job skips the fetch and creates no local header`() {
        val group = helper.addSellingPlanGroupOnShopify()
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        pullSellingPlanGroupFromShopify(group.id.toString())

        assertThat(sellingPlanGroupsGraphQLClient.groupFetchCalls.get()).isEqualTo(0)
        assertThat(helper.findGroup(posLinkId, group.id.toString())).isNull()
    }

    @Test
    fun `no active brand skips the fetch and creates no local header`() {
        val group = helper.addSellingPlanGroupOnShopify()
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)!!
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        pullSellingPlanGroupFromShopify(group.id.toString())

        assertThat(sellingPlanGroupsGraphQLClient.groupFetchCalls.get()).isEqualTo(0)
        assertThat(helper.findGroup(posLinkId, group.id.toString())).isNull()
    }

    @Test
    fun `a pull that finds its group changed is republished with a delay while the other pull of the group finishes`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        var concurrentRun: JobRun? = null
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            concurrentRun = pullSellingPlanGroupFromShopify(group.id.toString())
        }

        val firstRun = pullSellingPlanGroupFromShopify(group.id.toString())

        assertThat(concurrentRun!!.state).isEqualTo(RunState.DONE)
        assertThat(firstRun.state).isEqualTo(RunState.DONE)
        assertThat(helper.linkedOptionExternalIds(posLinkId, group.id.toString())).containsExactly("101")
        with(jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>().single()) {
            assertThat(job.sellingPlanGroupExternalId).isEqualTo(ExternalSellingPlanGroupId(group.id.toString()))
            assertThat(job.deferralCount).isEqualTo(1)
            assertThat(publishAt).isBetween(
                clock.currentDateTime().plusSeconds(30),
                clock.currentDateTime().plusSeconds(60),
            )
        }
    }

    @Test
    fun `a pull that finds its group changed after the deferral limit fails without republishing`() {
        helper.createProduct(posLinkId, "100", setOf("101"))
        val group = helper.addSellingPlanGroupOnShopify(productIds = setOf(100))
        sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = {
            sellingPlanGroupsGraphQLClient.onGetSellingPlanGroup = null
            pullSellingPlanGroupFromShopify(group.id.toString())
        }

        val run = pullSellingPlanGroupFromShopify(group.id.toString(), deferralCount = 10)

        assertThat(run.state).isEqualTo(RunState.ABORTED)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()).isEmpty()
        assertThat(TestErrorAppender.removeMessagesContaining("Gave up pulling Shopify selling plan group")).isTrue()
    }

    private fun pullSellingPlanGroupFromShopify(groupExternalId: String, deferralCount: Int = 0): JobRun {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(
                ShopifySellingPlanGroupPullerJob(
                    posLinkToken = posLinkToken,
                    sellingPlanGroupExternalId = ExternalSellingPlanGroupId(groupExternalId),
                    deferralCount = deferralCount,
                ),
            )
        }
    }
}
