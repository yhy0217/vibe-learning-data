package com.faire.shop_integration.link

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class UpdateBrandSettingsOutOfStockPolicySyncTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder
            .get()
            .buildBrandTester()
    }

    @Test
    fun `outOfStockPolicySync is on for a newly linked brand`() {
        assertThat(brandsPosTester.getBrandSettings().outOfStockPolicySync).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.outOfStockPolicySync).isTrue()
            assertThat(dbBrandLink.outOfStockPolicySyncEnabledAt).isNotNull()
        }
    }

    @Test
    fun `enabling outOfStockPolicySync persists and stamps enabledAt`() {
        setOutOfStockPolicySync(false)
        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = settings.copy(outOfStockPolicySync = true)),
        )

        assertThat(brandsPosTester.getBrandSettings().outOfStockPolicySync).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.outOfStockPolicySync).isTrue()
            assertThat(dbBrandLink.outOfStockPolicySyncEnabledAt).isNotNull()
        }
    }

    @Test
    fun `disabling outOfStockPolicySync persists and clears enabledAt`() {
        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = settings.copy(outOfStockPolicySync = true)),
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(outOfStockPolicySync = false),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().outOfStockPolicySync).isFalse()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.outOfStockPolicySync).isFalse()
            assertThat(dbBrandLink.outOfStockPolicySyncEnabledAt).isNull()
        }
    }

    @Test
    fun `update request that omits outOfStockPolicySync leaves the stored preference unchanged`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(outOfStockPolicySync = true),
            ),
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    outOfStockPolicySync = null,
                    push_orders = true,
                ),
            ),
        )

        assertThat(brandsPosTester.getBrandSettings().outOfStockPolicySync).isTrue()
    }

    @Test
    fun `toggling outOfStockPolicySync does not publish an inventory resync`() {
        setOutOfStockPolicySync(false)
        brandsPosTester.toggleInventorySyncSetting(true)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(outOfStockPolicySync = true),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `enabling outOfStockPolicySync publishes a push of every stored product policy`() {
        setOutOfStockPolicySync(false)
        setOutOfStockPolicySync(true)

        val pushJob = jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>().single()
        assertThat(pushJob.brandLinkToken).isEqualTo(brandsPosTester.brandLinkToken)
    }

    @Test
    fun `saving outOfStockPolicySync while already enabled does not publish another push`() {
        setOutOfStockPolicySync(true)
        jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()

        setOutOfStockPolicySync(true)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `disabling outOfStockPolicySync does not publish a push`() {
        setOutOfStockPolicySync(true)
        jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()

        setOutOfStockPolicySync(false)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `enabling outOfStockPolicySync with the rollout flag off does not publish a push`() {
        setOutOfStockPolicySync(false)
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918, false)

        setOutOfStockPolicySync(true)

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    private fun setOutOfStockPolicySync(enabled: Boolean) {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(outOfStockPolicySync = enabled),
            ),
        )
    }
}
