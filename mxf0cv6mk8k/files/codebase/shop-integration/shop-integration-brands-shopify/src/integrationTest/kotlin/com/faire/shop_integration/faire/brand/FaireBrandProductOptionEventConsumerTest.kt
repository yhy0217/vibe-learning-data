package com.faire.shop_integration.faire.brand

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class FaireBrandProductOptionEventConsumerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    @Named("CatalogRpcRecorder")
    private lateinit var rpcClientRequestRecorder: FakeRpcClientRequestRecorder

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer:
        FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester().brandToken
    }

    @Test
    fun `consuming events creates entity with correct fields`() {
        val bestImage = Image(
            token = Token.generate<IMAGE>().id,
            url = "https://example.com/image.jpeg",
        )

        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            name = "Test Option",
            brandCode = "SKU-123",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            bestImage = bestImage,
        )

        assertProductOption(productOptionEvent) {
            assertThat(name).isEqualTo("Test Option")
            assertThat(sku).isEqualTo("SKU-123")
            assertThat(lifecycle_state2).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(display_image_url).isEqualTo(bestImage.url)
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(productToken).isEqualTo(productEvent.token)
            assertThat(productId).isEqualTo(product.id)
            assertThat(faire_created_at).isNotNull()
            assertThat(faire_updated_at).isNotNull()
        }
    }

    @Test
    fun `consuming events creates variations with correct values`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "Large"),
            ),
        )

        assertProductOption(productOptionEvent) {
            assertThat(variations).hasSize(2)

            val colorVariation = variations.single { it.name == "Color" }
            assertThat(colorVariation.value).isEqualTo("Red")
            assertThat(colorVariation.productVariationOrder).isEqualTo(0)
            assertThat(colorVariation.productOptionToken).isEqualTo(productOptionEvent.token)
            assertThat(colorVariation.productOptionId).isEqualTo(id)

            val sizeVariation = variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Large")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(1)
            assertThat(sizeVariation.productOptionToken).isEqualTo(productOptionEvent.token)
            assertThat(sizeVariation.productOptionId).isEqualTo(id)
        }
    }

    @Test
    fun `update event updates fields and variations`() {
        var createdFaireUpdatedAt: Instant? = null
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            name = "Original Name",
            brandCode = "SKU-1",
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
            ),
        )

        assertProductOption(productOptionEvent) {
            assertThat(faire_updated_at).isNotNull()
            createdFaireUpdatedAt = faire_updated_at
        }

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(
                name = "Updated Name",
                brandCode = "SKU-2",
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
                    ProductOptionEvent.ProductVariation(name = "Size", value = "Medium"),
                ),
            )
        }

        assertProductOption(productOptionEvent) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(sku).isEqualTo("SKU-2")
            assertThat(lifecycle_state2).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            assertThat(sourceVersion).isEqualTo(2L)

            assertThat(variations).hasSize(2)
            val sizeVariation = variations.single { it.name == "Size" }
            assertThat(sizeVariation.value).isEqualTo("Medium")
            assertThat(sizeVariation.productVariationOrder).isEqualTo(1)
            assertThat(faire_updated_at).isEqualTo(createdFaireUpdatedAt)
        }
    }

    @Test
    fun `stale event is not consumed`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            name = "Original Name",
        )

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(name = "Updated Name")
        }

        assertProductOption(productOptionEvent) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(sourceVersion).isEqualTo(2L)
        }

        eventBus.simulatePublish(productOptionEvent.copy(name = "Stale Name", version = 1L))

        assertProductOption(productOptionEvent) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `variation removal deletes from DB`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
                ProductOptionEvent.ProductVariation(name = "Size", value = "Large"),
            ),
        )

        assertProductOption(productOptionEvent) {
            assertThat(variations).hasSize(2)
        }

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(name = "Color", value = "Red"),
                ),
            )
        }

        assertProductOption(productOptionEvent) {
            assertThat(variations).hasSize(1)
            assertThat(variations.single().name).isEqualTo("Color")
        }
    }

    @Test
    fun `blank brandCode is stored as null sku`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            brandCode = "   ",
        )

        assertProductOption(productOptionEvent) {
            assertThat(sku).isNull()
        }
    }

    @Test
    fun `consuming product option event force replicates missing parent product`() {
        val nonExistentProductToken = Token.generate<PRODUCT>()
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brandToken,
            productToken = nonExistentProductToken,
        )

        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = nonExistentProductToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByTokenOrNull(session, nonExistentProductToken)
            assertThat(dbProduct).isNotNull()
        }
    }

    @Test
    fun `consuming product option event does not fetch product when parent already exists`() {
        val existingProductEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload)

        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = existingProductEvent.token,
        )

        val requests = rpcClientRequestRecorder.takeRequests(CatalogsRPCServiceClient::InternalFetchEntityEventPayload)
        assertThat(requests).isEmpty()
    }

    @Test
    fun `consuming a product option event creates an UNMATCHED match row`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            assertThat(dbBrandLink).isNotNull()

            val dbMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink!!.id,
                faireOptionTokens = listOf(productOptionEvent.token),
            )
            assertThat(dbMatches).hasSize(1)
            assertThat(dbMatches.single().match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `updating a product option does not create a duplicate match row`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            name = "Original Name",
        )

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(name = "Updated Name")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            assertThat(dbBrandLink).isNotNull()

            val dbMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink!!.id,
                faireOptionTokens = listOf(productOptionEvent.token),
            )
            assertThat(dbMatches).hasSize(1)
            assertThat(dbMatches.single().match_status).isEqualTo(MatchStatus.UNMATCHED)
        }
    }

    @Test
    fun `consuming a soft-deleted product option event marks the match as DELETED`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
        )

        serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            assertThat(dbBrandLink).isNotNull()

            val dbMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink!!.id,
                faireOptionTokens = listOf(productOptionEvent.token),
            )
            assertThat(dbMatches).hasSize(1)
            // No POS option is linked (UNMATCHED), so both sides are considered deleted -> DELETED
            assertThat(dbMatches.single().match_status).isEqualTo(MatchStatus.DELETED)
        }
    }

    @Test
    fun `consuming a newly seen soft-deleted product option event creates a DELETED match row`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productEvent.token,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            assertThat(dbBrandLink).isNotNull()

            val dbMatches = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink!!.id,
                faireOptionTokens = listOf(productOptionEvent.token),
            )
            assertThat(dbMatches).hasSize(1)
            // Match row is created (UNMATCHED) then immediately recomputed to DELETED because
            // the option has no POS option linked and is soft-deleted from Faire
            assertThat(dbMatches.single().match_status).isEqualTo(MatchStatus.DELETED)
        }
    }

    private fun assertProductOption(
        productOptionEvent: ProductOptionEvent,
        assertions: DbFaireBrandProductOption.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbOption = FaireBrandProductOptionQueries.findByTokenOrNull(session, productOptionEvent.token)
            assertThat(dbOption).isNotNull()
            dbOption!!.assertions()
        }
    }
}
