package com.faire.catalogs.products

import com.faire.address.Country.USA
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductLeadTimeConfig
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
internal class ProductBatchUpdateItemJobHandlerLeadTimeTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BatchUpdateTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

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
    fun `leaves lead time unchanged when not patched`() {
        val product = addCustomization(products.first())
        seedLeadTime(product)

        brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                description = UPDATED_DESCRIPTION,
                patchDescription = true,
            ),
        )

        assertThat(brandUser.getProduct(product.token!!).description).isEqualTo(UPDATED_DESCRIPTION)
        assertLeadTime(product)
    }

    @Test
    @RunJobs
    fun `leaves lead time unchanged for an empty customization patch`() {
        val product = products.first()
        seedLeadTime(product)

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(),
                patchCustomizations = true,
            ),
        )

        assertBatchResultSuccess(batchOperationToken.id)
        assertLeadTime(product)
    }

    @Test
    @RunJobs
    fun `upserts lead time when patched`() {
        val product = addCustomization(products.first())

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                leadTimeConfig = leadTimeConfig(),
                patchLeadTimeConfig = true,
            ),
        )

        assertBatchResultSuccess(batchOperationToken.id)
        assertLeadTime(product)
    }

    @Test
    @RunJobs
    fun `removes lead time when patched with null`() {
        val product = addCustomization(products.first())
        seedLeadTime(product)

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                patchLeadTimeConfig = true,
            ),
        )

        assertBatchResultSuccess(batchOperationToken.id)
        assertNoLeadTime(product)
    }

    @Test
    @RunJobs
    fun `applies lead time after adding the first customization`() {
        val product = products.first()

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(customization()),
                patchCustomizations = true,
                leadTimeConfig = leadTimeConfig(),
                patchLeadTimeConfig = true,
            ),
        )

        assertBatchResultSuccess(batchOperationToken.id)
        assertThat(brandUser.getProduct(product.token!!).customizations.single().active).isTrue()
        assertLeadTime(product)
    }

    @Test
    @RunJobs
    fun `fails to add lead time when customizations are removed in the same update`() {
        val product = addCustomization(products.first())
        val existingCustomization = product.customizations.single()

        val batchOperationToken = brandUser.submitBatchProductUpdate(
            ProductUpdate(
                token = product.token,
                customizations = listOf(existingCustomization.copy(active = false)),
                patchCustomizations = true,
                leadTimeConfig = leadTimeConfig(),
                patchLeadTimeConfig = true,
            ),
        )

        val batchResult = brandUser.getBatchResults(batchOperationToken.id).results.single()
        assertThat(batchResult.errorMessage)
            .isEqualTo("Product lead time overrides require at least one active customization")
        assertThat(brandUser.getProduct(product.token!!).customizations.single().active).isFalse()
        assertNoLeadTime(product)
    }

    private fun addCustomization(product: Product): Product {
        return brandUser.updateProduct(
            product.copy(customizations = listOf(customization())),
        ).product!!
    }

    private fun customization(): ProductCustomization {
        return ProductCustomization(
            fieldName = "Engraving",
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

    private fun leadTimeConfig(): ProductLeadTimeConfig {
        return ProductLeadTimeConfig(
            lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
            upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
        )
    }

    private fun seedLeadTime(product: Product) {
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = product.token!!.toToken(),
                lowerBoundLeadTimeDays = LOWER_BOUND_LEAD_TIME_DAYS,
                upperBoundLeadTimeDays = UPPER_BOUND_LEAD_TIME_DAYS,
            )
        }
    }

    private fun assertLeadTime(product: Product) {
        transactor.callPrimaryReadOnly { session ->
            val dbLeadTime = ProductLeadTimeQueries.findByProductToken(
                session = session,
                productToken = product.token!!.toToken(),
            )!!
            with(dbLeadTime) {
                assertThat(lowerBoundLeadTimeDays).isEqualTo(LOWER_BOUND_LEAD_TIME_DAYS)
                assertThat(upperBoundLeadTimeDays).isEqualTo(UPPER_BOUND_LEAD_TIME_DAYS)
            }
        }
    }

    private fun assertNoLeadTime(product: Product) {
        transactor.callPrimaryReadOnly { session ->
            val dbLeadTime = ProductLeadTimeQueries.findByProductToken(
                session = session,
                productToken = product.token!!.toToken(),
            )
            assertThat(dbLeadTime).isNull()
        }
    }

    private fun assertBatchResultSuccess(batchOperationToken: String) {
        val batchResult = brandUser.getBatchResults(batchOperationToken).results.single()
        assertThat(batchResult.errorMessage).isNull()
        assertThat(batchResult.resultUrl).isNotEmpty()
    }
}

private const val CUSTOMIZATION_INSTRUCTIONS = "Add initials"
private const val LOWER_BOUND_LEAD_TIME_DAYS = 3L
private const val UPPER_BOUND_LEAD_TIME_DAYS = 7L
private const val UPDATED_DESCRIPTION = "Updated description"
