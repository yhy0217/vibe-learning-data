package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireBrandOrderPullEventListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `new brand order matches are properly created`() {
        val brandLink1Token = brandsPosTester.brandLinkToken!!

        val brandOrderTokens = mutableListOf<Token<BRAND_ORDER>>()
        repeat(3) {
            val product = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
            val productOption = product.options.single()
            val brandOrder = brandFaireInternalClient.createOrderWithDefaults(
                InternalBrandOrder(
                    items = listOf(InternalOrderItem(productOptionToken = productOption.token, productToken = product.token)),
                ),
            )
            brandOrderTokens.add(brandOrder.token!!.toToken())
        }

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val orderMatchOrderTokens = FaireBrandOrderMatchQueries.findByBrandLinkToken(session, brandLink1Token)
                .map { it.brand_order.token }
            assertThat(orderMatchOrderTokens).containsExactlyInAnyOrderElementsOf(brandOrderTokens)
        }
    }
}
