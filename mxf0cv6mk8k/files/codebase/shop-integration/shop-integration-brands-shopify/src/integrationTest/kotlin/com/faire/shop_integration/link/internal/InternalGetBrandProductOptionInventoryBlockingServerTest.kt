package com.faire.shop_integration.link.internal

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryRequest
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.isBadRequestContaining
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/**
 * Covers the request-handling behavior that only this ingress point owns: brand-link/pos-type
 * guard clauses and input validation. Inventory-aggregation behavior for matched options is
 * covered by [BrandProductOptionInventoryServiceTest], a component test on the underlying service.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InternalGetBrandProductOptionInventoryBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var internalGetBrandProductOptionInventoryBlockingServer:
        InternalGetBrandProductOptionInventoryBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `returns empty map when brand has no active shopify integration`() {
        val brandTester = shopifySalesChannelBrandLinkTesterBuilder.get().skipLinking().buildBrandTester()

        val response = internalGetBrandProductOptionInventoryBlockingServer.GetBrandProductOptionInventory(
            request = GetBrandProductOptionInventoryRequest(
                brandToken = brandTester.brandToken.id,
                productOptionTokens = listOf(Token.generate<PRODUCT_OPTION>().id),
            ),
        )

        assertThat(response.productOptionTokenToAvailableQuantity).isEmpty()
    }

    @Test
    fun `returns empty map when brand has active non-shopify pos link`() {
        val brandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandTester.posLinkToken!!)
            dbPosLink.posType = RetailerPosType.SQUARE
            session.update(dbPosLink)
        }

        val response = internalGetBrandProductOptionInventoryBlockingServer.GetBrandProductOptionInventory(
            request = GetBrandProductOptionInventoryRequest(
                brandToken = brandTester.brandToken.id,
                productOptionTokens = listOf(Token.generate<PRODUCT_OPTION>().id),
            ),
        )

        assertThat(response.productOptionTokenToAvailableQuantity).isEmpty()
    }

    @Test
    fun `returns bad request when product option token list is too large`() {
        val brandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        val productOptionTokens = (1..1001).map { Token.generate<PRODUCT_OPTION>().id }

        assertThatThrownBy {
            internalGetBrandProductOptionInventoryBlockingServer.GetBrandProductOptionInventory(
                request = GetBrandProductOptionInventoryRequest(
                    brandToken = brandTester.brandToken.id,
                    productOptionTokens = productOptionTokens,
                ),
            )
        }.isBadRequestContaining("too many product option tokens")
    }
}
