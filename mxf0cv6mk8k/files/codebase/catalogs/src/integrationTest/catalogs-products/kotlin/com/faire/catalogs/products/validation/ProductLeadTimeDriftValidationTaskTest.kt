package com.faire.catalogs.products.validation

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.products.validation.task.ProductLeadTimeDriftValidationTask
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.InvariantViolationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.localization.LocaleKey
import com.faire.persistence.SqlCheckQueriesState
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCustomization
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductLeadTimeDriftValidationTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: ProductLeadTimeDriftValidationTask

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dbProductCustomizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

    // The validators intentionally scan the whole product_lead_time table, so disable the test-only index checker.
    @Inject
    private lateinit var sqlCheckQueriesState: SqlCheckQueriesState

    @Test
    fun `records an invariant violation for a row without active customizations`() {
        val orphanProductToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = orphanProductToken,
                lowerBoundLeadTimeDays = 3L,
            )
        }

        sqlCheckQueriesState.withoutIndexChecks { task.doWork() }

        // Invariant violations log at ERROR; consume the expected message so the test's no-error assertion passes.
        assertThat(TestErrorAppender.takeMessages()).anySatisfy { message ->
            assertThat(message).contains("no active product_customizations row")
        }
        assertThatMetric(InvariantViolationMetric)
            .withLabels(
                InvariantViolationMetric.Labels.KEY withValue "product-lead-time-without-active-customizations",
                InvariantViolationMetric.Labels.REPORTING_AREA withValue "PRODUCTS_API",
            )
            .hasCountOf(1)
    }

    @Test
    fun `records no invariant violation when data is clean`() {
        seedProductWithActiveCustomizationAndLeadTime()

        sqlCheckQueriesState.withoutIndexChecks { task.doWork() }

        assertThatMetric(InvariantViolationMetric)
            .withLabels(
                InvariantViolationMetric.Labels.KEY withValue "product-lead-time-without-active-customizations",
                InvariantViolationMetric.Labels.REPORTING_AREA withValue "PRODUCTS_API",
            )
            .recordedNoMetrics()
        assertThatMetric(InvariantViolationMetric)
            .withLabels(
                InvariantViolationMetric.Labels.KEY withValue "product-lead-time-lower-bound-exceeds-upper-bound",
                InvariantViolationMetric.Labels.REPORTING_AREA withValue "PRODUCTS_API",
            )
            .recordedNoMetrics()
    }

    private fun seedProductWithActiveCustomizationAndLeadTime() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, productToken)
            }.uniqueResult()!!
            dbProductCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = ProductCustomization(instructions = "Customizable"),
                localeKey = LocaleKey.ENGLISH,
            )
            productLeadTimeFactory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }
    }
}
