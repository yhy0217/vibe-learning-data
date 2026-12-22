package com.faire.product

import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.product_based_collections.getBrandProductBasedCollection
import com.faire.product_based_collections.updateProductBasedCollection
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Test cases for the ProductApi when apparel collection is enabled
 */
@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules")
internal class ProductApiWithProductBasedCollectionsTest {

    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var product: Product

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get()
            .setPrimaryCategory(Brand.PrimaryCategory.WOMENS_APPAREL)
            .setLeadTimeDays(5)
            .build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brand)
    }

    @Test
    @RunJobs
    fun `unpublishing the last product in a product collection causes collection to be ARCHIVED`() {
        val pbcTokens = (1..3)
            .map { index ->
                brandUser.createProductBasedCollection(
                    productBasedCollectionUtils.createProductBasedCollectionProto(
                        products = listOf(product),
                        brandToken = brand.token!!,
                        thumbnailImage = brandUser.uploadImage(),
                        name = "Starter Collection ${index + 1}",
                    ),
                )
            }
            .map { it.token!! }

        assertThat(product.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)

        val updatedProduct = serviceEventFixture.updateProduct(product.token!!.toToken<PRODUCT>()) {
            it.copy(lifecycleState = Product.LifecycleState.DRAFT)
        }
        assertThat(updatedProduct.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)

        assertThat(pbcTokens).allSatisfy { token ->
            val collection = brandUser.getBrandProductBasedCollection(token.toToken()).productCollection!!
            assertThat(collection.state).isEqualTo(ARCHIVED)
        }
    }

    @Test
    @RunJobs
    fun `deleting the last product belonging to a published apparel collection sets to ARCHIVED`() {
        val publishedPbcToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = PUBLISHED,
                name = PUBLISHED.name,
                brandToken = brand.token!!,
                thumbnailImage = BackendProductImageSelector.selectProductImage(product)!!,
            ),
        ).token!!

        val draftPbcToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = DRAFT,
                name = DRAFT.name,
                brandToken = brand.token!!,
                thumbnailImage = BackendProductImageSelector.selectProductImage(product)!!,
            ),
        ).token!!

        val archivedPbc = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                state = PUBLISHED,
                name = PUBLISHED.name,
                brandToken = brand.token!!,
                thumbnailImage = BackendProductImageSelector.selectProductImage(product)!!,
            ),
        )
        brandUser.updateProductBasedCollection(archivedPbc.copy(state = ARCHIVED))
        val archivedPbcToken = archivedPbc.token!!

        serviceEventFixture.deleteProduct(brand.token!!.toToken<BRAND>(), product.token!!.toToken<PRODUCT>())

        val publishedCollection = brandUser.getBrandProductBasedCollection(publishedPbcToken.toToken()).productCollection!!
        assertThat(publishedCollection.state).isEqualTo(ARCHIVED)

        val draftCollection = brandUser.getBrandProductBasedCollection(draftPbcToken.toToken()).productCollection!!
        assertThat(draftCollection.state).isEqualTo(DRAFT)

        val archivedCollection = brandUser.getBrandProductBasedCollection(archivedPbcToken.toToken()).productCollection!!
        assertThat(archivedCollection.state).isEqualTo(ARCHIVED)
    }
}
