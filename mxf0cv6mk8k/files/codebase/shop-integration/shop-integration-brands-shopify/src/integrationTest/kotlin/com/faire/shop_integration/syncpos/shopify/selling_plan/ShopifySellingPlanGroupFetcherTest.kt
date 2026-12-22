package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanId
import com.faire.shop_integration.syncpos.common.ExternalVariantId
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.entities.SellingPlan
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
internal class ShopifySellingPlanGroupFetcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var fetcher: ShopifySellingPlanGroupFetcher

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
    fun `a group with product and variant members returns its plans and both member id sets`() {
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(SellingPlan(11, "Plan", "PRE_ORDER", "ASAP", null)),
            productIds = setOf(100, 200),
            optionIds = setOf(301),
        )

        val fetched = fetch(group.id)!!

        assertThat(fetched.data.externalId).isEqualTo(ExternalSellingPlanGroupId(group.id.toString()))
        assertThat(fetched.data.name).isEqualTo("Preorder")
        assertThat(fetched.data.plans.map { it.externalId }).containsExactly(ExternalSellingPlanId("11"))
        assertThat(fetched.productExternalIds).containsExactlyInAnyOrder("100", "200")
        assertThat(fetched.variantExternalIds).containsExactly(ExternalVariantId("301"))
    }

    @Test
    fun `members across more than one page of each connection are all returned`() {
        val productIds = (1L..251L).toSet()
        val optionIds = (1001L..1501L).toSet()
        val group = sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = "Preorder",
            plans = listOf(SellingPlan(11, "Plan", "PRE_ORDER", "ASAP", null)),
            productIds = productIds,
            optionIds = optionIds,
        )

        val fetched = fetch(group.id)!!

        assertThat(fetched.productExternalIds).isEqualTo(productIds.mapToSet { it.toString() })
        assertThat(fetched.variantExternalIds).isEqualTo(optionIds.mapToSet { ExternalVariantId(it.toString()) })
        assertThat(sellingPlanGroupsGraphQLClient.groupFetchCalls.get()).isEqualTo(3)
    }

    @Test
    fun `an unknown group returns null`() {
        assertThat(fetch(groupId = 999)).isNull()
    }

    private fun fetch(groupId: Long): FetchedSellingPlanGroup? {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            fetcher.fetchGroupWithProductAndVariantIds(ExternalSellingPlanGroupId(groupId.toString()))
        }
    }
}
