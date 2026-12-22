package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val DEFAULT_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandLinkDefaultUserTokenResolverTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandLinkDefaultUserTokenResolver: BrandLinkDefaultUserTokenResolver

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandLinkDefaultUserInfoFactory: DbBrandLinkDefaultUserInfo.Factory

    private val brandToken: Token<BRAND> = Token.generate()
    private val userToken: Token<USER> = Token.generate()

    @Test
    fun `throws bad request instead of NPE when brand link has no default user token`() {
        val brandLinkId = createBrandLinkWithoutDefaultUserInfo()

        assertThatThrownBy {
            brandLinkDefaultUserTokenResolver.resolveOrThrow(brandLinkId)
        }.isBadRequest(
            "No default Faire user is associated with this Shopify integration link. " +
                "Please disconnect and reconnect your Faire account in the Faire Sales Channel app, then retry.",
        )
    }

    @Test
    fun `returns the default user token when the brand link has one`() {
        val brandLinkId = createBrandLinkWithoutDefaultUserInfo()
        transactor.callPrimary { session ->
            brandLinkDefaultUserInfoFactory.create(session, brandLinkId, userToken)
        }

        assertThat(brandLinkDefaultUserTokenResolver.resolveOrThrow(brandLinkId)).isEqualTo(userToken)
    }

    private fun createBrandLinkWithoutDefaultUserInfo(): Id<DbBrandLink> {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)

        return transactor.callPrimary { session ->
            brandLinkFactory.create(
                session = session,
                dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                    session,
                    DEFAULT_SHOPIFY_STORE_ID,
                )!!,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            ).id
        }
    }
}
