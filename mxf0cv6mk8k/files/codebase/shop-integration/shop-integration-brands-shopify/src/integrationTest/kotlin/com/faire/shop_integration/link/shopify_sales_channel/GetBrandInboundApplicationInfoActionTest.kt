package com.faire.shop_integration.link.shopify_sales_channel

import com.faire.brands.onboarding.FakeBrandsOnboardingServiceClient
import com.faire.brands.proto.GetBrandInboundApplicationInfoResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.brand.referrals.BrandInboundApplicationWaitlistedReason
import com.faire.shop_integration.BrandInboundApplicationStatus
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.GetBrandInboundApplicationInfoAction
import com.faire.shop_integration.shopify_sales_channel.UnlinkBrandInboundApplicationLinkAction
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetBrandInboundApplicationInfoActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var getBrandInboundApplicationInfoAction: GetBrandInboundApplicationInfoAction

    @Inject
    private lateinit var brandsOnboardingServiceClient: FakeBrandsOnboardingServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var unlinkBrandInboundApplicationLinkAction: UnlinkBrandInboundApplicationLinkAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private val brandToken: Token<BRAND> = "b_mytestbrand".toToken()

    @Test
    fun `return application unlinked for brand inbound application info when no application is linked`() {
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)
        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPLICATION_UNLINKED,
            )
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isNull()
        }
    }

    @Test
    fun `do not return anything for brand inbound application info if Shopify is linked to a Faire brand`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID,
        )

        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(shopifyBrandInboundApplicationInfo).isNull()
        }
    }

    @Test
    fun `return brand inbound application info when Shopify app is installed but not linked to Faire brand`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.REJECTED,
            waitlistedReason = BrandInboundApplicationWaitlistedReason.REGION_NOT_SUPPORTED,
            brandName = "Brand Name",
        )
        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.REJECTED,
            )
            assertThat(brandInboundApplicationWaitlistedReason).isEqualTo(
                BrandInboundApplicationWaitlistedReason.REGION_NOT_SUPPORTED,
            )
            assertThat(brandApplicationName).isEqualTo("Brand Name")
        }

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.WAITLISTED,
            waitlistedReason = BrandInboundApplicationWaitlistedReason.NEW_TO_WHOLESALE,
            brandName = "Brand Name",
        )
        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.WAITLISTED,
            )
            assertThat(brandInboundApplicationWaitlistedReason).isEqualTo(
                BrandInboundApplicationWaitlistedReason.NEW_TO_WHOLESALE,
            )
            assertThat(brandApplicationName).isEqualTo("Brand Name")
        }

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )
        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPROVED,
            )
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isEqualTo("Brand Name")
        }
    }

    @Test
    fun `return unknown status when RPC to backend fails when trying to obtain brand inbound application status`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.getBrandInboundApplicationFailureException = Exception("connection refused")
        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isNull()
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Failed to obtain brand inbound application info")
    }

    @Test
    fun `return unknown status when application does not exist in backend`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isNull()
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Failed to obtain brand inbound application info")
    }

    @Test
    fun `return application unlinked for brand inbound application info after application is unlinked`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )

        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPROVED,
            )
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isEqualTo("Brand Name")
        }

        unlinkBrandInboundApplicationLinkAction.unlinkApplicationByPosLinkToken(DEFAULT_SHOPIFY_STORE_ID)

        with(getBrandInboundApplicationInfoAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).shopifyBrandInboundApplicationInfo!!) {
            assertThat(brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.APPLICATION_UNLINKED)
            assertThat(brandInboundApplicationWaitlistedReason).isNull()
            assertThat(brandApplicationName).isNull()
        }
    }

    private fun createBrandInboundApplicationLink(
        brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION>,
        shopifyStoreId: ShopifyStoreId,
    ) {
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                shopifyStoreId,
            )!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                applicationToken = brandInboundApplicationToken,
                dbPosLink = dbPosLink,
            )
        }
    }
}
