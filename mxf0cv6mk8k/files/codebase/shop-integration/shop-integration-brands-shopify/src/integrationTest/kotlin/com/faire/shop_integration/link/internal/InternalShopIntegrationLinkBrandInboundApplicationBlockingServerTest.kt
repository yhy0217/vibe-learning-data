package com.faire.shop_integration.link.internal

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.LinkBrandInboundApplicationRequest
import com.faire.retailers.pos.internal.LinkBrandInboundApplicationResponse
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink.BrandInboundApplicationLinkState
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class InternalShopIntegrationLinkBrandInboundApplicationBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalShopIntegrationLinkBrandInboundApplicationBlockingServer:
        InternalShopIntegrationLinkBrandInboundApplicationBlockingServer

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val shopifyStoreId = ShopifyStoreId.fromMerchantId("fake-shopify-id")

    @BeforeEach
    fun setup() {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId.merchantId)
    }

    @Test
    fun `invalid brandInboundApplicationToken returns createdSuccessfully = false`() {
        val tempKey = generateTempPosLinkKey(shopifyStoreId)

        val response = directlyCallLinkBrandInboundApplication(
            temporaryPosLinkKey = tempKey,
            brandInboundApplicationToken = "invalid_token",
        )
        assertThat(response.createdSuccessfully).isFalse()
    }

    @Test
    fun `invalid temporaryPosLinkKey returns createdSuccessfully = false`() {
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()
        val response = directlyCallLinkBrandInboundApplication(
            temporaryPosLinkKey = "invalid_key",
            brandInboundApplicationToken = brandInboundApplicationToken.toString(),
        )
        assertThat(response.createdSuccessfully).isFalse()
    }

    @Test
    fun `expired temporaryPosLinkKey returns createdSuccessfully = false`() {
        val tempKey = generateTempPosLinkKey(shopifyStoreId)
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()

        clock.advance(3, TimeUnit.HOURS)

        val response = directlyCallLinkBrandInboundApplication(
            temporaryPosLinkKey = tempKey,
            brandInboundApplicationToken = brandInboundApplicationToken.toString(),
        )
        assertThat(response.createdSuccessfully).isFalse()
    }

    @Test
    fun `successfully create brand inbound application link`() {
        val tempKey = generateTempPosLinkKey(shopifyStoreId)
        val brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION> = Token.generate()

        val response = directlyCallLinkBrandInboundApplication(
            temporaryPosLinkKey = tempKey,
            brandInboundApplicationToken = brandInboundApplicationToken.toString(),
        )

        assertThat(response.createdSuccessfully).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val posLinkToken = temporaryPosLinkKeyCache.readCacheValue(tempKey)

            with(
                BrandInboundApplicationLinkQueries.findByInboundApplicationToken(
                    session = session,
                    token = brandInboundApplicationToken,
                ),
            ) {
                assertThat(posLink.token).isEqualTo(posLinkToken)
                assertThat(brandInboundApplicationToken).isEqualTo(brandInboundApplicationToken)
                assertThat(linkState).isEqualTo(BrandInboundApplicationLinkState.LINKED)
            }
        }
    }

    private fun generateTempPosLinkKey(shopifyStoreId: ShopifyStoreId): String {
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, shopifyStoreId)!!.token
        }
        return temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLinkToken)
    }

    private fun directlyCallLinkBrandInboundApplication(
        temporaryPosLinkKey: String?,
        brandInboundApplicationToken: String?,
    ): LinkBrandInboundApplicationResponse {
        return internalShopIntegrationLinkBrandInboundApplicationBlockingServer.LinkBrandInboundApplication(
            LinkBrandInboundApplicationRequest(
                temporaryPosLinkKey = temporaryPosLinkKey,
                brandInboundApplicationToken = brandInboundApplicationToken,
            ),
        )
    }
}
