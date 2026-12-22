package com.faire.catalogs.images

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.ProductManagerImageManipulator
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.retrofit.safeExecute
import com.faire.images.FakeInternalImageServiceApi
import com.faire.images.ImageEvent
import com.faire.images.toImage
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val optionUpdateMask = FieldMaskTree.create<BrandProductOptionUpdate>(
    FieldMaskBuilder<BrandProductOptionUpdate>()
        .add(BrandProductOptionUpdate::images)
        .build(),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductManagerImageManipulatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productManagerImageManipulator: ProductManagerImageManipulator

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var existingImage: Image
    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var image1: Image
    private lateinit var image2: Image

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        val existingImageToken = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE)
        internalImageServiceApi.addFakeImages(existingImageToken.id)

        existingImage = internalImageServiceApi.updateImages(
            UpdateImagesRequest(
                imageUpdates = listOf(
                    UpdateImagesRequest.ImageUpdate(
                        token = existingImageToken.id,
                        sequence = 0,
                        tags = listOf("existing"),
                    ),
                ),
            ),
        ).safeExecute().success!!
            .images.single().toImage()

        image1 = Image(
            type = Image.Type.HERO,
            url = "http://a.jpg",
            height = 100,
            width = 100,
        )
        image2 = Image(
            type = Image.Type.HERO,
            url = "http://z.jpg",
            height = 100,
            width = 100,
        )

        product = productBuilderProvider.get()
            .setImages(listOf(existingImage))
            .setLifecycleState(UNPUBLISHED)
            .addProductOption(listOf(ProductVariation("color", "red")), null) {
                images(listOf(image1))
            }
            .addProductOption(listOf(ProductVariation("color", "blue")), null) {
                images(listOf(image2))
            }
            .build(brand)

        // Clear the existing events, ensure tests are more accurate
        eventBus.clearEvents<ImageEvent>()
        internalImageServiceApi.clearCallCounts()
    }

    @Test
    fun `updateImages throws if more than one HERO image is provided`() {
        assertThatThrownBy {
            productManagerImageManipulator.updateImages(
                existingImages = setOf(existingImage),
                displayableEntityHumanIdentifier = "identifier",
                ownerUserToken = "u_123".toToken(),
                images = listOf(Image(type = Image.Type.HERO), Image(type = Image.Type.HERO)),
            )
        }.isBadRequest()
    }

    @Test
    fun `batches create and update operations when setting is on`() {
        val optionImage = Image(
            url = "https://example.com/ghost.jpg",
            type = Image.Type.HERO,
            sequence = 0,
            tags = listOf(),
            width = 100,
            height = 100,
        )

        // Create flow has no persisted image parents yet, so every payload image must go through Images service and
        // exercise the lazy owner path.
        val responseData = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productDataWithImages(listOf(existingImage)).copy(
                validatedOptions = listOf(
                    optionDataWithImages(listOf(optionImage.copy(url = optionImage.url + "1"))),
                    optionDataWithImages(listOf(optionImage.copy(url = optionImage.url + "2"))),
                ),
            ),
            productToken = null,
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
            ),
        )

        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(1)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(0)

        val responseImages = responseData.extractAllImages()
        assertThat(responseImages).hasSize(3)
        assertThat(responseImages).allSatisfy { assertThat(it.token).isNotNull() }
        // The lazy owner read must still happen for actual creates so Images service receives the brand owner.
        assertThat(
            responseImages.map { image ->
                internalImageServiceApi.images.getValue(image.token!!.toToken<IMAGE>()).ownerUserToken
            },
        ).containsOnly(brand.ownerUserToken!!.id)

        assertThat(responseData.images.single().url).isEqualTo(existingImage.url)
        assertThat(responseData.validatedOptions.first().option.images.single().url).isEqualTo(optionImage.url + "1")
        assertThat(responseData.validatedOptions[1].option.images.single().url).isEqualTo(optionImage.url + "2")
    }

    @Test
    fun `product data without image changes skips image processing`() {
        val productData = productDataWithImages(product.images).copy(
            brandToken = tokenGenerator.generateToken<BRAND>(BRAND).id,
            name = "Updated Product Name",
        )

        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .build(),
            ),
        )

        assertThat(result).isEqualTo(productData)
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `empty option image update skips image processing while preserving clear payload`() {
        val productData = productDataWithImages(listOf()).copy(
            brandToken = tokenGenerator.generateToken<BRAND>(BRAND).id,
            validatedOptions = listOf(
                optionDataWithImages(
                    images = listOf(),
                    token = product.options.first().token!!.toToken(),
                ),
            ),
        )

        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .build(),
            ),
        )

        assertThat(result).isEqualTo(productData)
        assertThat(result.validatedOptions.single().option.images).isEmpty()
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `existing image update skips brand owner lookup`() {
        val updatedImage = product.images.single().copy(tags = listOf("updated"))
        // This brand token has no replicated brand row; the update should not need one because it only mutates an
        // existing image token.
        val productData = productDataWithImages(listOf(updatedImage)).copy(
            brandToken = tokenGenerator.generateToken<BRAND>(BRAND).id,
        )

        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        with(result.images.single()) {
            assertThat(token).isEqualTo(product.images.single().token)
            assertThat(tags).contains("updated")
        }
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(1)
    }

    @Test
    fun `should create images if existing image is duplicated on another parent`() {
        val originalProductImageToken = product.images.single().token
        val optionToken1 = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val option1ImageToken = product.options[0].images.single().token!!.toToken<PRODUCT_OPTION>()
        val optionToken2 = product.options[1].token!!.toToken<PRODUCT_OPTION>()
        val option2ImageToken = product.options[1].images.single().token!!.toToken<PRODUCT_OPTION>()
        // Images at the product level and option level. All are new, since there are no tokens anywhere
        val responseData = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productDataWithImages(listOf(existingImage.copy(tags = listOf("newtag")))).copy(
                validatedOptions = listOf(
                    optionDataWithImages(
                        listOf(
                            existingImage.copy(tags = listOf("newtag")),
                            product.options[0].images.single().copy(tags = listOf("newtag")),
                        ),
                        optionToken1,
                    ),
                    optionDataWithImages(
                        listOf(
                            existingImage.copy(tags = listOf("newtag")),
                            product.options[1].images.single().copy(tags = listOf("newtag")),
                        ),
                        optionToken2,
                    ),
                ),
            ),
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::images).build(),
            ),
        )

        // the product-level image should have been updated, and the option level ones created since they can't reuse
        // the same existing image.
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(1)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(1)

        val responseImages = responseData.extractAllImages()
        assertThat(responseImages).hasSize(5)
        assertThat(responseImages).allSatisfy { assertThat(it.token).isNotNull() }

        // The product image with the existing image URL should be updated, while the option ones should have been created.
        // Additionally, the original option images are updated with new tags.
        with(responseData.images.single()) {
            assertThat(url).isEqualTo(existingImage.url)
            assertThat(tags).contains("newtag")
            assertThat(token).isEqualTo(originalProductImageToken)
        }

        with(responseData.validatedOptions.single { it.option.token == optionToken1.id }.option.images) {
            val updatedImage = this.single { it.token == product.options[0].images.single().token }
            val newImage = this.single { it.url == existingImage.url }
            assertThat(newImage.token).isNotEqualTo(originalProductImageToken)
            assertThat(updatedImage.token).isEqualTo(option1ImageToken.id)
            assertThat(this).allSatisfy {
                assertThat(it.tags).contains("newtag")
            }
        }

        with(responseData.validatedOptions.single { it.option.token == optionToken2.id }.option.images) {
            val updatedImage = this.single { it.token == product.options[1].images.single().token }
            val newImage = this.single { it.url == existingImage.url }
            assertThat(newImage.token).isNotEqualTo(originalProductImageToken)
            assertThat(updatedImage.token).isEqualTo(option2ImageToken.id)
            assertThat(this).allSatisfy {
                assertThat(it.tags).contains("newtag")
            }
        }
    }

    @Test
    fun `fetchImagesForProduct returns only product image parent when options are not selected`() {
        val productToken = product.token!!.toToken<PRODUCT>()

        val productImages = productManagerImageManipulator.fetchImagesForProduct(
            productToken = productToken,
            includeProductImages = true,
            productOptionTokens = setOf(),
        )

        with(productImages) {
            assertThat(keys).containsExactly(productToken)
            assertThat(getValue(productToken).map { it.token }).containsExactly(product.images.single().token)
        }
    }

    @Test
    fun `fetchImagesForProduct returns only selected option image parent`() {
        val productToken = product.token!!.toToken<PRODUCT>()
        val selectedOption = product.options[0]
        val selectedOptionToken = selectedOption.token!!.toToken<PRODUCT_OPTION>()

        val optionImages = productManagerImageManipulator.fetchImagesForProduct(
            productToken = productToken,
            includeProductImages = false,
            productOptionTokens = setOf(selectedOptionToken),
        )

        with(optionImages) {
            assertThat(keys).containsExactly(selectedOptionToken)
            assertThat(getValue(selectedOptionToken).map { it.token }).containsExactly(selectedOption.images.single().token)
        }
    }

    private fun ValidatedProductData.extractAllImages(): List<Image> {
        return images + validatedOptions.flatMap { it.option.images }
    }

    private fun productDataWithImages(images: List<Image>): ValidatedProductData {
        return ValidatedProductData(
            brandToken = brand.token.id,
            name = null,
            shortDescription = null,
            description = null,
            unitMultiplier = null,
            makerBestSeller = null,
            makerRelativePosition = null,
            backorderedUntilDate = null,
            idempotenceToken = null,
            madeInCountry = null,
            minOrderQuantity = null,
            perStyleMinOrderQuantity = null,
            variationMap = null,
            preorderable = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            orderByDate = null,
            keepActivePastOrderByDate = null,
            saleState = null,
            lifecycleState = null,
            allowSalesWhenOutOfStock = null,
            taxonomyType = null,
            createdWith = null,
            testerPrices = listOf(),
            validatedOptions = listOf(),
            images = images,
            customizations = listOf(),
            customizationsV2 = null,
            productInformation = listOf(),
            attributeValues = listOf(),
            translationOverrides = listOf(),
            merchandisingType = null,
        )
    }

    private fun optionDataWithImages(
        images: List<Image>,
        token: Token<PRODUCT_OPTION>? = null,
    ): ValidatedProductOptionData {
        return ValidatedProductOptionData(
            option = BrandProductOptionUpdate(
                token = token?.id,
                images = images,
            ),
            prices = mapOf(),
            globalTradeItemNumber = null,
            updateMask = optionUpdateMask,
        )
    }

    @Test
    fun `product update with same hero count should skip hero image count validation`() {
        // Create a product with 1 HERO image
        val heroImage = existingImage.copy(type = Image.Type.HERO)
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage))
            .setLifecycleState(UNPUBLISHED)
            .setName("Test Product")
            .build(brand)

        // Update product name WITHOUT changing images (hero count stays at 1)
        val productData = productDataWithImages(product.images).copy(
            name = "Updated Product Name",
        )

        // This should NOT throw because hero count stays at 1 (not increasing)
        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::name)
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        assertThat(result.name).isEqualTo("Updated Product Name")
        assertThat(result.images.count { it.type == Image.Type.HERO }).isEqualTo(1)
    }

    @Test
    fun `product update with new image should trigger validation`() {
        // Create a product with 1 existing hero image
        val existingHeroImage = existingImage.copy(type = Image.Type.HERO)
        val productWithOneHeroImage = productBuilderProvider.get()
            .setImages(listOf(existingHeroImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Try to add a second hero image (new image without token)
        val newHeroImage = Image(
            url = "http://new-hero.jpg",
            type = Image.Type.HERO,
            height = 100,
            width = 100,
        )

        val productData = productDataWithImages(
            listOf(existingHeroImage, newHeroImage),
        )

        // This SHOULD throw because we're adding a new image that creates 2 hero images
        assertThatThrownBy {
            productManagerImageManipulator.createAndUpdateImagesForProductData(
                productData = productData,
                productToken = productWithOneHeroImage.token!!.toToken(),
                productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                    FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::images)
                        .build(),
                ),
            )
        }.isBadRequest()
            .hasMessageContaining("Attempted to update image for 'New product' with 2 hero images")
    }

    @Test
    fun `product update increasing hero count should trigger validation and fail`() {
        // Create a product with 1 HERO and 1 PRODUCT image
        val heroImage = existingImage.copy(type = Image.Type.HERO, token = "i_hero")
        val productImage = existingImage.copy(type = Image.Type.PRODUCT, token = "i_product", url = "http://product.jpg")
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Try to change the PRODUCT image to HERO (this increases hero count from 1 -> 2)
        val updatedHeroImage = heroImage.copy(type = Image.Type.HERO)
        val changedToHeroImage = productImage.copy(type = Image.Type.HERO) // Changed from PRODUCT to HERO

        val productData = productDataWithImages(
            listOf(updatedHeroImage, changedToHeroImage),
        )

        // This SHOULD throw because hero count increased (1 -> 2)
        assertThatThrownBy {
            productManagerImageManipulator.createAndUpdateImagesForProductData(
                productData = productData,
                productToken = product.token!!.toToken(),
                productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                    FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::images)
                        .build(),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `product update decreasing hero count should skip validation and succeed`() {
        // Create a product with 1 HERO image
        val heroImage = existingImage.copy(type = Image.Type.HERO)
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Remove the hero image (decreasing hero count from 1 -> 0)
        // This should be allowed (validation skipped because count decreased)
        val productData = productDataWithImages(listOf())

        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        assertThat(result.images.count { it.type == Image.Type.HERO }).isEqualTo(0) // Hero count decreased
    }

    @Test
    fun `product update reordering existing images should skip validation and succeed`() {
        // Create a product with 1 HERO and 1 PRODUCT image
        val heroImage = existingImage.copy(type = Image.Type.HERO)
        val productImage = existingImage.copy(type = Image.Type.PRODUCT, url = "http://product.jpg")
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Get the actual tokens from the created product
        val createdHeroImage = product.images[0]
        val createdProductImage = product.images[1]

        // Reorder the images but keep the same types
        val productData = productDataWithImages(
            listOf(createdProductImage, createdHeroImage), // Reordered
        )

        // This should succeed - validation skipped (hero count stays at 1)
        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        // Reordering succeeded - verify the order changed
        assertThat(result.images).hasSize(2)
        assertThat(result.images[0].token).isEqualTo(createdProductImage.token)
        assertThat(result.images[1].token).isEqualTo(createdHeroImage.token)
    }

    @Test
    fun `product update changing type from HERO to PRODUCT should trigger validation and succeed`() {
        // Create a product with 1 HERO and 1 PRODUCT image
        val heroImage = existingImage.copy(type = Image.Type.HERO, token = "i_hero")
        val productImage = existingImage.copy(type = Image.Type.PRODUCT, token = "i_product", url = "http://product.jpg")
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Change HERO to PRODUCT
        val changedToProductImage = heroImage.copy(type = Image.Type.PRODUCT)
        val unchangedProductImage = productImage.copy(type = Image.Type.PRODUCT)

        val productData = productDataWithImages(
            listOf(changedToProductImage, unchangedProductImage),
        )

        // This should succeed - validation runs because type changed, but result is valid (0 hero images)
        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        // Now 0 hero images
        assertThat(result.images.count { it.type == Image.Type.HERO }).isEqualTo(0)
        assertThat(result.images.count { it.type == Image.Type.PRODUCT }).isEqualTo(2)
    }

    @Test
    fun `product update swapping which image is hero should trigger validation and succeed`() {
        // Create a product with 1 HERO and 1 PRODUCT image
        val heroImage = existingImage.copy(type = Image.Type.HERO)
        val productImage = existingImage.copy(type = Image.Type.PRODUCT, url = "http://product.jpg")
        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage))
            .setLifecycleState(UNPUBLISHED)
            .build(brand)

        // Get the actual tokens from the created product
        val createdHeroImage = product.images.first { it.type == Image.Type.HERO }
        val createdProductImage = product.images.first { it.type == Image.Type.PRODUCT }

        // Swap: make the current HERO into PRODUCT, and current PRODUCT into HERO
        // Hero count stays at 1, but the token of the hero image changes
        val swappedImages = listOf(
            createdHeroImage.copy(type = Image.Type.PRODUCT),
            createdProductImage.copy(type = Image.Type.HERO),
        )

        val productData = productDataWithImages(swappedImages)

        // This should trigger validation (hero token changed) and succeed (1 hero is valid)
        val result = productManagerImageManipulator.createAndUpdateImagesForProductData(
            productData = productData,
            productToken = product.token!!.toToken(),
            productUpdateMask = FieldMaskTree.create<BrandProductUpdate>(
                FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::images)
                    .build(),
            ),
        )

        // Verify hero count stayed at 1 but the token changed
        assertThat(result.images.count { it.type == Image.Type.HERO }).isEqualTo(1)
        assertThat(result.images.first { it.type == Image.Type.HERO }.token).isEqualTo(createdProductImage.token)
    }
}
