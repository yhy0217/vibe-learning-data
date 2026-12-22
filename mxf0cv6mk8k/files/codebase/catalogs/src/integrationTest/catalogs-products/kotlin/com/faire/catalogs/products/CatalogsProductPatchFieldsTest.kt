package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsProductPatchLogicTestScenario.Companion.CHANGED_TAXONOMY_TYPE_NAME
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.diff.ProtoDiffer
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.getIsoTwoLetter
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TranslationOverride
import com.faire.proto.languages.Language.FRA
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

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class CatalogsProductPatchFieldsTest {

    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductPatchLogicTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Suppress("UNCHECKED_CAST")
    private val copyFn =
        BrandProductUpdate::class.memberFunctions.single { it.name == "copy" } as KFunction<BrandProductUpdate>
    private val updateMaskParam = copyFn.findParameterByName(BrandProductUpdate::updateMask.name)!!

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var createdProduct: Product
    private lateinit var initialProduct: BrandProductUpdate
    private lateinit var changedProduct: BrandProductUpdate
    private lateinit var changedTaxonomyType: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        createdProduct = testScenario.createdProduct
        initialProduct = testScenario.createdProductUpdate
        changedProduct = testScenario.productAllFieldsModified
        changedTaxonomyType = testScenario.changedTaxonomyTypeToken
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test patching when other fields are populated`(params: TestParams<*>) {
        val fieldParam = copyFn.findParameterByName(params.field.name)!!
        val updatedProductPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, changedProduct)
                put(fieldParam, params.updatedValue())
                put(updateMaskParam, FieldMaskBuilder<BrandProductUpdate>().add(params.field).build())
            },
        )
        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        with(updatedProduct.product!!) {
            params.postUpdateAssertFn(this)
        }

        // only the expected Field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrderElementsOf(
            params.expectedDiffs,
        )
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test patching where all other fields are null`(params: TestParams<*>) {
        // token and brandToken are always required.
        val baseProductUpdate = BrandProductUpdate(token = createdProduct.token, brandToken = createdProduct.brandToken)
        val fieldParam = copyFn.findParameterByName(params.field.name)!!

        // all other fields on the provided proto are null. There should be no errors and only the lifecycle state should be
        // updated.
        val updatedProductPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, baseProductUpdate)
                put(fieldParam, params.updatedValue())
                put(updateMaskParam, FieldMaskBuilder<BrandProductUpdate>().add(params.field).build())
            },
        )
        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        with(updatedProduct.product!!) {
            params.postUpdateAssertFn(this)
        }

        // only the expected field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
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
        val updatedProductPayload = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, changedProduct)
                put(fieldParam, params.updatedValue())
                put(updateMaskParam, FieldMask(paths = listOf("nonExistentField")))
            },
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
     * Represents a test case for updating a single field on a [BrandProductUpdate] proto.
     * The type parameter [T] is the type of the field we want to update.
     *
     * @param field Which field to update
     * @param updatedValue The value we want to provide on the update request
     * @param expectedDiffs Expected proto diffs between the originally created Product proto and the updated one.
     * @param postUpdateAssertFn Assert on the updated product to verify the update was applied as expected.
     */
    internal data class TestParams<T>(
        val field: KProperty1<BrandProductUpdate, T?>,
        val updatedValue: () -> T,
        val expectedDiffs: List<String>,
        val postUpdateAssertFn: (Product) -> Unit,
    )

    fun parameters(): List<TestParams<*>> {
        return listOf(
            TestParams(
                field = BrandProductUpdate::lifecycleState,
                updatedValue = { LifecycleState.DRAFT },
                expectedDiffs = listOf("Product.lifecycleState"),
                postUpdateAssertFn =
                { p -> assertThat<LifecycleState>(p.lifecycleState).isEqualTo(LifecycleState.DRAFT) },
            ),
            TestParams(
                field = BrandProductUpdate::name,
                updatedValue = { "Updated product name" },
                expectedDiffs = listOf(
                    "Product.name",
                    "Product.untranslatedName",
                    "Product.machineTranslatedEnglishName",
                ),
                postUpdateAssertFn = { p -> assertThat<String>(p.name).isEqualTo("Updated product name") },
            ),
            TestParams(
                field = BrandProductUpdate::images,
                updatedValue = { listOf(Image(url = "http://example.com/updated_image.jpg", type = HERO)) },
                expectedDiffs = listOf("Product.images"),
                postUpdateAssertFn = { p -> assertThat<String>(p.images.single().url).isEqualTo("http://example.com/updated_image.jpg") },
            ),
            TestParams(
                field = BrandProductUpdate::description,
                updatedValue = { "Updated product description" },
                expectedDiffs = listOf("Product.description", "Product.machineTranslatedEnglishDescription"),
                postUpdateAssertFn = { p -> assertThat<String>(p.description).isEqualTo("Updated product description") },
            ),
            TestParams(
                field = BrandProductUpdate::shortDescription,
                updatedValue = { "Updated product short description" },
                expectedDiffs = listOf("Product.shortDescription"),
                postUpdateAssertFn = { p -> assertThat<String>(p.shortDescription).isEqualTo("Updated product short description") },
            ),
            TestParams(
                field = BrandProductUpdate::translationOverrides,
                updatedValue = {
                    listOf(
                        TranslationOverride(
                            fieldName = Product.TranslatableField.NAME.name,
                            fieldValue = "${FRA.getIsoTwoLetter()} name override",
                            locale = FRENCH.toProto(),
                        ),
                    )
                },
                expectedDiffs = listOf("Product.translationOverrides"),
                postUpdateAssertFn = { p ->
                    assertThat<String>(
                        p.translationOverrides
                            .single({ override -> override.fieldName == Product.TranslatableField.NAME.name }).fieldValue,
                    ).isEqualTo("${FRA.getIsoTwoLetter()} name override")
                },
            ),
            TestParams(
                field = BrandProductUpdate::makerBestSeller,
                updatedValue = { false },
                expectedDiffs = listOf("Product.makerBestSeller"),
                postUpdateAssertFn = { p -> assertThat(p.makerBestSeller).isFalse() },
            ),
            TestParams(
                field = BrandProductUpdate::madeInCountry,
                updatedValue = { Country.DEU.name },
                expectedDiffs = listOf("Product.madeInCountry"),
                postUpdateAssertFn = { p -> assertThat(p.madeInCountry).isEqualTo(Country.DEU.name) },
            ),
            TestParams(
                field = BrandProductUpdate::allowSalesWhenOutOfStock,
                updatedValue = { true },
                expectedDiffs = listOf("Product.allowSalesWhenOutOfStock"),
                postUpdateAssertFn = { p -> assertThat(p.allowSalesWhenOutOfStock).isTrue() },
            ),
            TestParams(
                field = BrandProductUpdate::unitMultiplier,
                updatedValue = { 4 },
                expectedDiffs = listOf("Product.unitMultiplier"),
                postUpdateAssertFn = { p -> assertThat(p.unitMultiplier).isEqualTo(4L) },
            ),
            TestParams(
                field = BrandProductUpdate::minOrderQuantity,
                updatedValue = { 16L },
                expectedDiffs = listOf("Product.minOrderQuantity"),
                postUpdateAssertFn = { p -> assertThat(p.minOrderQuantity).isEqualTo(16L) },
            ),
            TestParams(
                field = BrandProductUpdate::taxonomyType,
                updatedValue = { TaxonomyType(token = changedTaxonomyType.id) },
                expectedDiffs = listOf("Product.taxonomyType.name", "Product.taxonomyType.token"),
                postUpdateAssertFn = { p -> assertThat(p.taxonomyType?.name).isEqualTo(CHANGED_TAXONOMY_TYPE_NAME) },
            ),
        )
    }
}
