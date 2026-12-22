package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_VARIANT_SELLING_PLAN_GROUPS_REQUEST_LIMIT
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_VARIANT_SELLING_PLAN_GROUP_IDS_REQUEST_LIMIT
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_SELLING_PLAN_GROUPS_BY_IDS_REQUEST_LIMIT
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalVariantId
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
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
import java.time.Instant

private const val UNKNOWN_VARIANT_ID = "999999"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyVariantSellingPlanGroupFetcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var fetcher: ShopifyVariantSellingPlanGroupFetcher

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>

    @BeforeEach
    fun setUp() {
        posLinkToken = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester().posLinkToken!!
    }

    @Test
    fun `product groups cover passed variants while variant groups cover only their member`() {
        val product = createProduct(3)
        val variants = product.variants.take(2).map { it.id!!.toString() }
        val productGroup = createSellingPlanGroup(
            name = "Product group",
            productIds = setOf(product.id!!),
        )
        val variantGroup = createSellingPlanGroup(
            name = "Variant group",
            optionIds = setOf(variants.first().toLong()),
        )

        val result = fetch(variants.toSet())

        assertThat(result.groups.map { it.externalId.id }).containsExactlyInAnyOrder(
            productGroup.id.toString(),
            variantGroup.id.toString(),
        )
        assertThat(stringIds(result)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                variants.first() to setOf(productGroup.id.toString(), variantGroup.id.toString()),
                variants.last() to setOf(productGroup.id.toString()),
            ),
        )
    }

    @Test
    fun `maps fixed delivery plan fields and leaves them null for recurring plans`() {
        val product = createProduct(1)
        createSellingPlanGroup(
            name = "Plans",
            plans = listOf(
                SellingPlan(1L, "Fixed", "PRE_ORDER", "EXACT_TIME", "2027-01-01T00:00:00Z"),
                SellingPlan(2L, "Recurring", null, null, null),
            ),
            productIds = setOf(product.id!!),
        )

        val plans = fetch(variantIds(product)).groups.single().plans.associateBy { it.externalId.id }

        with(plans.getValue("1")) {
            assertThat(category).isEqualTo(ShopifySellingPlanCategory.PRE_ORDER)
            assertThat(fulfillmentTrigger).isEqualTo(ShopifySellingPlanFulfillmentTrigger.EXACT_TIME)
            assertThat(fulfillmentExactTime).isEqualTo(Instant.parse("2027-01-01T00:00:00Z"))
        }
        with(plans.getValue("2")) {
            assertThat(category).isNull()
            assertThat(fulfillmentTrigger).isNull()
            assertThat(fulfillmentExactTime).isNull()
        }
    }

    @Test
    fun `a group shared by variants of different products is returned once`() {
        val first = createProduct(1)
        val second = createProduct(1)
        val variants = variantIds(first) + variantIds(second)
        val group = createSellingPlanGroup(
            name = "Shared",
            productIds = setOf(first.id!!, second.id!!),
        )

        val result = fetch(variants)

        assertThat(result.groups.map { it.externalId.id }).containsExactly(group.id.toString())
        assertThat(stringIds(result))
            .containsExactlyInAnyOrderEntriesOf(variants.associateWith { setOf(group.id.toString()) })
    }

    @Test
    fun `batches variants across multiple requests and returns groups for all of them`() {
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_VARIANT_SELLING_PLAN_GROUP_IDS_REQUEST_LIMIT, 50)
        val product = createProduct(251)
        val variants = variantIds(product)
        val group = createSellingPlanGroup(
            name = "Group",
            productIds = setOf(product.id!!),
        )

        val result = fetch(variants)

        assertThat(result.groups.map { it.externalId.id }).containsExactly(group.id.toString())
        assertThat(stringIds(result))
            .containsExactlyInAnyOrderEntriesOf(variants.associateWith { setOf(group.id.toString()) })
    }

    @Test
    fun `paginates each variant's group IDs independently and fetches all groups across batches`() {
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_VARIANT_SELLING_PLAN_GROUPS_REQUEST_LIMIT, 20)
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_SELLING_PLAN_GROUPS_BY_IDS_REQUEST_LIMIT, 25)
        val product = createProduct(2)
        val variants = product.variants.map { it.id!!.toString() }
        val firstGroupIds = List(229) { index ->
            createSellingPlanGroup(
                name = "First $index",
                optionIds = setOf(variants.first().toLong()),
            ).id.toString()
        }.toSet()
        val secondGroupIds = List(22) { index ->
            createSellingPlanGroup(
                name = "Second $index",
                optionIds = setOf(variants.last().toLong()),
            ).id.toString()
        }.toSet()

        val result = fetch(variants.toSet())

        assertThat(result.groups.map { it.externalId.id }).containsExactlyInAnyOrderElementsOf(firstGroupIds + secondGroupIds)
        assertThat(stringIds(result)).containsExactlyInAnyOrderEntriesOf(
            mapOf(variants.first() to firstGroupIds, variants.last() to secondGroupIds),
        )
    }

    @Test
    fun `unknown variant nodes are skipped without losing known variants`() {
        val product = createProduct(1)
        val group = createSellingPlanGroup(
            name = "Group",
            productIds = setOf(product.id!!),
        )
        val variants = variantIds(product)

        val result = fetch(variants + UNKNOWN_VARIANT_ID)

        assertThat(result.groups.map { it.externalId.id }).containsExactly(group.id.toString())
        assertThat(stringIds(result))
            .containsExactlyInAnyOrderEntriesOf(variants.associateWith { setOf(group.id.toString()) })
    }

    @Test
    fun `only unknown variants return no groups or entries`() {
        val result = fetch(setOf(UNKNOWN_VARIANT_ID))

        with(result) {
            assertThat(groups).isEmpty()
            assertThat(groupExternalIdsByVariantExternalId).isEmpty()
        }
    }

    @Test
    fun `a group missing from the group details is dropped from every variant's set`() {
        val product = createProduct(1)
        val presentGroup = createSellingPlanGroup(
            name = "Present",
            productIds = setOf(product.id!!),
        )
        val missingGroup = createSellingPlanGroup(
            name = "Deleted",
            productIds = setOf(product.id!!),
        )
        sellingPlanGroupsGraphQLClient.groupIdsOmittedFromDetails.add(missingGroup.id)

        val result = fetch(variantIds(product))

        assertThat(result.groups.map { it.externalId.id }).containsExactly(presentGroup.id.toString())
        assertThat(stringIds(result)).containsExactlyInAnyOrderEntriesOf(
            variantIds(product).associateWith { setOf(presentGroup.id.toString()) },
        )
    }

    private fun createProduct(optionCount: Int): ShopifyProduct {
        return shopifyClient.addProduct(ShopifyProduct(variants = List(optionCount) { ShopifyProductVariant() }))
    }

    private fun createSellingPlanGroup(
        name: String,
        productIds: Set<Long> = setOf(),
        optionIds: Set<Long> = setOf(),
        plans: List<SellingPlan> = listOf(),
    ): SellingPlanGroup {
        return sellingPlanGroupsGraphQLClient.addSellingPlanGroup(
            merchantId = PosTestDefaults.MERCHANT_ID,
            name = name,
            plans = plans,
            productIds = productIds,
            optionIds = optionIds,
        )
    }

    private fun variantIds(product: ShopifyProduct): Set<String> = product.variants.mapToSet { it.id!!.toString() }

    private fun fetch(ids: Set<String>): VariantSellingPlanGroupsFetchResult {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            fetcher.fetchForVariants(ids.mapToSet { ExternalVariantId(it) })
        }
    }

    private fun stringIds(result: VariantSellingPlanGroupsFetchResult): Map<String, Set<String>> {
        return result.groupExternalIdsByVariantExternalId.entries.associate { (variantExternalId, groupExternalIds) ->
            variantExternalId.id to groupExternalIds.mapToSet { it.id }
        }
    }
}
