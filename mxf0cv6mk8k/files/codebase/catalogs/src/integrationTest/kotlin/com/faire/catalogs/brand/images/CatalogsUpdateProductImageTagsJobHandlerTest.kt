package com.faire.catalogs.brand.images

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.getShopPreferences
import com.faire.catalogs.products.products
import com.faire.catalogs.products.updateShopPreferences
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.ProductImageTags.DEFAULT_APPAREL_PRODUCT_IMAGE_TAG
import com.faire.product.ProductImageTags.DEFAULT_PRODUCT_IMAGE_TAG
import com.faire.product.ProductImageTags.FIT_IMAGE_TAG
import com.faire.product.getOption
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsUpdateProductImageTagsJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `product image adjustments from shop preferences will replace existing image adjustment tags`() {
        // Set an initial image tag preference in case the scenario already includes one;
        // The preferences will only update if they've been changed to new values
        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = DEFAULT_APPAREL_PRODUCT_IMAGE_TAG),
        )

        val product = productBuilderProvider.get()
            .setImages(listOf(brandUser.uploadImage().copy(tags = listOf(DEFAULT_PRODUCT_IMAGE_TAG))))
            .build(brand)
        assertThat(product.images.single().tags).containsExactly(DEFAULT_PRODUCT_IMAGE_TAG)

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = FIT_IMAGE_TAG),
        )

        // Expect job to clean up fill before applying fit
        val updatedProductWithFit = brandUser.getProduct(product.token!!)
        assertThat(updatedProductWithFit.images.single().tags).containsExactly(FIT_IMAGE_TAG)

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = DEFAULT_PRODUCT_IMAGE_TAG),
        )

        // Expect job to clean up fit before applying fill
        val updatedProductWithFill = brandUser.getProduct(product.token!!)
        assertThat(updatedProductWithFill.images.single().tags).containsExactly(DEFAULT_PRODUCT_IMAGE_TAG)
    }

    @Test
    fun `product image padding tag gets set from preferences and propagated to options`() {
        val optionWithImage1 = ProductOption(
            variations = listOf(ProductVariation("val", "1")),
            images = listOf(Image(url = "http://example.com/1.png")),
        )

        val optionWithImage2 = ProductOption(
            variations = listOf(ProductVariation("val", "2")),
            images = listOf(Image(url = "http://example.com/2.png")),
        )

        val optionWithoutImage = ProductOption(
            variations = listOf(ProductVariation("val", "3")),
        )

        val productWithoutTags = productBuilderProvider.get()
            .setName("productWithoutTags")
            .addProductOptions(optionWithImage1, optionWithImage2, optionWithoutImage)
            .build(brand)

        with(productWithoutTags) {
            assertThat(images.single().tags).contains(DEFAULT_PRODUCT_IMAGE_TAG)
            assertThat(images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("1").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("2").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("3").images).isEmpty()
        }

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = DEFAULT_APPAREL_PRODUCT_IMAGE_TAG),
        )

        val productWithTags = productBuilderProvider.get()
            .setName("productWithTags")
            .addProductOptions(optionWithImage1, optionWithImage2, optionWithoutImage)
            .build(brand)

        with(productWithTags) {
            assertThat(images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("1").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("2").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("3").images).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `product image padding tag gets added to existing images`() {
        val optionWithImage1 = ProductOption(
            variations = listOf(ProductVariation("val", "v1")),
            images = listOf(Image(url = "http://example.com/1.png")),
        )

        val optionWithImage2 = ProductOption(
            variations = listOf(ProductVariation("val", "v2")),
            images = listOf(Image(url = "http://example.com/2.png")),
        )

        val optionWithoutImage = ProductOption(
            variations = listOf(ProductVariation("val", "v3")),
        )

        val productWithoutTags = productBuilderProvider.get()
            .setName("productWithoutTags")
            .addProductOptions(optionWithImage1, optionWithImage2, optionWithoutImage)
            .build(brand)

        with(productWithoutTags) {
            assertThat(images.single().tags).contains(DEFAULT_PRODUCT_IMAGE_TAG)
            assertThat(images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v1").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v2").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v3").images).isEmpty()
        }

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = DEFAULT_APPAREL_PRODUCT_IMAGE_TAG),
        )

        with(brandUser.products.single()) {
            assertThat(images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v2").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v1").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v3").images).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `product image padding tag gets removed from existing images`() {
        val optionWithImage1 = ProductOption(
            variations = listOf(ProductVariation("val", "v1")),
            images = listOf(Image(url = "http://example.com/1.png")),
        )

        val optionWithImage2 = ProductOption(
            variations = listOf(ProductVariation("val", "v2")),
            images = listOf(Image(url = "http://example.com/2.png")),
        )

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = DEFAULT_APPAREL_PRODUCT_IMAGE_TAG),
        )

        val productWithTags = productBuilderProvider.get()
            .setName("productWithTags")
            .addProductOptions(optionWithImage1, optionWithImage2)
            .build(brand)

        with(productWithTags) {
            assertThat(images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v1").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v2").images.single().tags).contains(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
        }

        brandUser.updateShopPreferences(
            brandUser.getShopPreferences().copy(productImageTags = null),
        )

        with(brandUser.products.single()) {
            assertThat(images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v2").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
            assertThat(getOption("v1").images.single().tags).doesNotContain(DEFAULT_APPAREL_PRODUCT_IMAGE_TAG)
        }
    }
}
