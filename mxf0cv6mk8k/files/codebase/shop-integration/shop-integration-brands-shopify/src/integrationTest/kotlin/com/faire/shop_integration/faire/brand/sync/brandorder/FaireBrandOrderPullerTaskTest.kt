package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.faire.buildConfiguredFaireProduct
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
internal class FaireBrandOrderPullerTaskTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `don't pull orders during initial link setup job`() {
        val faireProduct = createFaireProduct()
        val faireOption = faireProduct.options.single()
        val faireOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                items = listOf(
                    InternalOrderItem(
                        productOptionToken = faireOption.token,
                        productToken = faireProduct.token,
                    ),
                ),
            ),
        )

        val newBrandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().shopifyStoreId("any").completeIntegrationOnboarding().buildBrandTester()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            assertThat(session.createYawnCriteria(DbFaireBrandOrderTable).exists()).isFalse()
        }

        newBrandPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val tokenId = session.createYawnProjectedCriteria(DbFaireBrandOrderTable) { faireBrandOrders ->
                project(faireBrandOrders.token)
            }.uniqueResult()!!.id
            assertThat(tokenId).isEqualTo(faireOrder.token)
        }
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.buildConfiguredFaireProduct(brandsPosTester.brandToken)
    }
}
