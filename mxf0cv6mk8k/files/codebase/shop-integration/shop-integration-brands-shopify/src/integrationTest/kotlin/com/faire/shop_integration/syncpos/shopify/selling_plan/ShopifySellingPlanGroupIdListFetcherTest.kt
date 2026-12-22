package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 2

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanGroupIdListFetcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var fetcher: ShopifySellingPlanGroupIdListFetcher

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>

    @BeforeEach
    fun setUp() {
        posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
    }

    @Test
    fun `pages through every group one call per page`() {
        val sellingPlanGroupExternalIds = List(5) { index ->
            ExternalSellingPlanGroupId(
                sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
                    merchantId = PosTestDefaults.MERCHANT_ID,
                    name = "Group $index",
                    plans = listOf(),
                ).id.toString(),
            )
        }

        val pages = fetchAllPages()

        assertThat(pages.map { it.sellingPlanGroupExternalIds.size }).containsExactly(2, 2, 1)
        assertThat(pages.flatMap { it.sellingPlanGroupExternalIds })
            .containsExactlyInAnyOrderElementsOf(sellingPlanGroupExternalIds)
        assertThat(pages.last().nextPageCursor).isNull()
        assertThat(sellingPlanGroupsGraphQLClient.groupListFetchCalls.get()).isEqualTo(3)
    }

    @Test
    fun `a store without groups returns an empty last page`() {
        val page = fetchPage(cursor = null)

        assertThat(page.sellingPlanGroupExternalIds).isEmpty()
        assertThat(page.nextPageCursor).isNull()
        assertThat(sellingPlanGroupsGraphQLClient.groupListFetchCalls.get()).isEqualTo(1)
    }

    private fun fetchAllPages(): List<SellingPlanGroupIdPage> {
        return generateSequence(fetchPage(cursor = null)) { page ->
            page.nextPageCursor?.let { nextPageCursor -> fetchPage(cursor = nextPageCursor) }
        }.toList()
    }

    private fun fetchPage(cursor: String?): SellingPlanGroupIdPage {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            fetcher.fetchPage(
                cursor = cursor,
                pageSize = PAGE_SIZE,
            )
        }
    }
}
