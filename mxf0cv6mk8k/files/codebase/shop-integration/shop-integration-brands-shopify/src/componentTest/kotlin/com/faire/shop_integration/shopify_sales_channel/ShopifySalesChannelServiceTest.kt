package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITH_FAIRE_BRAND
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.UnlinkReason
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
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelService: ShopifySalesChannelService

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `returns SHOPIFY_LINKED_WITH_FAIRE_BRAND when pointer is unlinked but a live sibling has an active brand link`() {
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val pointerPosLinkToken = transactor.callPrimary { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, DEFAULT_SHOPIFY_STORE_ID)!!.token
        }
        posLinker.unlink(posLinkToken = pointerPosLinkToken, reason = UnlinkReason.UNLINKED_BY_USER)
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbLiveSiblingPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = DEFAULT_TEST_SHOP_ID,
                    accessToken = "live-sibling-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = null,
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbLiveSiblingPosLink)
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbLiveSiblingPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
        }

        val (appInstallationStatus, _) =
            shopifySalesChannelService.getBrandAppInstallationStatusAndInboundApplicationToken(DEFAULT_SHOPIFY_STORE_ID)

        assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITH_FAIRE_BRAND)
    }

    @Test
    fun `still finds the inbound application when it is linked to the unlinked pointer`() {
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val applicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        val pointerPosLinkToken = transactor.callPrimary { session ->
            val dbPointerPosLink =
                ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, DEFAULT_SHOPIFY_STORE_ID)!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPointerPosLink,
                applicationToken = applicationToken,
            )
            dbPointerPosLink.token
        }
        posLinker.unlink(posLinkToken = pointerPosLinkToken, reason = UnlinkReason.UNLINKED_BY_USER)
        createLiveSiblingPosLink()

        val (appInstallationStatus, brandInboundApplicationToken) =
            shopifySalesChannelService.getBrandAppInstallationStatusAndInboundApplicationToken(DEFAULT_SHOPIFY_STORE_ID)

        assertThat(appInstallationStatus).isEqualTo(SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND)
        assertThat(brandInboundApplicationToken).isEqualTo(applicationToken)
    }

    private fun createLiveSiblingPosLink() {
        transactor.callPrimary { session ->
            val dbLiveSiblingPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = DEFAULT_TEST_SHOP_ID,
                    accessToken = "live-sibling-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = null,
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbLiveSiblingPosLink)
        }
    }
}
