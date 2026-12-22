package com.faire.shop_integration.link.internal

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.GetBrandTokenFromShopIdRequest
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.random.Random
import com.faire.api.isBadRequest as isApiBadRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_DIRECT)
internal class InternalGetBrandTokenFromShopIdBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalGetBrandTokenFromShopIdBlockingServer: InternalGetBrandTokenFromShopIdBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Test
    fun `throw if no shop id`() {
        assertThatThrownBy {
            internalGetBrandTokenFromShopIdBlockingServer.GetBrandTokenFromShopId(GetBrandTokenFromShopIdRequest())
        }.isApiBadRequest().hasMessage("Shop ID required")
    }

    @Test
    fun `return null if shop ID is not associated with brand`() {
        val shopId = Random.nextLong()
        val response = internalGetBrandTokenFromShopIdBlockingServer.GetBrandTokenFromShopId(
            GetBrandTokenFromShopIdRequest(shopId = shopId),
        )
        assertThat(response.brandToken).isNull()
    }

    @Test
    fun `return null if app is unlinked`() {
        val posTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val shopId = shopifyClient.getShop(posTester.posCredentials).shop?.id
        posTester.unlinkPos()
        val response = internalGetBrandTokenFromShopIdBlockingServer.GetBrandTokenFromShopId(
            GetBrandTokenFromShopIdRequest(shopId = shopId),
        )
        assertThat(response.brandToken).isNull()
    }

    @Test
    fun `return brand token if shop ID is associated with brand`() {
        val posTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        val shopId = shopifyClient.getShop(posTester.posCredentials).shop?.id
        val response = internalGetBrandTokenFromShopIdBlockingServer.GetBrandTokenFromShopId(
            GetBrandTokenFromShopIdRequest(shopId = shopId),
        )
        assertThat(response.brandToken).isEqualTo(posTester.brandToken.id)
    }
}
