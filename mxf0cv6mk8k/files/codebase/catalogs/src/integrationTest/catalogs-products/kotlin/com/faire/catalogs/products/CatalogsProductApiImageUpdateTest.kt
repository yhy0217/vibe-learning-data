package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.entities.DbCatalogProductOption.Companion.getProductOptionsByTokens
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * This test class is intended to verify that even if only the images are changed, the cached values for the product
 * and options are still updated correctly.
 * It was introduced when we added optimizations to reduce the number of parent bumps when images are changed.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiImageUpdateTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var wireCache: WireCache

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        adminUserTester = testScenario.adminUserTester
        brandUser = testScenario.brandUserTester
        brand = testScenario.brand
    }

    @Test
    fun `product version is updated when images are changed`() {
        val initialImage = Image(
            type = Image.Type.HERO,
            url = "http://initial.jpg",
            height = 100,
            width = 100,
        )
        val secondImage = Image(
            url = "http://another.jpg",
            height = 100,
            width = 100,
        )

        val product = productBuilderProvider.get()
            .setImages(listOf(initialImage, secondImage))
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .build(brand)

        val updatedProduct = product.copy(
            images = product.images.map { it.copy(tags = listOf("newtag")) },
        )

        val result = brandUser.updateProduct(
            updatedProduct.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
            ),
        ).product!!
        assertThat(result.version).isGreaterThan(product.version)
        assertThat(result.images).allSatisfy { image ->
            assertThat(image.tags).contains("newtag")
        }

        // check the cache just in case.
        val cachedProduct = wireCache.getProductsByTokens(
            localeKey = LocaleKey.ENGLISH,
            productTokens = listOf(product.token!!.toToken()),
        ).getValue(product.token!!.toToken())
        assertThat(cachedProduct.images).allSatisfy { image ->
            assertThat(image.tags).contains("newtag")
        }
    }

    @Test
    fun `updating images preserves type when product has two images with same URL`() {
        val sharedUrl = "http://shared-image.jpg"
        val heroImage = Image(
            type = Image.Type.HERO,
            url = sharedUrl,
            height = 100,
            width = 100,
        )
        val lifestyleImage = Image(
            type = Image.Type.LIFESTYLE,
            url = sharedUrl,
            height = 100,
            width = 100,
        )

        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, lifestyleImage))
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .build(brand)

        assertThat(product.images).hasSize(2)
        val originalTokens = product.images.mapToSet { it.token!! }
        assertThat(originalTokens).hasSize(2)

        val result = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
                images = product.images.map { it.copy(tags = it.tags + "updated") },
            ),
        ).product!!

        assertThat(result.images).hasSize(2)
        assertThat(result.images.mapToSet { it.token!! }).isEqualTo(originalTokens)
        assertThat(result.images.mapToSet { it.type })
            .containsExactlyInAnyOrder(Image.Type.HERO, Image.Type.LIFESTYLE)
    }

    @Test
    fun `updating image with correct token but no type inherits type from existing image with duplicate URL`() {
        val sharedUrl = "http://shared-image.jpg"
        val heroImage = Image(
            type = Image.Type.HERO,
            url = sharedUrl,
            height = 100,
            width = 100,
        )
        val productImage = Image(
            type = Image.Type.PRODUCT,
            url = sharedUrl,
            height = 100,
            width = 100,
        )

        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage))
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .build(brand)

        assertThat(product.images).hasSize(2)
        val heroToken = product.images.single { it.type == Image.Type.HERO }.token!!
        val productTypeToken = product.images.single { it.type == Image.Type.PRODUCT }.token!!

        val result = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
                images = listOf(
                    Image(
                        token = heroToken,
                        url = sharedUrl,
                        tags = listOf("updated"),
                    ),
                    Image(
                        token = productTypeToken,
                        url = sharedUrl,
                        tags = listOf("updated"),
                    ),
                ),
            ),
        ).product!!

        assertThat(result.images).hasSize(2)
        val resultHero = result.images.single { it.token == heroToken }
        val resultProduct = result.images.single { it.token == productTypeToken }
        assertThat(resultHero.type).isEqualTo(Image.Type.HERO)
        assertThat(resultProduct.type).isEqualTo(Image.Type.PRODUCT)
    }

    @Test
    fun `updating product with duplicate URL images and only URL matching does not cross-match`() {
        val sharedUrl = "http://shared-image.jpg"
        val heroImage = Image(
            type = Image.Type.HERO,
            url = sharedUrl,
            height = 100,
            width = 100,
        )
        val uniqueImage = Image(
            url = "http://unique-image.jpg",
            height = 100,
            width = 100,
        )

        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, uniqueImage))
            .setLifecycleState(Product.LifecycleState.UNPUBLISHED)
            .build(brand)

        val heroToken = product.images.single { it.type == Image.Type.HERO }.token!!
        val uniqueToken = product.images.single { it.type != Image.Type.HERO }.token!!

        val result = brandUser.updateProduct(
            product.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
                images = listOf(
                    product.images.single { it.token == heroToken }.copy(tags = listOf("hero_updated")),
                    product.images.single { it.token == uniqueToken }.copy(tags = listOf("unique_updated")),
                ),
            ),
        ).product!!

        assertThat(result.images).hasSize(2)
        assertThat(result.images.mapToSet { it.token }).containsExactlyInAnyOrder(heroToken, uniqueToken)
    }

    @Test
    fun `product option version is updated when images are changed`() {
        val initialImage = Image(
            type = Image.Type.HERO,
            url = "http://initial.jpg",
            height = 100,
            width = 100,
        )
        val product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("color", "red")), null) {
                images(listOf(initialImage))
            }
            .build(brand)

        val updatedProduct = product.toBrandProductUpdate().copy(
            options = product.options.map { option ->
                option.toBrandProductOptionUpdate().copy(
                    updateMask = FieldMaskBuilder<BrandProductOptionUpdate>().add(BrandProductOptionUpdate::images)
                        .build(),
                    images = option.images.map { it.copy(tags = listOf("newtag")) },
                )
            },
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
        )

        val result = brandUser.updateProduct(updatedProduct).product!!
        assertThat(result.version).isGreaterThan(product.version)
        assertThat(result.options).allSatisfy { option ->
            assertThat(option.images).allSatisfy { image ->
                assertThat(image.tags).contains("newtag")
            }
        }

        // check the cache just in case.
        val cachedOption = wireCache.getProductOptionsByTokens(
            localeKey = LocaleKey.ENGLISH,
            productOptionTokens = listOf(product.options.single().token!!.toToken()),
        ).getValue(product.options.single().token!!.toToken())
        assertThat(cachedOption.version).isGreaterThan(product.options.single().version)
        assertThat(cachedOption.images).allSatisfy { image ->
            assertThat(image.tags).contains("newtag")
        }
    }
}
