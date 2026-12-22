package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.diff.ProtoDiffer
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.OPEN_SIZING)
@MiskTest(startService = true)
internal class CatalogsProductPatchMOQTest {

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

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        createdProduct = testScenario.createdProduct
        initialProduct = testScenario.createdProductUpdate
        changedProduct = testScenario.productAllFieldsModified
    }

    @Test
    fun `test patching perStyleMinOrderQuantity when other fields are populated`() {
        // We need to update the minOrderQuantity and unitMultiplier _with_ the perStyleMinOrderQuantity as they are
        // coupled together and require them to be mutually exclusively set.
        val updatedProductPayload = changedProduct.copy(
            perStyleMinOrderQuantity = 16L,
            minOrderQuantity = 0, // required when updating `perStyleMinOrderQuantity`
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::perStyleMinOrderQuantity)
                .add(BrandProductUpdate::minOrderQuantity)
                .build(),
        )

        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        with(updatedProduct.product!!) {
            assertThat(perStyleMinOrderQuantity).isEqualTo(16L)
            assertThat(minOrderQuantity).isEqualTo(0)
            assertThat(unitMultiplier).isEqualTo(1)
        }

        // only the expected Field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrder(
            "Product.perStyleMinOrderQuantity",
            "Product.minOrderQuantity",

            // Updating `perStyleMinOrderQuantity` causes this to update as they are coupled.
            "Product.styleGroups[].sellingMethod",
        )
    }

    @Test
    fun `test patching perStyleMinOrderQuantity where all other fields are null`() {
        // token and brandToken are always required.
        val baseProductUpdate = BrandProductUpdate(token = createdProduct.token, brandToken = createdProduct.brandToken)

        // all other fields on the provided proto are null. We need to update the minOrderQuantity and unitMultiplier _with_
        // the perStyleMinOrderQuantity as they are coupled together and require them to be mutually exclusively set.
        val updatedProductPayload = baseProductUpdate.copy(
            perStyleMinOrderQuantity = 16L,
            minOrderQuantity = 0, // required when updating `perStyleMinOrderQuantity`
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::perStyleMinOrderQuantity)
                .add(BrandProductUpdate::minOrderQuantity)
                .build(),
        )
        val updatedProduct = brandUser.updateProduct(updatedProductPayload)

        assertThat(updatedProduct.product).isNotNull()
        with(updatedProduct.product!!) {
            assertThat(perStyleMinOrderQuantity).isEqualTo(16L)
            assertThat(minOrderQuantity).isEqualTo(0)
        }

        // only the expected field is updated.
        val protoDiff = ProtoDiffer.diff(createdProduct, updatedProduct.product!!)
        assertThat(protoDiff.diffs.map { it.path }).containsExactlyInAnyOrder(
            "Product.perStyleMinOrderQuantity",
            "Product.minOrderQuantity",

            // Updating `perStyleMinOrderQuantity` causes this to update as they are coupled.
            "Product.styleGroups[].sellingMethod",
        )
    }

    @Test
    fun `if fieldmask does not contain field it should be a noop`() {
        // Since the fieldmask is not empty, it is honoured, which means no fields are updated because `otherField`
        // does not exist on the proto.

        val updatedProductPayload = changedProduct.copy(
            perStyleMinOrderQuantity = 16L,
            minOrderQuantity = 0,
            unitMultiplier = 1,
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
