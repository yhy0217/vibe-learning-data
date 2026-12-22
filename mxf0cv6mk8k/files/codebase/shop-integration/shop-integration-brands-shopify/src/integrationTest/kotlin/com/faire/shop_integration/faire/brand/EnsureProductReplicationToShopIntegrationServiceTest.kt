package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.buildConfiguredFaireProduct
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class EnsureProductReplicationToShopIntegrationServiceTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var ensureProductReplicationToShopIntegrationService: EnsureProductReplicationToShopIntegrationService

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var rpcClientRequestRecorder: FakeRpcClientRequestRecorder

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        rpcClientRequestRecorder.clear()
    }

    @Test
    fun `does not fetch entities from catalogs again after first forced replication`() {
        // Keep products out of local db so first check must force replication.
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        try {
            val product = productBuilderProvider.buildConfiguredFaireProduct(brandsPosTester.brandToken)
            val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

            ensureProductReplicationToShopIntegrationService.checkAndForceProductOptionReplication(setOf(productOptionToken))
            assertThat(
                rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload),
            ).isNotEmpty()

            ensureProductReplicationToShopIntegrationService.checkAndForceProductOptionReplication(setOf(productOptionToken))
            assertThat(
                rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload),
            ).isEmpty()
        } finally {
            eventBus.setEventConsumptionPaused<ProductEvent>(false)
            eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)
        }
    }
}
