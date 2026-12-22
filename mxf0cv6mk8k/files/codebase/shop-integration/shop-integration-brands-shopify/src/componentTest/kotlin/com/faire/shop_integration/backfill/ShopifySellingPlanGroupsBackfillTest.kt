package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OTHER_SHOP_ID = "other-pos-merchant-id"
private const val DISABLED_SEGMENT = "disabled"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanGroupsBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `wet run publishes a pull of all selling plan groups for a link with selling plan sync on`() {
        prepareJobAssertions()

        backfila.createWetRun<ShopifySellingPlanGroupsBackfill>(parameters = ShopifySellingPlanGroupsBackfill.Params())
            .execute()

        assertThat(publishedPosLinkTokenIds()).containsExactly(brandsPosTester.posLinkToken!!.id)
    }

    @Test
    fun `skips a link whose brand has selling plan sync off`() {
        val otherBrandsPosTester = buildOtherBrandsPosTester()
        disableSellingPlanSync(brandsPosTester)
        prepareJobAssertions()

        backfila.createWetRun<ShopifySellingPlanGroupsBackfill>(parameters = ShopifySellingPlanGroupsBackfill.Params())
            .execute()

        assertThat(publishedPosLinkTokenIds()).containsExactly(otherBrandsPosTester.posLinkToken!!.id)
    }

    @Test
    fun `only backfills the listed links when posLinkTokens is set`() {
        buildOtherBrandsPosTester()
        prepareJobAssertions()

        backfila.createWetRun<ShopifySellingPlanGroupsBackfill>(
            parameters = ShopifySellingPlanGroupsBackfill.Params(posLinkTokens = brandsPosTester.posLinkToken!!.id),
        ).execute()

        assertThat(publishedPosLinkTokenIds()).containsExactly(brandsPosTester.posLinkToken!!.id)
    }

    @Test
    fun `dry run publishes nothing`() {
        prepareJobAssertions()

        backfila.createDryRun<ShopifySellingPlanGroupsBackfill>(parameters = ShopifySellingPlanGroupsBackfill.Params())
            .execute()

        assertThat(publishedPosLinkTokenIds()).isEmpty()
    }

    private fun buildOtherBrandsPosTester(): BrandsPosTester {
        return shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOP_ID)
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    private fun disableSellingPlanSync(tester: BrandsPosTester) {
        settingsMutator.writeConfiguration(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110) {
            segments {
                testSegment(DISABLED_SEGMENT) { directValue = false }
                default { directValue = true }
            }
        }
        settingsMutator.override(
            identifier = tester.brandToken,
            setting = ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110,
            overrideBucketName = DISABLED_SEGMENT,
        )
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun publishedPosLinkTokenIds(): List<String> {
        return jobPublisher.takePublishedJobs<ShopifyPullAllSellingPlanGroupsJob>().map { job -> job.posLinkToken.id }
    }
}
