package com.faire.catalogs.products

import com.faire.address.Country.USA
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.SubmitProductBatchUpdateRequest.ProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateItemJobHandlerCustomizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUserTester
        products = testScenario.products
    }

    @Test
    @RunJobs
    fun `leaves customizations unchanged when not patched`() {
        val product = products.first()
        val existingCustomization = addCustomization(product).customizations.single()

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                description = UPDATED_DESCRIPTION,
                patchDescription = true,
            ),
        )

        val updatedProduct = brandUser.getProduct(product.token!!)
        assertThat(updatedProduct.description).isEqualTo(UPDATED_DESCRIPTION)
        assertThat(updatedProduct.customizations).containsExactly(existingCustomization)
    }

    @Test
    @RunJobs
    fun `upserts a customization when patched`() {
        val product = products.first()

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(customization()),
                patchCustomizations = true,
            ),
        )

        with(brandUser.getProduct(product.token!!).customizations.single()) {
            assertThat(token).isNotNull()
            assertThat(fieldName).isEqualTo(CUSTOMIZATION_FIELD_NAME)
            assertThat(instructions).isEqualTo(CUSTOMIZATION_INSTRUCTIONS)
            assertThat(active).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `leaves customizations unchanged for an empty patch`() {
        val product = products.first()
        val existingCustomization = addCustomization(product).customizations.single()

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(),
                patchCustomizations = true,
            ),
        )

        assertBatchResultSuccess(batchOperationToken.id)
        assertThat(brandUser.getProduct(product.token!!).customizations).containsExactly(existingCustomization)
    }

    @Test
    @RunJobs
    fun `disables an existing customization when patched`() {
        val product = products.first()
        val existingCustomization = addCustomization(product).customizations.single()

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(existingCustomization.copy(active = false)),
                patchCustomizations = true,
            ),
        )

        with(brandUser.getProduct(product.token!!).customizations.single()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(fieldName).isEqualTo(CUSTOMIZATION_FIELD_NAME)
            assertThat(instructions).isEqualTo(CUSTOMIZATION_INSTRUCTIONS)
            assertThat(active).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `patches customizations sent as v2`() {
        val product = products.first()
        val existingCustomization = addCustomization(product).customizations.single()
        val fiveDollarCharge = ProductCustomizationAdditionalCharge(
            geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
            additionalCharge = moneyOf(5_00, USD),
        )

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizationsV2 = ProductCustomizationsV2(
                    additionalCharges = listOf(fiveDollarCharge),
                    customizations = listOf(ProductCustomizationV2(token = existingCustomization.token, active = true)),
                ),
                patchCustomizations = true,
            ),
        )

        with(brandUser.getProduct(product.token!!).customizations.single()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(additionalCharges).containsExactly(fiveDollarCharge)
        }
    }

    @Test
    @RunJobs
    fun `a patch that sends both customizations and customizationsV2 prefers v2`() {
        val product = products.first()
        val existingCustomization = addCustomization(product).customizations.single()

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(existingCustomization.copy(active = false)),
                customizationsV2 = ProductCustomizationsV2(
                    customizations = listOf(ProductCustomizationV2(token = existingCustomization.token, active = true)),
                ),
                patchCustomizations = true,
            ),
        )

        with(brandUser.getProduct(product.token!!).customizations.single()) {
            assertThat(token).isEqualTo(existingCustomization.token)
            assertThat(active).isTrue()
        }
    }

    private fun addCustomization(product: Product): Product {
        return brandUser.updateProduct(
            product.copy(customizations = listOf(customization())),
        ).product!!
    }

    private fun customization(): ProductCustomization {
        return ProductCustomization(
            fieldName = CUSTOMIZATION_FIELD_NAME,
            instructions = CUSTOMIZATION_INSTRUCTIONS,
            active = true,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )
    }

    private fun assertBatchResultSuccess(batchOperationToken: String) {
        val batchResult = brandUser.getBatchResults(batchOperationToken).results.single()
        assertThat(batchResult.errorMessage).isNull()
        assertThat(batchResult.resultUrl).isNotEmpty()
    }
}

private const val CUSTOMIZATION_FIELD_NAME = "Engraving"
private const val CUSTOMIZATION_INSTRUCTIONS = "Add initials"
private const val UPDATED_DESCRIPTION = "Updated description"
