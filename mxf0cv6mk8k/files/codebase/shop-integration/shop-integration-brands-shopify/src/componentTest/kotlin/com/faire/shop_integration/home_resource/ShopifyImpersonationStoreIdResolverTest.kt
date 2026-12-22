package com.faire.shop_integration.home_resource

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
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

private const val SECOND_TEST_SHOP_ID = "shopify-second-test-store"
private val DEFAULT_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)
private val SECOND_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(SECOND_TEST_SHOP_ID)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
internal class ShopifyImpersonationStoreIdResolverTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var resolver: ShopifyImpersonationStoreIdResolver

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var clock: TestClock

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `resolves the store id for an actively linked Shopify sales channel brand`() {
        createBrand()
        linkStore()

        assertThat(resolver.resolve(brandToken, null)).isEqualTo(DEFAULT_SHOPIFY_STORE_ID)
    }

    @Test
    fun `resolves the store id once the brand link has finished linking`() {
        createBrand()
        linkStore()
        moveBrandLinkToLinkedState()

        assertThat(resolver.resolve(brandToken, null)).isEqualTo(DEFAULT_SHOPIFY_STORE_ID)
    }

    @Test
    fun `returns null when the pos link is unlinked but the brand link is still active`() {
        createBrand()
        val posLinkToken = linkStore()
        posLinker.unlink(posLinkToken, UnlinkReason.UNLINKED_BY_USER)

        assertThat(resolver.resolve(brandToken, null)).isNull()
    }

    @Test
    fun `returns null when the brand link is unlinked`() {
        createBrand()
        linkStore()
        transactor.callPrimary { session ->
            BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!.moveToUnlinkedState()
        }

        assertThat(resolver.resolve(brandToken, null)).isNull()
    }

    @Test
    fun `returns null when the brand has no link at all`() {
        createBrand()

        assertThat(resolver.resolve(brandToken, null)).isNull()
    }

    @Test
    fun `returns null when the brand holds more than one active link`() {
        createBrand()
        linkStore()
        linkStore(shopifyStoreId = SECOND_TEST_SHOP_ID)

        assertThat(resolver.resolve(brandToken, null)).isNull()
    }

    @Test
    fun `resolves the store named by the token when the brand holds more than one active link`() {
        createBrand()
        val firstPosLinkToken = linkStore()
        val secondPosLinkToken = linkStore(shopifyStoreId = SECOND_TEST_SHOP_ID)

        assertThat(resolver.resolve(brandToken, firstPosLinkToken.id)).isEqualTo(DEFAULT_SHOPIFY_STORE_ID)
        assertThat(resolver.resolve(brandToken, secondPosLinkToken.id)).isEqualTo(SECOND_SHOPIFY_STORE_ID)
    }

    @Test
    fun `resolves a single link brand when the token names its link`() {
        createBrand()
        val posLinkToken = linkStore()

        assertThat(resolver.resolve(brandToken, posLinkToken.id)).isEqualTo(DEFAULT_SHOPIFY_STORE_ID)
    }

    @Test
    fun `returns null when the token names a link the brand does not hold`() {
        createBrand()
        linkStore()

        assertThat(resolver.resolve(brandToken, Token.generate<RETAILER_POS_LINK>().id)).isNull()
    }

    @Test
    fun `returns null when another brand holds the link`() {
        createBrand()
        linkStore()
        val otherBrandToken: Token<BRAND> = Token.generate()
        testSetupHelper.createBrand(brandToken = otherBrandToken)
        val otherPosLinkToken = linkStore(
            shopifyStoreId = SECOND_TEST_SHOP_ID,
            linkedBrandToken = otherBrandToken,
        )

        assertThat(resolver.resolve(brandToken, otherPosLinkToken.id)).isNull()
    }

    @Test
    fun `returns null when the token names a link that is no longer active`() {
        createBrand()
        val posLinkToken = linkStore()
        linkStore(shopifyStoreId = SECOND_TEST_SHOP_ID)
        posLinker.unlink(posLinkToken, UnlinkReason.UNLINKED_BY_USER)

        assertThat(resolver.resolve(brandToken, posLinkToken.id)).isNull()
    }

    private fun createBrand() {
        testSetupHelper.createBrand(brandToken = brandToken)
    }

    private fun linkStore(
        shopifyStoreId: String = DEFAULT_TEST_SHOP_ID,
        linkedBrandToken: Token<BRAND> = brandToken,
    ): Token<RETAILER_POS_LINK> {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        return transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session,
                ShopifyStoreId.fromMerchantId(shopifyStoreId),
            )!!
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, linkedBrandToken),
                importProductsToFaireAsPublished = false,
            )
            dbPosLink.token
        }
    }

    private fun moveBrandLinkToLinkedState() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            dbBrandLink.pos_link.advanceFromLinkingToLinkedState(clock.currentInstant())
            dbBrandLink.moveToLinkedState()
        }
    }
}
