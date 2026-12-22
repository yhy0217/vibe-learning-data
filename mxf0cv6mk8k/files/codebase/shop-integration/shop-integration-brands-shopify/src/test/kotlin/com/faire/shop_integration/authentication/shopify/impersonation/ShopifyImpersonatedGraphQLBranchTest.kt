package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.authentication.shopify.ShopifyJwtAuthenticator
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelGraphQLAction
import com.faire.shop_integration.syncpos.shopify.ShopifyGraphQLProxy
import io.mockk.every
import io.mockk.mockk
import misk.exceptions.UnauthenticatedException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val QUERY_REQUEST = """{"query":"{ shop { id name } }"}"""
private const val SHOPIFY_DENIAL = "shopify session token rejected"
private const val DESTINATION_DENIAL = "Impersonation token destination is not impersonable"

/**
 * Pins how `ShopifySalesChannelGraphQLAction.salesChannelGraphQL` chooses between its two callers. Lives beside the
 * impersonation unit tests because the branch it covers is the impersonation one.
 *
 * [shopifyGraphQLProxy] and [brandLinkScoping] are strict mocks on purpose: a denied
 * impersonation attempt must reach none of them, so any interaction fails the test. That is what "the action enters
 * Faire brand scope exactly once, only after the destination has resolved" means in practice.
 */
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonatedGraphQLBranchTest {
    private val shopifyGraphQLProxy = mockk<ShopifyGraphQLProxy>()
    private val shopifyJwtAuthenticator = mockk<ShopifyJwtAuthenticator>()
    private val impersonatedCallerResolver = mockk<ShopifyImpersonatedCallerResolver>()
    private val brandLinkScoping = mockk<BrandLinkScoping>()

    private val action = ShopifySalesChannelGraphQLAction(
        shopifyJwtAuthenticator = shopifyJwtAuthenticator,
        shopifyGraphQLProxy = shopifyGraphQLProxy,
        impersonatedCallerResolver = impersonatedCallerResolver,
        brandLinkScoping = brandLinkScoping,
    )

    @Test
    fun `surfaces the original Shopify denial when the request is not an impersonation request`() {
        val shopifyDenial = UnauthenticatedException(SHOPIFY_DENIAL)
        every { shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp() } throws shopifyDenial
        every { impersonatedCallerResolver.resolve() } returns null

        assertThatThrownBy { action.salesChannelGraphQL(QUERY_REQUEST) }
            .isSameAs(shopifyDenial)
    }

    @Test
    fun `surfaces the impersonation denial when a verified token names a destination it may not act as`() {
        every { shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp() } throws
            UnauthenticatedException(SHOPIFY_DENIAL)
        every { impersonatedCallerResolver.resolve() } throws UnauthenticatedException(DESTINATION_DENIAL)

        assertThatThrownBy { action.salesChannelGraphQL(QUERY_REQUEST) }
            .isInstanceOf<UnauthenticatedException>()
            .hasMessage(DESTINATION_DENIAL)
    }

    @Test
    fun `does not fall through to impersonation when the Shopify verify fails for another reason`() {
        every { shopifyJwtAuthenticator.getShopifyStoreIdForSalesChannelApp() } throws
            IllegalStateException(SHOPIFY_DENIAL)

        assertThatThrownBy { action.salesChannelGraphQL(QUERY_REQUEST) }
            .isInstanceOf<IllegalStateException>()
    }
}
