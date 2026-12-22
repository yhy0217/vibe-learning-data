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
import com.faire.proto.brand.referrals.BrandInboundApplicationWaitlistedReason.REGION_NOT_SUPPORTED
import com.faire.shop_integration.BrandInboundApplicationStatus
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITH_FAIRE_BRAND
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus.SHOPIFY_UNLINKED
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.shopify_sales_channel.GetShopifySalesChannelAppSummaryAction
import com.faire.shop_integration.shopify_sales_channel.UnlinkBrandInboundApplicationLinkAction
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class GetShopifySalesChannelAppSummaryActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var getShopifySalesChannelAppSummaryAction: GetShopifySalesChannelAppSummaryAction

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
    fun `get sales channel App installation status`() {
        assertThat(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).appInstallationStatus)
            .isEqualTo(SHOPIFY_UNLINKED)

        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        assertThat(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).appInstallationStatus)
            .isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)

        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_TEST_SHOP_ID,
        )
        assertThat(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID).appInstallationStatus)
            .isEqualTo(SHOPIFY_LINKED_WITH_FAIRE_BRAND)
    }

    @Test
    fun `return application unlinked for brand inbound application info when no application is linked`() {
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPLICATION_UNLINKED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isNull()
        }
    }

    @Test
    fun `do not return anything for brand inbound application info if Shopify is linked to a Faire brand`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.linkToShopifySaleChannelApp(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_TEST_SHOP_ID,
        )

        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITH_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo).isNull()
        }
    }

    @Test
    fun `return brand inbound application info when Shopify app is installed but not linked to Faire brand`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.REJECTED,
            waitlistedReason = REGION_NOT_SUPPORTED,
            brandName = "Brand Name",
        )
        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.REJECTED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isEqualTo(
                REGION_NOT_SUPPORTED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isEqualTo("Brand Name")
        }

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.WAITLISTED,
            waitlistedReason = BrandInboundApplicationWaitlistedReason.NEW_TO_WHOLESALE,
            brandName = "Brand Name",
        )
        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.WAITLISTED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isEqualTo(
                BrandInboundApplicationWaitlistedReason.NEW_TO_WHOLESALE,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isEqualTo("Brand Name")
        }

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )
        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPROVED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isEqualTo("Brand Name")
        }
    }

    @Test
    fun `return unknown status when RPC to backend fails when trying to obtain brand inbound application status`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.getBrandInboundApplicationFailureException = Exception("connection refused")
        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isNull()
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Failed to obtain brand inbound application info")
    }

    @Test
    fun `return unknown status when application does not exist in backend`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.BRAND_INBOUND_APPLICATION_STATUS_UNKNOWN)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isNull()
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Failed to obtain brand inbound application info")
    }

    @Test
    fun `return application unlinked for brand inbound application info after application is unlinked`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> =
            Token.generate()
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        createBrandInboundApplicationLink(brandInboundApplicationToken, DEFAULT_SHOPIFY_STORE_ID)

        brandsOnboardingServiceClient.addBrandInboundApplication(
            brandInboundApplicationToken = brandInboundApplicationToken,
            status = GetBrandInboundApplicationInfoResponse.Status.APPROVED,
            brandName = "Brand Name",
        )

        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus).isEqualTo(
                BrandInboundApplicationStatus.APPROVED,
            )
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isEqualTo("Brand Name")
        }

        unlinkBrandInboundApplicationLinkAction.unlinkApplicationByPosLinkToken(DEFAULT_SHOPIFY_STORE_ID)

        with(getShopifySalesChannelAppSummaryAction.handleRequest(DEFAULT_SHOPIFY_STORE_ID)) {
            assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationStatus)
                .isEqualTo(BrandInboundApplicationStatus.APPLICATION_UNLINKED)
            assertThat(shopifyBrandInboundApplicationInfo!!.brandInboundApplicationWaitlistedReason).isNull()
            assertThat(shopifyBrandInboundApplicationInfo!!.brandApplicationName).isNull()
        }
    }

    private fun createBrandInboundApplicationLink(
        brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION>,
        shopifyStoreId: ShopifyStoreId,
    ) {
        transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, shopifyStoreId)!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                applicationToken = brandInboundApplicationToken,
                dbPosLink = dbPosLink,
            )
        }
    }
}
