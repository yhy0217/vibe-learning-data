package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyShopIdQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyShopIdPullingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()
    }

    @Test
    fun `shopify shop id is pulled when setting up a shopify integration`() {
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        val posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        transactor.callPrimaryReadOnly { session ->
            val posLinkId = PosLinkQueries.findByToken(session, posLinkToken).id
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, posLinkId)!!
            assertThat(dbShopifyShopId.shopifyId).isEqualTo(1UL)
        }
    }

    @Test
    fun `shopify shop id is not re-pulled when a brand unlinks and relinks`() {
        shopifyAppLinker.installSalesChannelApp(brandsPosTester.posMerchantId)
        var posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)
        brandsPosTester.unlinkShopifySalesChannel()

        transactor.callPrimaryReadOnly { session ->
            val posLinkId = PosLinkQueries.findByToken(session, posLinkToken).id
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, posLinkId)!!
            assertThat(dbShopifyShopId.shopifyId).isEqualTo(1UL)
        }

        shopifyClient.getShopErrorReason = ApiFailureReason.UNAUTHORIZED
        posLinkToken = shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, brandsPosTester.posMerchantId)

        transactor.callPrimaryReadOnly { session ->
            val posLinkId = PosLinkQueries.findByToken(session, posLinkToken).id
            val dbShopifyShopId = ShopifyShopIdQueries.singleOrNullByPosLinkId(session, posLinkId)!!
            assertThat(dbShopifyShopId.shopifyId).isEqualTo(1UL)
        }
    }
}
