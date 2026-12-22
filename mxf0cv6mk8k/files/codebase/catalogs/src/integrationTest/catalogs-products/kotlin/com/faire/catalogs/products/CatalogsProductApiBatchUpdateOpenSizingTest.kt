package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toIso8601
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isOpenSizing
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.sortByVariationOrder
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.external.api.BatchOperationItem
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.OPEN_SIZING)
internal class CatalogsProductApiBatchUpdateOpenSizingTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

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
    fun `updating non-open sizing MOQ of an open sizing product will make product be non-open sizing`() {
        val openSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setPerStyleMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brand)

        with(openSizingProduct) {
            assertThat(isOpenSizing()).isTrue()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(perStyleMinOrderQuantity).isEqualTo(5L)
            assertThat(unitMultiplier).isEqualTo(1)
        }

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = openSizingProduct.token,
                        patchMinOrderQuantity = true,
                        minOrderQuantity = 10L,
                        patchUnitMultiplier = true,
                        unitMultiplier = 5L,
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(openSizingProduct.token!!)) {
            assertThat(isOpenSizing()).isFalse()
            assertThat(perStyleMinOrderQuantity).isEqualTo(0)
            assertThat(minOrderQuantity).isEqualTo(10L)
            assertThat(unitMultiplier).isEqualTo(5L)
        }
    }

    @Test
    @RunJobs
    fun `can update the non-open sizing MOQ of product with prepacks`() {
        val nonOpenSizingProduct = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "S"),
                    ProductVariation("Color", "Red"),
                ),
                brandCode = null,
            )
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "M"),
                    ProductVariation("Color", "Blue"),
                ),
                brandCode = null,
            )
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "L"),
                    ProductVariation("Color", "Orange"),
                ),
                brandCode = null,
            )
            .setMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brand)

        val sortedOptions = nonOpenSizingProduct.options
            .sortByVariationOrder(nonOpenSizingProduct.variationMap!!) { option ->
                option.variations.singleOrNull { it.type == ProductVariationType.SIZE }?.value_
            }
        val prepack = brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    ProductCollection(
                        name = "Pack A",
                        brandToken = brand.token.id,
                        state = ProductCollection.State.PUBLISHED,
                        type = ProductCollection.Type.PREPACK,
                        items = listOf(
                            ProductCollectionItem(
                                productOptionToken = sortedOptions[0].token,
                                productToken = nonOpenSizingProduct.token,
                                brandToken = brand.token.id,
                                quantity = 2L,
                            ),
                            ProductCollectionItem(
                                productOptionToken = sortedOptions[1].token,
                                productToken = nonOpenSizingProduct.token,
                                brandToken = brand.token.id,
                                quantity = 2L,
                            ),
                        ),
                    ),
                ),
            ),
        ).productCollections.single()

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = nonOpenSizingProduct.token,
                        patchMinOrderQuantity = true,
                        minOrderQuantity = 10L,
                    ),
                ),
            ),
        )

        val productResponse = brandUser.getProductResponse(nonOpenSizingProduct.token!!)
        with(productResponse.prePacks) {
            assertThat(this).hasSize(1)
            val responsePrepack = getValue(prepack.token!!)
            assertThat(responsePrepack.name).isEqualTo(prepack.name)
            assertThat(responsePrepack.items)
                .extracting<Pair<String?, Long?>> { it.productOptionName to it.quantity }
                .containsExactlyInAnyOrder(
                    "Red / S" to 2L,
                    "Blue / M" to 2L,
                )
        }

        with(productResponse.product!!) {
            assertThat(isOpenSizing()).isFalse()
            assertThat(minOrderQuantity).isEqualTo(10L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(0)
            assertThat(unitMultiplier).isEqualTo(1)
            assertThat(styleGroups.getValue("Red").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(styleGroups.getValue("Blue").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(styleGroups.getValue("Orange").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
        }
    }

    @Test
    fun `cannot update both MOQ and open sizing MOQ`() {
        val openSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setMinOrderQuantity(5L)
            .setUnitMultiplier(5L)
            .build(brand)

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = openSizingProduct.token,
                            patchPerStyleMinOrderQuantity = true,
                            perStyleMinOrderQuantity = 10L,
                            patchMinOrderQuantity = true,
                            minOrderQuantity = 1L,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Cannot update both MOQ and open sizing MOQ")
    }

    @Test
    fun `cannot open sizing MOQ while also updating unitMultiplier`() {
        val openSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setMinOrderQuantity(5L)
            .setUnitMultiplier(5L)
            .build(brand)

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = openSizingProduct.token,
                            patchPerStyleMinOrderQuantity = true,
                            perStyleMinOrderQuantity = 10L,
                            patchUnitMultiplier = true,
                            unitMultiplier = 1L,
                        ),
                    ),
                ),
            )
        }.isBadRequest("Cannot update both open sizing MOQ and unit multiplier")
    }

    @Test
    @RunJobs
    fun `updating open sizing MOQ of a non-open sizing product with size variation will make product be open sizing`() {
        val nonOpenSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setUnitMultiplier(5L)
            .setMinOrderQuantity(5L)
            .build(brand)

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = nonOpenSizingProduct.token,
                        patchPerStyleMinOrderQuantity = true,
                        perStyleMinOrderQuantity = 10L,
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(nonOpenSizingProduct.token!!)) {
            assertThat(isOpenSizing()).isTrue()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(perStyleMinOrderQuantity).isEqualTo(10L)
            assertThat(unitMultiplier).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `updating open sizing MOQ of a product without size variation leads to errors about missing size variation`() {
        val nonOpenSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(5L)
            .setMinOrderQuantity(5L)
            .build(brand)

        val response = brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = nonOpenSizingProduct.token,
                        patchPerStyleMinOrderQuantity = true,
                        perStyleMinOrderQuantity = 10L,
                    ),
                ),
            ),
        )

        val batchOperationItem = brandUser.getBatchResults(response.batchOperationToken!!).results.single()

        assertBatchResultError(batchOperationItem, "Product with no size variant cannot be set to open sizing")

        with(brandUser.getProduct(nonOpenSizingProduct.token!!)) {
            assertThat(isOpenSizing()).isFalse()
            assertThat(minOrderQuantity).isEqualTo(5L)
            assertThat(unitMultiplier).isEqualTo(5L)
        }
    }

    @Test
    @RunJobs
    fun `updating open sizing MOQ of an open sizing product will update open sizing MOQ`() {
        val openSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setPerStyleMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brand)

        with(openSizingProduct) {
            assertThat(isOpenSizing()).isTrue()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(perStyleMinOrderQuantity).isEqualTo(5L)
            assertThat(unitMultiplier).isEqualTo(1)
        }

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = openSizingProduct.token,
                        patchPerStyleMinOrderQuantity = true,
                        perStyleMinOrderQuantity = 10L,
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(openSizingProduct.token!!)) {
            assertThat(isOpenSizing()).isTrue()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(perStyleMinOrderQuantity).isEqualTo(10L)
            assertThat(unitMultiplier).isEqualTo(1)
        }
    }

    @Test
    @RunJobs
    fun `cannot claim to update open sizing MOQ without providing the open sizing MOQ in request`() {
        val openSizingProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setMinOrderQuantity(5L)
            .setUnitMultiplier(5L)
            .build(brand)

        with(openSizingProduct) {
            assertThat(isOpenSizing()).isFalse()
            assertThat(minOrderQuantity).isEqualTo(5L)
            assertThat(unitMultiplier).isEqualTo(5L)
        }

        assertThatThrownBy {
            brandUser.submitBatchProductUpdate(
                SubmitProductBatchUpdateRequest(
                    products = listOf(
                        ProductUpdate(
                            token = openSizingProduct.token,
                            patchPerStyleMinOrderQuantity = true,
                            perStyleMinOrderQuantity = null,
                        ),
                    ),
                ),
            )
        }.isBadRequest("perStyleMinOrderQuantity cannot be null when patching")
    }

    @Test
    @RunJobs
    fun `can update the open sizing MOQ of product with prepacks`() {
        val product = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "S"),
                    ProductVariation("Color", "Red"),
                ),
                brandCode = null,
            )
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "M"),
                    ProductVariation("Color", "Blue"),
                ),
                brandCode = null,
            )
            .addProductOption(
                productVariants = listOf(
                    ProductVariation("Size", "L"),
                    ProductVariation("Color", "Orange"),
                ),
                brandCode = null,
            )
            .build(brand)

        val sortedOptions = product.options.sortByVariationOrder(product.variationMap!!) { option ->
            option.variations.singleOrNull { it.type == ProductVariationType.SIZE }?.value_
        }
        val prepack = brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    ProductCollection(
                        name = "Pack A",
                        brandToken = brand.token.id,
                        state = ProductCollection.State.PUBLISHED,
                        type = ProductCollection.Type.PREPACK,
                        items = listOf(
                            ProductCollectionItem(
                                productOptionToken = sortedOptions[0].token,
                                productToken = product.token,
                                brandToken = brand.token.id,
                                quantity = 2L,
                            ),
                            ProductCollectionItem(
                                productOptionToken = sortedOptions[1].token,
                                productToken = product.token,
                                brandToken = brand.token.id,
                                quantity = 2L,
                            ),
                        ),
                    ),
                ),
            ),
        ).productCollections.single()

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest(
                products = listOf(
                    ProductUpdate(
                        token = product.token,
                        patchPerStyleMinOrderQuantity = true,
                        perStyleMinOrderQuantity = 10L,
                    ),
                ),
            ),
        )

        val productResponse = brandUser.getProductResponse(product.token!!)
        with(productResponse.prePacks) {
            assertThat(this).hasSize(1)
            val responsePrepack = getValue(prepack.token!!)
            assertThat(responsePrepack.name).isEqualTo(prepack.name)
            assertThat(responsePrepack.items)
                .extracting<Pair<String?, Long?>> { it.productOptionName to it.quantity }
                .containsExactlyInAnyOrder(
                    "Red / S" to 2L,
                    "Blue / M" to 2L,
                )
        }

        with(productResponse.product!!) {
            assertThat(isOpenSizing()).isTrue()
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(perStyleMinOrderQuantity).isEqualTo(10L)
            assertThat(unitMultiplier).isEqualTo(1)
            assertThat(styleGroups.getValue("Red").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(styleGroups.getValue("Blue").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(styleGroups.getValue("Orange").sellingMethod).isEqualTo(Product.SellingMethod.PER_STYLE_MOQ)
        }
    }

    private fun assertBatchResultError(
        batchOperationItem: BatchOperationItem,
        errorMessage: String,
        expectedCompletedAt: String = clock.currentDateTime().toIso8601(),
    ) {
        with(batchOperationItem) {
            assertThat(this.completedAt).isEqualTo(expectedCompletedAt)
            assertThat(resultUrl).isNull()
            assertThat(this.errorMessage).isEqualTo(errorMessage)
        }
    }
}
