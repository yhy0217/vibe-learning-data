package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.NoopJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.data.BlacklistRequest.BlacklistAction
import com.faire.proto.data.Brand
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_BLACKLISTED
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_REJECTED_FOR_FRAUD
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelUnlinkPublisherTest {
    private val jobPublisher = NoopJobPublisher()

    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<JobPublisher>().toInstance(jobPublisher)
            }
        },
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var unlinkPublisher: ShopifySalesChannelUnlinkPublisher

    private val brandToken = Token.generate<BRAND>()
    private val userToken = Token.generate<USER>()

    @Test
    fun `publishes an unlink when a linked brand is rejected for fraud`() {
        linkBrandToShopifySalesChannel()
        val brandLinkTokens = activeBrandLinkTokens()

        publishIfRejectedForFraud(Brand.State.REJECTED_FOR_FRAUD)

        assertThat(publishedUnlinkJobs()).containsExactly(
            UnlinkBrandShopifySalesChannelJob(brandToken, brandLinkTokens, BRAND_REJECTED_FOR_FRAUD),
        )
    }

    @Test
    fun `does not publish an unlink when a linked brand moves to a state other than rejected for fraud`() {
        linkBrandToShopifySalesChannel()

        publishIfRejectedForFraud(Brand.State.PROFILE_ACTIVATED)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink when a rejected brand has no shopify link`() {
        testSetupHelper.createBrand(brandToken = brandToken)

        publishIfRejectedForFraud(Brand.State.REJECTED_FOR_FRAUD)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink when the brand link is already unlinked`() {
        linkBrandToShopifySalesChannel()
        unlinkBrandFromShopifySalesChannel()

        publishIfRejectedForFraud(Brand.State.REJECTED_FOR_FRAUD)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `publishes an unlink when a linked brand is blacklisted from being active`() {
        linkBrandToShopifySalesChannel()
        val brandLinkTokens = activeBrandLinkTokens()

        publishIfBlacklisted(BlacklistAction.ACTIVE_BRAND, removedFromBlacklist = false)

        assertThat(publishedUnlinkJobs()).containsExactly(
            UnlinkBrandShopifySalesChannelJob(brandToken, brandLinkTokens, BRAND_BLACKLISTED),
        )
    }

    @Test
    fun `does not publish an unlink for a blacklist action other than active brand`() {
        linkBrandToShopifySalesChannel()

        publishIfBlacklisted(BlacklistAction.MESSENGER_B2B, removedFromBlacklist = false)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    @Test
    fun `does not publish an unlink when a brand is removed from the blacklist`() {
        linkBrandToShopifySalesChannel()

        publishIfBlacklisted(BlacklistAction.ACTIVE_BRAND, removedFromBlacklist = true)

        assertThat(publishedUnlinkJobs()).isEmpty()
    }

    private fun publishIfRejectedForFraud(brandState: Brand.State) {
        transactor.callPrimaryReadOnly { session ->
            unlinkPublisher.publishIfRejectedForFraud(session, brandToken, brandState)
        }
    }

    private fun publishIfBlacklisted(action: BlacklistAction, removedFromBlacklist: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            unlinkPublisher.publishIfBrandBlacklisted(session, brandToken, action, removedFromBlacklist)
        }
    }

    private fun publishedUnlinkJobs(): List<UnlinkBrandShopifySalesChannelJob> {
        return jobPublisher.takePublishedJobs()
    }

    private fun activeBrandLinkTokens(): List<Token<RETAILER_POS_BRAND_LINK>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findAllActiveByBrandToken(session, brandToken).map { it.token }
        }
    }

    private fun linkBrandToShopifySalesChannel() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID),
            userToken = userToken,
        )
    }

    private fun unlinkBrandFromShopifySalesChannel() {
        brandLinkScoping.inFaireBrandScope(brandToken, useReplica = false) {
            brandLinkManager.unlinkFromShopifySalesChannel()
        }
    }
}
