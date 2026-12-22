package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ProductEventConsumerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `consuming events works and syncs all fields`() {
        val bestImage = Image(token = Token.generate<IMAGE>().id, url = "https://example.com/image.jpeg")
        var createdFaireUpdatedAt: Instant? = null

        // Event published — entity is created with all synced fields.
        val productEvent = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Test Product",
            description = "A test description",
            unitMultiplier = 3L,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            bestImage = bestImage,
        )

        assertProduct(productEvent) {
            assertThat(brand_token).isEqualTo(brandToken)
            assertThat(name).isEqualTo("Test Product")
            assertThat(description).isEqualTo("A test description")
            assertThat(unitMultiplier).isEqualTo(3L)
            assertThat(lifecycle_state2).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(display_image_url).isEqualTo(bestImage.url)
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(faire_updated_at).isNotNull()
            createdFaireUpdatedAt = faire_updated_at
        }

        // Update event — mutable fields are updated.
        serviceEventFixture.updateProduct(productEvent.token) { event ->
            event.copy(
                name = "Updated Product",
                description = null,
                unitMultiplier = 5L,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                bestImage = null,
            )
        }

        assertProduct(productEvent) {
            assertThat(name).isEqualTo("Updated Product")
            assertThat(description).isNull()
            assertThat(unitMultiplier).isEqualTo(5L)
            assertThat(lifecycle_state2).isEqualTo(Product.LifecycleState.SOFT_DELETED)
            assertThat(display_image_url).isNull()
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(faire_updated_at).isEqualTo(createdFaireUpdatedAt)
        }
    }

    @Test
    fun `stale event is not consumed`() {
        val productEvent = serviceEventFixture.createProduct(name = "Original Name", brandToken = brandToken)

        serviceEventFixture.updateProduct(productEvent.token) { event ->
            event.copy(name = "Updated Name")
        }

        assertProduct(productEvent) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(sourceVersion).isEqualTo(2L)
        }

        // Publishing a lower-version event must not overwrite the entity.
        eventBus.simulatePublish(productEvent.copy(name = "Stale Name", version = 1L))

        assertProduct(productEvent) {
            assertThat(name).isEqualTo("Updated Name")
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `does not consume when brand has no active Shopify integration`() {
        val productEvent = serviceEventFixture.createProduct(brandToken = Token.generate<BRAND>())

        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandProductQueries.findByTokenOrNull(session, productEvent.token)).isNull()
        }
    }

    @Test
    fun `does not consume when brand link and pos link are both unlinked`() {
        val brandLinkId = brandsPosTester.getBrandLinkId()
        val posLinkId = brandsPosTester.posLinkId!!

        brandsPosTester.unlinkPos()
        val brandToken = brandsPosTester.brandToken

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load<DbBrandLink>(brandLinkId).linkState).isEqualTo(BrandLinkState.UNLINKED)
            assertThat(session.load<DbPosLink>(posLinkId).linkState).isEqualTo(PosLinkState.UNLINKED)
        }

        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandProductQueries.findByTokenOrNull(session, productEvent.token)).isNull()
        }
    }

    @Test
    fun `does not consume when pos link is linking but brand link is unlinked`() {
        val brandLinkId = brandsPosTester.getBrandLinkId()
        val posLinkId = brandsPosTester.posLinkId!!

        brandsPosTester.unlinkShopifySalesChannel()
        val brandToken = brandsPosTester.brandToken

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load<DbBrandLink>(brandLinkId).linkState).isEqualTo(BrandLinkState.UNLINKED)
            assertThat(session.load<DbPosLink>(posLinkId).linkState).isEqualTo(PosLinkState.LINKING)
        }

        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(FaireBrandProductQueries.findByTokenOrNull(session, productEvent.token)).isNull()
        }
    }

    private fun assertProduct(productEvent: ProductEvent, assertions: DbFaireBrandProduct.() -> Unit) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = FaireBrandProductQueries.findByTokenOrNull(session, productEvent.token)
            assertThat(dbProduct).isNotNull()
            dbProduct!!.assertions()
        }
    }
}
