package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.persistence.TestMigratorService
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLProductTemplateSuffixClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyProductTemplateSuffix
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PREORDER_PRODUCT_ID = "1"
private const val DEFAULT_TEMPLATE_PRODUCT_ID = "2"
private const val UNKNOWN_PRODUCT_ID = "3"
private const val PREORDER_TEMPLATE_SUFFIX = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyGraphQLProductTemplateSuffixClientTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var templateSuffixClient: ShopifyGraphQLProductTemplateSuffixClient

    private lateinit var posCredentials: PosCredentials

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posCredentials = posLinkScoping.inTokenScopedContext(brandsPosTester.posLinkToken!!, useReplica = false) {
            posLinkScoping.posCredentials
        }
    }

    @Test
    fun `returns the suffix of products on a custom template and null for the default template`() {
        addProduct(productExternalId = PREORDER_PRODUCT_ID, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        addProduct(productExternalId = DEFAULT_TEMPLATE_PRODUCT_ID, templateSuffix = null)

        val templateSuffixes = templateSuffixClient.getTemplateSuffixes(
            posCredentials = posCredentials,
            productExternalIds = listOf(PREORDER_PRODUCT_ID, DEFAULT_TEMPLATE_PRODUCT_ID),
        )

        assertThat(templateSuffixes).containsExactlyInAnyOrder(
            ShopifyProductTemplateSuffix(
                productExternalId = PREORDER_PRODUCT_ID,
                templateSuffix = PREORDER_TEMPLATE_SUFFIX,
            ),
            ShopifyProductTemplateSuffix(productExternalId = DEFAULT_TEMPLATE_PRODUCT_ID, templateSuffix = null),
        )
    }

    @Test
    fun `leaves out products Shopify does not know`() {
        addProduct(productExternalId = PREORDER_PRODUCT_ID, templateSuffix = PREORDER_TEMPLATE_SUFFIX)

        val templateSuffixes = templateSuffixClient.getTemplateSuffixes(
            posCredentials = posCredentials,
            productExternalIds = listOf(PREORDER_PRODUCT_ID, UNKNOWN_PRODUCT_ID),
        )

        assertThat(templateSuffixes.map { templateSuffix -> templateSuffix.productExternalId })
            .containsExactly(PREORDER_PRODUCT_ID)
    }

    @Test
    fun `surfaces a Shopify failure as an api failure`() {
        addProduct(productExternalId = PREORDER_PRODUCT_ID, templateSuffix = PREORDER_TEMPLATE_SUFFIX)
        productsGraphQLClient.merchantIdsFailingGetProductTemplateSuffixes += posCredentials.merchantId

        assertThatThrownBy {
            templateSuffixClient.getTemplateSuffixes(
                posCredentials = posCredentials,
                productExternalIds = listOf(PREORDER_PRODUCT_ID),
            )
        }.isInstanceOf(ApiFailureException::class.java)
    }

    @Test
    fun `rejects more product ids than one request allows`() {
        val productExternalIds = (1..ShopifyGraphQLProductTemplateSuffixClient.MAX_PRODUCT_IDS + 1)
            .map { id -> id.toString() }

        assertThatThrownBy {
            templateSuffixClient.getTemplateSuffixes(
                posCredentials = posCredentials,
                productExternalIds = productExternalIds,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun addProduct(productExternalId: String, templateSuffix: String?) {
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = productExternalId.toLong())
                .copy(templateSuffix = templateSuffix),
        )
    }
}
