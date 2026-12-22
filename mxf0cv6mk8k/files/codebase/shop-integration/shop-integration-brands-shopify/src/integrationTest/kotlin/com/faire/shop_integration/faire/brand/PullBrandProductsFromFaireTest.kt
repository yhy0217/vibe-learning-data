package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.configureFaireProduct
import com.faire.test.shop_integration.clients.faire.uniqueOptionBrandCode
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class PullBrandProductsFromFaireTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `pull new product from Faire`() {
        val faireCreationInstant = clock.currentInstant()
        val creationDateTime = clock.currentDateTime()
        val product = createFaireProduct(name = "PRODUCT NAME")

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()

        val brandLinkId = brandsPosTester.getBrandLinkId()
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbFaireBrandProductTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(product.token)
                assertThat(name).isEqualTo("PRODUCT NAME")
                assertThat(lifecycle_state2).isEqualTo(LifecycleState.UNPUBLISHED)
                assertThat(faire_created_at).isEqualTo(faireCreationInstant)
                assertThat(faire_updated_at).isEqualTo(faireCreationInstant)
                assertThat(createdAt).isEqualTo(creationDateTime)
                assertThat(updatedAt).isEqualTo(creationDateTime)
            }
            with(session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(product.options.single().token)
                assertThat(lifecycle_state2).isEqualTo(LifecycleState.UNPUBLISHED)
                assertThat(faire_created_at).isEqualTo(faireCreationInstant)
                assertThat(faire_updated_at).isEqualTo(faireCreationInstant)
                assertThat(createdAt).isEqualTo(creationDateTime)
                assertThat(updatedAt).isEqualTo(creationDateTime)
            }
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(product.options.single().token)
                assertThat(pos_product_option?.external_id).isNull()
                assertThat(brand_link.id).isEqualTo(brandLinkId)
                assertThat(match_status).isEqualTo(MatchStatus.UNMATCHED)
            }
        }
    }

    @Test
    fun `only pull updated products from Faire`() {
        val creationInstant = clock.currentInstant()
        val product = createFaireProduct(
            name = "PRODUCT NAME",
            optionLifecycleState = LifecycleState.PUBLISHED,
        )

        brandsPosTester.runFaireBrandPullTasks()

        clock.advance(1, TimeUnit.DAYS)
        val faireUpdateInstant = clock.currentInstant()

        val updatedProductImage = Image(url = "cdn.faire.com/updated-product-image-url.jpg")
        serviceEventFixture.updateProduct(product.token!!.toToken()) { event ->
            event.copy(
                name = "UPDATED NAME",
                images = listOf(updatedProductImage),
                bestImage = updatedProductImage,
                lifecycleState = LifecycleState.PUBLISHED,
            )
        }
        serviceEventFixture.updateProductOption(product.options.single().token!!.toToken()) { event ->
            event.copy(
                brandCode = "UPDATED ABC-123",
                lifecycleState = LifecycleState.PUBLISHED,
            )
        }

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbFaireBrandProductTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(product.token)
                assertThat(name).isEqualTo("UPDATED NAME")
                assertThat(display_image_url).isEqualTo("cdn.faire.com/updated-product-image-url.jpg")
                assertThat(lifecycle_state2).isEqualTo(LifecycleState.PUBLISHED)
                assertThat(faire_created_at).isEqualTo(creationInstant)
                // ProductEvent only carries createdAt, not updatedAt, so faire_updated_at stays at creation time
                assertThat(faire_updated_at).isEqualTo(creationInstant)
                assertThat(createdAt).isEqualTo(creationInstant.toDateTime())
                // Entity is updated when the event is consumed during updateProduct(), not during
                // runFaireBrandPullTasks()
                assertThat(updatedAt).isEqualTo(faireUpdateInstant.toDateTime())
            }
            with(session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(product.options.single().token)
                assertThat(sku).isEqualTo("UPDATED ABC-123")
                assertThat(lifecycle_state2).isEqualTo(LifecycleState.PUBLISHED)
                assertThat(faire_created_at).isEqualTo(creationInstant)
                assertThat(faire_updated_at).isEqualTo(creationInstant)
                assertThat(createdAt).isEqualTo(creationInstant.toDateTime())
                assertThat(updatedAt).isEqualTo(faireUpdateInstant.toDateTime())
            }
        }
    }

    @Test
    fun `update nullable properties with null values`() {
        val product = createFaireProduct(optionBrandCode = productBuilderProvider.get().uniqueOptionBrandCode())
        val productOption = product.options.single()

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()

        serviceEventFixture.updateProductOption(productOption.token!!.toToken()) { event ->
            event.copy(
                images = listOf(),
                bestImage = null,
                brandCode = null,
            )
        }

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbFaireBrandProductTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(product.token)
                assertThat(name).isEqualTo(product.name)
                assertThat(display_image_url).isNull()
                assertThat(lifecycle_state2).isEqualTo(product.lifecycleState)
            }
            with(session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!) {
                assertThat(token.id).isEqualTo(productOption.token)
                assertThat(name).isEqualTo(productOption.name)
                assertThat(display_image_url).isNull()
                assertThat(sku).isNull()
                assertThat(lifecycle_state2).isEqualTo(productOption.lifecycleState)
            }
        }

        // Empty-string SKUs should be trimmed to null
        serviceEventFixture.updateProductOption(productOption.token!!.toToken()) { event ->
            event.copy(brandCode = "")
        }

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            assertThat(session.createYawnCriteria(DbFaireBrandProductOptionTable).uniqueResult()!!.sku).isNull()
        }
    }

    @Test
    fun `deleted faire products create deleted product option matches when pulled`() {
        val faireProduct = createFaireProduct(optionBrandCode = productBuilderProvider.get().uniqueOptionBrandCode())
        val faireProductOption = faireProduct.options.single()
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProduct.token!!.toToken(),
        )

        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(faire_product_option.lifecycle_state2).isEqualTo(LifecycleState.SOFT_DELETED)
                assertThat(match_status).isEqualTo(MatchStatus.DELETED)
            }
        }
    }

    @Test
    fun `product option match status is set to DELETED when product is DELETED but option is PUBLISHED`() {
        val createdProduct = createFaireProduct(
            productLifecycleState = LifecycleState.SOFT_DELETED,
            optionLifecycleState = LifecycleState.PUBLISHED,
        )
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(createdProduct.options.single().token)
                assertThat(faire_product_option.product.lifecycle_state2).isEqualTo(LifecycleState.SOFT_DELETED)
                assertThat(faire_product_option.lifecycle_state2).isEqualTo(LifecycleState.PUBLISHED)
                assertThat(match_status).isEqualTo(MatchStatus.DELETED)
            }
        }
    }

    private fun createFaireProduct(
        name: String? = null,
        productLifecycleState: LifecycleState = LifecycleState.UNPUBLISHED,
        optionLifecycleState: LifecycleState = productLifecycleState,
        optionBrandCode: String? = null,
    ): Product {
        return productBuilderProvider.get()
            .configureFaireProduct(
                name = name,
                productLifecycleState = productLifecycleState,
                optionLifecycleState = optionLifecycleState,
                optionBrandCode = optionBrandCode,
            )
            .build(brandsPosTester.brandToken)
    }
}
