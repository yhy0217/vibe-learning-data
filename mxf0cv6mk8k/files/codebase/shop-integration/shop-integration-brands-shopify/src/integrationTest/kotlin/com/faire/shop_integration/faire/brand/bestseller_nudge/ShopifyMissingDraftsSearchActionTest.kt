package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.RequestPaginationData
import com.faire.shop_integration.SearchShopifyMissingDraftsRequest
import com.faire.shop_integration.SearchShopifyMissingDraftsResponse
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsSearchActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var shopifyMissingDraftsSearchAction: ShopifyMissingDraftsSearchAction

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `rejects invalid pagination`() {
        assertThatThrownBy { search(pageNumber = 0L, pageSize = 25L) }.isBadRequest()
        assertThatThrownBy { search(pageNumber = 1L, pageSize = 0L) }.isBadRequest()
        assertThatThrownBy { search(pageNumber = 1L, pageSize = 101L) }.isBadRequest()
    }

    @Test
    fun `throws when brand link is not in a linked state`() {
        brandsPosTester.unlinkShopifySalesChannel()
        // Don't run jobs so that we will remain in a LINKING state
        jobPublisher.runJobs(false)
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        assertThatThrownBy { search() }.isBadRequest("LINKING is not LINKED")
    }

    private fun search(
        pageNumber: Long? = null,
        pageSize: Long? = null,
    ): SearchShopifyMissingDraftsResponse {
        val paginationData = if (pageNumber != null || pageSize != null) {
            RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize)
        } else {
            null
        }
        return brandsPosTester.inBrandLinkScope {
            shopifyMissingDraftsSearchAction.searchMissingDrafts(
                SearchShopifyMissingDraftsRequest(paginationData = paginationData),
            )
        }
    }
}
