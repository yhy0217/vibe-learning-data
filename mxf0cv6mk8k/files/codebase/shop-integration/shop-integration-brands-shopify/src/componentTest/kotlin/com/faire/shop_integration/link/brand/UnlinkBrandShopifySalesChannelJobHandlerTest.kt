package com.faire.shop_integration.link.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob.Reason.BRAND_REJECTED_FOR_FRAUD
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class UnlinkBrandShopifySalesChannelJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: UnlinkBrandShopifySalesChannelJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    private val brandToken = Token.generate<BRAND>()
    private val userToken = Token.generate<USER>()

    @Test
    fun `unlinks the active shopify sales channel brand link`() {
        linkBrandToShopifySalesChannel()
        assertThat(activeBrandLinkTokens()).hasSize(1)

        val jobRun = handle(activeBrandLinkTokens())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(activeBrandLinkTokens()).isEmpty()
    }

    @Test
    fun `unlinking a brand whose link is already unlinked is a no-op`() {
        linkBrandToShopifySalesChannel()
        val queuedBrandLinkTokens = activeBrandLinkTokens()
        handle(queuedBrandLinkTokens)

        handle(queuedBrandLinkTokens)

        assertThat(activeBrandLinkTokens()).isEmpty()
    }

    @Test
    fun `unlinking a brand that never had a shopify link is a no-op`() {
        testSetupHelper.createBrand(brandToken = brandToken)

        val jobRun = handle(brandLinkTokens = listOf())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(activeBrandLinkTokens()).isEmpty()
    }

    @Test
    fun `leaves a link created after the unlink was queued alone`() {
        linkBrandToShopifySalesChannel()
        val staleBrandLinkTokens = listOf(Token.generate<RETAILER_POS_BRAND_LINK>())

        val jobRun = handle(staleBrandLinkTokens)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(activeBrandLinkTokens()).hasSize(1)
    }

    private fun handle(brandLinkTokens: List<Token<RETAILER_POS_BRAND_LINK>>) =
        handler.handle(
            UnlinkBrandShopifySalesChannelJob(
                brandToken = brandToken,
                brandLinkTokens = brandLinkTokens,
                reason = BRAND_REJECTED_FOR_FRAUD,
            ),
        )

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
}
