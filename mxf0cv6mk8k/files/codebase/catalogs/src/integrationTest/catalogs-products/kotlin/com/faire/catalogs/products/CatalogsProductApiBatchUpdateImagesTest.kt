package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductOptionUpdate
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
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
internal class CatalogsProductApiBatchUpdateImagesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUser = testScenario.adminUser
        products = testScenario.products
    }

    @Test
    @RunJobs
    fun `batch product update can add new and edit existing images`() {
        val toBeEditedImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)
        val originalImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)
        val toBeDeletedImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)

        val product = productBuilderProvider.get()
            .setImages(listOf(toBeEditedImage, originalImage, toBeDeletedImage))
            .build(brand)

        val newImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)

        val editedImage = toBeEditedImage
            .copy(type = Image.Type.PRODUCT)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    images = listOf(newImage, editedImage, originalImage),
                    patchImages = true,
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        // Using URLs because backend is changing tokens
        assertThat(brandUser.getProduct(product.token!!).images)
            .extracting<Pair<String, Image.Type>> { Pair(it.url!!, it.type!!) }
            .containsExactlyInAnyOrder(
                Pair(newImage.url!!, Image.Type.HERO),
                Pair(editedImage.url!!, Image.Type.PRODUCT),
                Pair(originalImage.url!!, Image.Type.PRODUCT),
            )
    }

    @Test
    @RunJobs
    fun `batch product update does not clear images when values are default`() {
        val heroImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)
        val anotherImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)

        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, anotherImage))
            .build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    images = listOf(),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        // Using URLs because backend is changing tokens
        assertThat(brandUser.getProduct(product.token!!).images).hasSize(2)
    }

    @Test
    @RunJobs
    fun `cannot patch images with an empty list`() {
        val heroImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)
        val anotherImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)

        val product = productBuilderProvider.get()
            .setImages(listOf(heroImage, anotherImage))
            .build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    images = listOf(),
                    patchImages = true,
                ),
            ),
        )
        val makerEditorUser = makerEditorUserTesterFactory.create()
        makerEditorUser.submitBatchProductUpdate(brand.token, request)

        assertThat(brandUser.getProduct(product.token!!).images).hasSize(2)
    }

    @Test
    @RunJobs
    fun `batch product update won't erase existing variation value image`() {
        val product = products[0]
        val updatedColorVariationEntry = brandUser.addImageToColorVariationValue(
            productToken = product.token!!,
            colorValue = "White",
            image = brandUser.uploadImage(),
        )

        assertThat(updatedColorVariationEntry.entryValues.single { it.value_ == "White" }.image).isNotNull()

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    madeInCountry = "FRA",
                    patchMadeInCountry = true,
                    name = "Swatches Product",
                    patchName = true,
                    description = "Description 1",
                    patchDescription = true,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            measurements = Measurements(
                                massUnit = MassUnit.GRAMS,
                                weight = 7.0,
                                distanceUnit = DistanceUnit.CENTIMETERS,
                                length = 6.0,
                                width = 5.0,
                                height = 4.0,
                            ),
                            patchMeasurements = true,
                            onHandUnits = 8L,
                            patchOnHandUnits = true,
                            brandCode = "My Brand Code",
                            patchBrandCode = true,
                            tariffCode = "654321",
                            patchTariffCode = true,
                        ),
                    ),
                ),
            ),
        )
        val response = brandUser.submitBatchProductUpdate(request)
        assertThat(response.batchOperationToken).startsWith("bat_")
        assertThat(TestErrorAppender.takeLastMessage()).isNull()

        with(brandUser.getProduct(product.token!!)) {
            assertThat(variationMap!!.entries.single { it.type == ProductVariationType.COLOR }.entryValues)
                .isEqualTo(updatedColorVariationEntry.entryValues)
            assertThat(madeInCountry).isEqualTo("FRA")
            assertThat(name).isEqualTo("Swatches Product")
            assertThat(description).isEqualTo("Description 1")
            assertThat(options.single().measurements).isEqualTo(
                Measurements(
                    massUnit = MassUnit.GRAMS,
                    weight = 7.0,
                    distanceUnit = DistanceUnit.CENTIMETERS,
                    length = 6.0,
                    width = 5.0,
                    height = 4.0,
                ),
            )
            assertThat(options.single().brandCode).isEqualTo("My Brand Code")
            assertThat(options.single().tariffCode).isEqualTo("654321")
        }
    }

    @Test
    @RunJobs
    fun `can patch product option images`() {
        val toBeEditedImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)
        val originalImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)
        val toBeDeletedImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)

        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        images = listOf(toBeEditedImage, originalImage, toBeDeletedImage),
                        variations = listOf(ProductVariation("Color", "White")),
                    ),
                ),
            )
            .build(brand)

        val newImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)

        val editedImage = toBeEditedImage
            .copy(type = Image.Type.PRODUCT)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            images = listOf(newImage, editedImage, originalImage),
                            patchImages = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        // Using URLs because backend is changing tokens
        assertThat(brandUser.getProduct(product.token!!).options.first().images)
            .extracting<Pair<String, Image.Type>> { Pair(it.url!!, it.type!!) }
            .containsExactlyInAnyOrder(
                Pair(newImage.url!!, Image.Type.HERO),
                Pair(editedImage.url!!, Image.Type.PRODUCT),
                Pair(originalImage.url!!, Image.Type.PRODUCT),
            )
    }

    @Test
    @RunJobs
    fun `updating product option images with an empty list throws`() {
        val heroImage = brandUser.uploadImage()
            .copy(type = Image.Type.HERO)
        val anotherImage = brandUser.uploadImage()
            .copy(type = Image.Type.PRODUCT)

        val product = productBuilderProvider.get()
            .setProductOptions(
                listOf(
                    ProductOption(
                        images = listOf(heroImage, anotherImage),
                    ),
                ),
            )
            .build(brand)

        val request = SubmitProductBatchUpdateRequest(
            products = listOf(
                ProductUpdate(
                    token = product.token,
                    options = listOf(
                        ProductOptionUpdate(
                            token = product.options.single().token,
                            images = listOf(),
                            patchImages = true,
                        ),
                    ),
                ),
            ),
        )

        brandUser.submitBatchProductUpdate(request)

        assertThat(brandUser.getProduct(product.token!!).options.first().images).isEmpty()
    }
}
