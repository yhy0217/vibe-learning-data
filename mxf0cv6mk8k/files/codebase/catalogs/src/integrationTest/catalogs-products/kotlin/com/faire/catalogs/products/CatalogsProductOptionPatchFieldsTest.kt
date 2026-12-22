package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.diff.ProtoDiffer
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.product.name
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.inventoryKey
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.reflect.KFunction
import kotlin.reflect.KProperty1
import kotlin.reflect.full.findParameterByName
import kotlin.reflect.full.instanceParameter
import kotlin.reflect.full.memberFunctions

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
internal class CatalogsProductOptionPatchFieldsTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductPatchLogicTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    @Suppress("UNCHECKED_CAST")
    private val copyFn = BrandProductOptionUpdate::class.memberFunctions.single {
        it.name == "copy"
    } as KFunction<BrandProductOptionUpdate>
    private val updateMaskParam = copyFn.findParameterByName(BrandProductOptionUpdate::updateMask.name)!!

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var createdProduct: Product
    private lateinit var createdProductOption: ProductOption
    private lateinit var initialProduct: BrandProductUpdate
    private lateinit var initialProductOption: BrandProductOptionUpdate
    private lateinit var changedProduct: BrandProductUpdate
    private lateinit var changedProductOption: BrandProductOptionUpdate

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        createdProduct = testScenario.createdProduct
        createdProductOption = createdProduct.options.first()
        initialProduct = testScenario.createdProductUpdate
        initialProductOption = initialProduct.options.single { it.name() == createdProductOption.name() }
        changedProduct = testScenario.productAllFieldsModified
        changedProductOption = changedProduct.options.single { it.token == createdProductOption.token }
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test patching when other fields are populated`(params: TestParams<*>) {
        val fieldParam = copyFn.findParameterByName(params.field.name)!!
        val updatedProductOptionPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, changedProductOption)
                put(fieldParam, params.updatedValue)
                put(updateMaskParam, FieldMaskBuilder<BrandProductOptionUpdate>().add(params.field).build())
            },
        )

        val updatedProduct = brandUser.updateProduct(
            changedProduct.copy(
                options = listOf(updatedProductOptionPayload) +
                    changedProduct.options.filter { it.token != createdProductOption.token },
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
            ),
        )

        assertThat(updatedProduct.product).isNotNull()
        val updatedProductOption = updatedProduct.product!!.options.single { it.token == createdProductOption.token }
        params.postUpdateAssertFn(updatedProductOption)

        // only the expected Field is updated.
        val protoDiff = ProtoDiffer.diff(createdProductOption, updatedProductOption)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrderElementsOf(
            params.expectedDiffs,
        )
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test patching where all other fields are null`(params: TestParams<*>) {
        // token is always required
        val baseProductOption = BrandProductOptionUpdate(token = createdProductOption.token)

        val fieldParam = copyFn.findParameterByName(params.field.name)!!

        // all other fields on the provided proto are null. There should be no errors and only the lifecycle state should be
        // updated.
        val updatedProductOptionPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, baseProductOption)
                put(fieldParam, params.updatedValue)
                put(updateMaskParam, FieldMaskBuilder<BrandProductOptionUpdate>().add(params.field).build())
            },
        )

        val productUpdate = BrandProductUpdate(
            token = createdProduct.token,
            brandToken = createdProduct.brandToken,
            options = listOf(updatedProductOptionPayload) +
                changedProduct.options.filter { it.token != createdProductOption.token },
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
        )

        val updatedProduct = brandUser.updateProduct(productUpdate)

        assertThat(updatedProduct.product).isNotNull()
        val updatedProductOption = updatedProduct.product!!.options.single { it.token == createdProductOption.token }
        params.postUpdateAssertFn(updatedProductOption)

        // only the expected field is updated.
        val protoDiff = ProtoDiffer.diff(createdProductOption, updatedProductOption)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrderElementsOf(
            params.expectedDiffs,
        )
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `if fieldmask does not contain field it should be a noop`(params: TestParams<*>) {
        // Since the fieldmask is not empty, it is honoured, which means no fields are updated because `otherField`
        // does not exist on the proto.
        val fieldParam = copyFn.findParameterByName(params.field.name)!!
        val updatedProductOptionPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, changedProductOption)
                put(fieldParam, params.updatedValue)
                put(updateMaskParam, FieldMask(paths = listOf("nonExistentField")))
            },
        )

        val optionPayloads = listOf(updatedProductOptionPayload) + changedProduct.options.asSequence()
            .filter { it.token != updatedProductOptionPayload.token }
            .map { it.copy(updateMask = FieldMask(paths = listOf("nonExistentField"))) }

        val updatedProductPayload = changedProduct.copy(
            options = listOf(updatedProductOptionPayload) + optionPayloads,
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
        )

        val updatedProduct = brandUser.updateProduct(updatedProductPayload)
        assertThat(updatedProduct.product).isNotNull()
        // no correctness assertion needed because update didn't happen.

        // The product should not have been changed at all, since the fieldMask says to update nothing.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs).isEmpty()
        assertThat(protoDiff.errors).isEmpty()
    }

    /**
     * Represents a test case for updating a single field on a [BrandProductOptionUpdate] proto.
     * The type parameter [T] is the type of the field we want to update.
     *
     * @param field Which field to update
     * @param updatedValue The value we want to provide on the update request
     * @param expectedDiffs Expected proto diffs between the originally created ProductOption proto and the updated one.
     * @param postUpdateAssertFn Assert on the updated product to verify the update was applied as expected.
     */
    internal data class TestParams<T : Any>(
        val field: KProperty1<BrandProductOptionUpdate, T?>,
        val updatedValue: T,
        val expectedDiffs: List<String>,
        val postUpdateAssertFn: (ProductOption) -> Unit,
    )

    fun parameters(): List<TestParams<*>> {
        val updatedPrices = listOf(
            buildUsaPrice(50_00L),
            buildEuropePrice(5_00L),
        )

        val updatedMeasurements = Measurements(
            weight = 100.0,
            massUnit = MassUnit.POUNDS,
            length = 12.0,
            width = 6.0,
            height = 6.0,
            distanceUnit = DistanceUnit.FEETS,
        )

        val updatedImages = listOf(
            Image(url = "http://example.com/updated/image1.jpg", type = Image.Type.HERO),
            Image(url = "http://example.com/updated/image2.jpg"),
        )

        return listOf(
            TestParams(
                field = BrandProductOptionUpdate::brandCode,
                updatedValue = "updated",
                expectedDiffs = listOf("ProductOption.brandCode"),
                postUpdateAssertFn = { p -> assertThat(p.brandCode).isEqualTo("updated") },
            ),
            TestParams(
                field = BrandProductOptionUpdate::tariffCode,
                updatedValue = "999999",
                expectedDiffs = listOf("ProductOption.tariffCode"),
                postUpdateAssertFn = { p -> assertThat(p.tariffCode).isEqualTo("999999") },
            ),
            TestParams(
                field = BrandProductOptionUpdate::availableUnits,
                updatedValue = 1_000L,
                // We don't return available units in catalogs
                expectedDiffs = listOf(),
                postUpdateAssertFn = { p ->
                    assertThat(productOptionAvailableInventoryFetcher.getAvailableUnits(setOf(p.inventoryKey)))
                        .extractingByKey(p.inventoryKey)
                        .isEqualTo(InventoryQuantity.Quantity.get(1_000L))
                },
            ),
            TestParams(
                field = BrandProductOptionUpdate::prices,
                updatedValue = updatedPrices,
                expectedDiffs = listOf(
                    // Updating prices changes a bunch of properties on the returned proto.
                    "ProductOption.wholesalePriceCents",
                    "ProductOption.wholesalePrice.amountCents",
                    "ProductOption.retailPriceCents",
                    "ProductOption.retailPrice.amountCents",

                    // These are the actual only ones that were changed.
                    "ProductOption.prices[GeoConstraint{country=USA}].wholesalePrice.amountCents",
                    "ProductOption.prices[GeoConstraint{country=USA}].retailPrice.amountCents",
                    "ProductOption.prices[GeoConstraint{countryGroup=EUROPEAN_UNION}].retailPrice.amountCents",
                ),
                postUpdateAssertFn = { p ->
                    assertThat(p.prices).containsExactlyInAnyOrderElementsOf(updatedPrices)
                },
            ),
            TestParams(
                field = BrandProductOptionUpdate::caseMeasurements,
                updatedValue = updatedMeasurements,
                expectedDiffs = listOf(
                    "ProductOption.caseMeasurements.weight",
                    "ProductOption.caseMeasurements.distanceUnit",
                    "ProductOption.caseMeasurements.length",
                    "ProductOption.caseMeasurements.width",
                    "ProductOption.caseMeasurements.height",
                ),
                postUpdateAssertFn = { p ->
                    assertThat(p.caseMeasurements).isEqualTo(updatedMeasurements)
                },
            ),
            TestParams(
                field = BrandProductOptionUpdate::measurements,
                updatedValue = updatedMeasurements,
                expectedDiffs = listOf(
                    "ProductOption.measurements.weight",
                    "ProductOption.measurements.distanceUnit",
                    "ProductOption.measurements.length",
                    "ProductOption.measurements.width",
                    "ProductOption.measurements.height",
                ),
                postUpdateAssertFn = { p ->
                    assertThat(p.measurements).isEqualTo(updatedMeasurements)
                },
            ),
            TestParams(
                field = BrandProductOptionUpdate::images,
                updatedValue = updatedImages,
                expectedDiffs = listOf(
                    // One for each image
                    "ProductOption.images",
                    "ProductOption.images",
                ),
                postUpdateAssertFn = { p ->
                    assertThat(p.images).hasSize(2)
                    assertThat(p.images.withIndex()).allSatisfy { (i, image) ->
                        assertThat(image.url).isEqualTo(updatedImages[i].url)

                        assertThat(image.type).satisfies { type ->
                            // Hero will be first image
                            if (i == 0) {
                                assertThat(type).isEqualTo(Image.Type.HERO)
                            } else {
                                assertThat(type).isNull()
                            }
                        }
                    }
                },
            ),
        )
    }
}
