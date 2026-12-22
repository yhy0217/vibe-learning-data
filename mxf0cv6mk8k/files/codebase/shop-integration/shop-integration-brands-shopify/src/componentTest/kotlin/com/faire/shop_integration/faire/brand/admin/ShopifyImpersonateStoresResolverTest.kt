package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEFAULT_STORE_ID = "pos-merchant-id"
private const val LINKING_STORE_ID = "linking-shop"
private const val APPLE_STORE_ID = "apple-shop"
private const val ZEBRA_STORE_ID = "zebra-shop"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonateStoresResolverTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var resolver: ShopifyImpersonateStoresResolver

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `returns an empty list when the brand's only link is UNLINKED`() {
        brandsPosTester.unlinkShopifySalesChannel()

        assertThat(resolver.resolve(brandToken)).isEmpty()
    }

    @Test
    fun `returns LINKED and LINKING stores with pos link id and state`() {
        val linkingPosLinkToken = addLinkingStore(LINKING_STORE_ID)

        val stores = resolver.resolve(brandToken)

        assertThat(stores).hasSize(2)
        val storesByUrl = stores.associateBy { it.storeUrl }
        with(storesByUrl.getValue(ShopifyStoreId.fromMerchantId(DEFAULT_STORE_ID).shopUrl)) {
            assertThat(posLinkId).isEqualTo(brandsPosTester.posLinkToken!!.id)
            assertThat(state).isEqualTo(PosLinkState.LINKED)
        }
        with(storesByUrl.getValue(ShopifyStoreId.fromMerchantId(LINKING_STORE_ID).shopUrl)) {
            assertThat(posLinkId).isEqualTo(linkingPosLinkToken.id)
            assertThat(state).isEqualTo(PosLinkState.LINKING)
        }
    }

    @Test
    fun `returns stores in stable store_url order across repeated calls`() {
        addLinkingStore(ZEBRA_STORE_ID)
        addLinkingStore(APPLE_STORE_ID)

        val firstResponse = resolver.resolve(brandToken)
        val secondResponse = resolver.resolve(brandToken)

        val expectedOrder = listOf(
            ShopifyStoreId.fromMerchantId(APPLE_STORE_ID).shopUrl,
            ShopifyStoreId.fromMerchantId(DEFAULT_STORE_ID).shopUrl,
            ShopifyStoreId.fromMerchantId(ZEBRA_STORE_ID).shopUrl,
        )
        assertThat(firstResponse.map { it.storeUrl }).containsExactlyElementsOf(expectedOrder)
        assertThat(secondResponse.map { it.storeUrl }).containsExactlyElementsOf(expectedOrder)
    }

    private fun addLinkingStore(merchantId: String): Token<RETAILER_POS_LINK> {
        shopifyAppLinker.installSalesChannelApp(merchantId)
        return transactor.callPrimary { session ->
            val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                session = session,
                shopifyStoreId = ShopifyStoreId.fromMerchantId(merchantId),
            )!!
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbPosLink.token
        }
    }
}
