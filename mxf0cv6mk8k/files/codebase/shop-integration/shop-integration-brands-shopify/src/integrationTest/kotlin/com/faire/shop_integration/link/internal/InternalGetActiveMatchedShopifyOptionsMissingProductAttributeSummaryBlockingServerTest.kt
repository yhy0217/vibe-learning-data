package com.faire.shop_integration.link.internal

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.pos.shopify.ShopifyAdminUrl.SHOPIFY_ADMIN_URL
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.isBadRequest
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_PLUS)
internal class InternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var blockingServer: InternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `fails with BadRequestException when brand token is null`() {
        assertThatThrownBy {
            blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(brandToken = null, productAttributesToCheck = listOf()),
            )
        }.isBadRequest().hasMessageContaining("Brand token is required")
    }

    @Test
    fun `fails with BadRequestException when brand token is not in a valid format`() {
        val invalidBrandToken = "abc123"
        assertThatThrownBy {
            blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(brandToken = invalidBrandToken, productAttributesToCheck = listOf()),
            )
        }.isBadRequest().hasMessageContaining("Brand token is not in a valid format -> $invalidBrandToken")
    }

    @Test
    fun `fails with BadRequestException when no product attributes are provided`() {
        // Generate a valid brand token
        val brandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
                GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(brandToken = brandToken.id, productAttributesToCheck = listOf()),
            )
        }.isBadRequest().hasMessageContaining("Need to provide at least one product attribute")
    }

    @Test
    fun `returns empty response when content sync is disabled`() {
        // Use helpers to create the brand, brandLink and posLink and set the content sync off
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.disableContentSync()

        val brandToken = brandPosTester.brandToken
        val productAttributesToCheck = listOf(ProductAttribute.GTIN)
        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandToken.id,
                productAttributesToCheck = productAttributesToCheck,
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isFalse()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isNull()
        assertThat(response.summary!!.shopifyBulkProductEditLink).isNull()
    }

    @Test
    fun `returns empty response when no brand link exist`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        val brandToken = brandPosTester.brandToken
        val productAttributesToCheck = listOf(ProductAttribute.GTIN)
        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandToken.id,
                productAttributesToCheck = productAttributesToCheck,
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isFalse()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isNull()
        assertThat(response.summary!!.shopifyBulkProductEditLink).isNull()
    }

    @Test
    fun `returns empty response when only image sync is enabled for GTIN attribute check`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateContentSyncSettings(
            disableUnsetFields = true,
            syncImages = true,
        )
        brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )

        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandPosTester.brandToken.id,
                productAttributesToCheck = listOf(ProductAttribute.GTIN),
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isFalse()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isNull()
        assertThat(response.summary!!.shopifyBulkProductEditLink).isNull()
    }

    @Test
    fun `returns count of product option tokens when content sync is enabled`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.enableAllContentSyncFields()
        brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 3,
        )

        val brandToken = brandPosTester.brandToken
        val productAttributesToCheck = listOf(ProductAttribute.GTIN)
        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandToken.id,
                productAttributesToCheck = productAttributesToCheck,
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isTrue()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isEqualTo(6)
        assertThat(response.summary!!.shopifyBulkProductEditLink)
            .isEqualTo("$SHOPIFY_ADMIN_URL/store/${brandPosTester.posMerchantId}/bulk/product?edit=variants.barcode%2C")
    }

    @Test
    fun `returns count of product option tokens only for active products`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.enableAllContentSyncFields()

        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 3,
        )

        // Delete one of the products and its options from Shopify side
        val shopifyProductToDelete = testProducts.shopifyProducts[0]
        productsGraphQLClient.deleteProduct(
            merchantId = brandPosTester.posMerchantId,
            productId = shopifyProductToDelete.id!!,
        )

        // We need to fast forward in time in order for the ShopifyProductDeleterJob to process deletion events since the job is time-based.
        // This mocks syncing data from Shopify to Faire's database (ie/ DbPosProduct and DbPosProductOption)
        clock.advance(1, TimeUnit.HOURS)
        brandPosTester.runShopifyProductPullTasks()

        val brandToken = brandPosTester.brandToken
        val productAttributesToCheck = listOf(ProductAttribute.GTIN)
        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandToken.id,
                productAttributesToCheck = productAttributesToCheck,
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isTrue()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isEqualTo(3)
        assertThat(response.summary!!.shopifyBulkProductEditLink)
            .isEqualTo("$SHOPIFY_ADMIN_URL/store/${brandPosTester.posMerchantId}/bulk/product?edit=variants.barcode%2C")
    }

    @Test
    fun `returns count of product option tokens only for active products missing GTIN`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.enableAllContentSyncFields()

        // The products created here DO NOT have GTIN set
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 3,
        )

        // Add GTIN to some of the product options (note: on Shopify, GTIN is stored in variants). We are going to add a UPC to one of the
        // variants for a product (each product has 3 variants).
        val newVariants = testProducts.shopifyProducts[0].variants.toMutableList()
        newVariants[0] = newVariants[0].copy(barcode = "123456789012")
        val productWithUPC = testProducts.shopifyProducts[0].copy(
            variants = newVariants,
        )

        val shopifyClient = brandPosTester.getShopifyClient()
        shopifyClient.updateProduct(productWithUPC)

        clock.advance(1, TimeUnit.HOURS)
        brandPosTester.runShopifyProductPullTasks()

        val brandToken = brandPosTester.brandToken
        val productAttributesToCheck = listOf(ProductAttribute.GTIN)
        val response = blockingServer.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary(
            GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                brandToken = brandToken.id,
                productAttributesToCheck = productAttributesToCheck,
            ),
        )

        assertThat(response.summary).isNotNull()
        assertThat(response.summary!!.isContentSyncEnabled).isTrue()
        assertThat(response.summary!!.numOfProductOptionsMissingAttributes).isEqualTo(5)
        assertThat(response.summary!!.shopifyBulkProductEditLink)
            .isEqualTo("$SHOPIFY_ADMIN_URL/store/${brandPosTester.posMerchantId}/bulk/product?edit=variants.barcode%2C")
    }
}
