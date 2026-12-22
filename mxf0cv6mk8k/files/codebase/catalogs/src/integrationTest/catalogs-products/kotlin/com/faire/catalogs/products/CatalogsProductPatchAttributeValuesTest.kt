package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.diff.ProtoDiffer
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.product.ApparelAttributes
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class CatalogsProductPatchAttributeValuesTest {

    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductPatchLogicTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var createdProduct: Product
    private lateinit var initialProduct: BrandProductUpdate
    private lateinit var changedProduct: BrandProductUpdate

    private lateinit var hiddenAttributeValues: ProductTaxonomyAttributeValues

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        createdProduct = testScenario.createdProduct
        initialProduct = testScenario.createdProductUpdate
        changedProduct = testScenario.productAllFieldsModified

        hiddenAttributeValues =
            (
                testScenario.hiddenAttributeAndValuesPair.first to
                    testScenario.hiddenAttributeAndValuesPair.second.single { it.value_ == ApparelAttributes.MACHINE_WASH }
                ).toProductTaxonomyAttributeValues()
    }

    @Test
    fun `test patching when other fields are populated`() {
        val updatedProductPayload = changedProduct.copy(
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::attributeValues).build(),
        )

        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        assertThat(updatedProduct.product!!.attributeValues).singleElement().satisfies { av ->
            assertThat(av.attribute?.token).isEqualTo(hiddenAttributeValues.attribute!!.token)
            assertThat(av.values).containsExactlyInAnyOrderElementsOf(hiddenAttributeValues.values)
        }

        // only the expected Field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrder(
            "Product.attributeValues", // duplicate because of multiple diffs in the value
            "Product.attributeValues",
        )
    }

    @Test
    fun `test patching where all other fields are null`() {
        // token and brandToken are always required.
        val baseProductUpdate = BrandProductUpdate(token = createdProduct.token, brandToken = createdProduct.brandToken)

        // all other fields on the provided proto are null. There should be no errors and only the lifecycle state should be
        // updated.
        val updatedProductPayload = baseProductUpdate.copy(
            attributeValues = changedProduct.attributeValues,
            updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::attributeValues).build(),
        )
        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        assertThat(updatedProduct.product!!.attributeValues).singleElement().satisfies { av ->
            assertThat(av.attribute?.token).isEqualTo(hiddenAttributeValues.attribute!!.token)
            assertThat(av.values).containsExactlyInAnyOrderElementsOf(hiddenAttributeValues.values)
        }

        // only the expected field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrder(
            "Product.attributeValues", // duplicate because of multiple diffs in the value
            "Product.attributeValues",
        )
    }

    @Test
    fun `if fieldmask does not contain field it should be a noop`() {
        // Since the fieldmask is not empty, it is honoured, which means no fields are updated because `otherField`
        // does not exist on the proto.
        val updatedProductPayload = changedProduct.copy(
            updateMask = FieldMask(paths = listOf("nonExistentField")),
        )
        val updatedProduct = brandUser.updateProduct(updatedProductPayload)
        assertThat(updatedProduct.product).isNotNull()
        // no correctness assertion needed because update didn't happen.

        // The product should not have been changed at all, since the fieldMask says to update nothing.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs).isEmpty()
        assertThat(protoDiff.errors).isEmpty()
    }
}
