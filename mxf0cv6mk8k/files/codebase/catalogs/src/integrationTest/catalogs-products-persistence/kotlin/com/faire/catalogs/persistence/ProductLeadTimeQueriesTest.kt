package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.catalogs.persistence.queries.hasActiveCustomizations
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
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
internal class ProductLeadTimeQueriesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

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

    @Test
    fun `countWithoutActiveCustomizations flags rows whose product has no customization`() {
        val orphanProductToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = orphanProductToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(ProductLeadTimeQueries.countWithoutActiveCustomizations(session)).isEqualTo(1L)
                assertThat(
                    ProductLeadTimeQueries.findProductTokensWithoutActiveCustomizations(session, maxResults = 100),
                ).containsExactly(orphanProductToken)
            }
        }
    }

    @Test
    fun `countWithoutActiveCustomizations ignores rows whose product has an active customization`() {
        val productToken = seedProductWithCustomizationAndLeadTime(customizationActive = true)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(
                    ProductLeadTimeQueries.findProductTokensWithoutActiveCustomizations(session, maxResults = 100),
                ).doesNotContain(productToken)
            }
        }
    }

    @Test
    fun `countWithoutActiveCustomizations ignores soft-deleted rows`() {
        transactor.callPrimary { session ->
            val dbProductLeadTime = productLeadTimeFactory.create(
                session = session,
                productToken = Token.generate(),
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            dbProductLeadTime.delete()
            session.update(dbProductLeadTime)
        }

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(ProductLeadTimeQueries.countWithoutActiveCustomizations(session)).isEqualTo(0L)
                assertThat(
                    ProductLeadTimeQueries.findProductTokensWithoutActiveCustomizations(session, maxResults = 100),
                ).isEmpty()
            }
        }
    }

    @Test
    fun `countWithoutActiveCustomizations flags rows whose only customization is inactive`() {
        val productToken = seedProductWithCustomizationAndLeadTime(customizationActive = false)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(
                    ProductLeadTimeQueries.findProductTokensWithoutActiveCustomizations(session, maxResults = 100),
                ).contains(productToken)
            }
        }
    }

    @Test
    fun `countWithLowerBoundExceedingUpperBound ignores valid bounds`() {
        // The source-of-truth table enforces lower <= upper via a CHECK constraint, so a violating row cannot be
        // created here; this verifies the validator does not false-positive on valid rows (including equal bounds).
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = Token.generate(),
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = 5L,
            )
            productLeadTimeFactory.create(
                session = session,
                productToken = Token.generate(),
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
            productLeadTimeFactory.create(
                session = session,
                productToken = Token.generate(),
                lowerBoundLeadTimeDays = 4L,
                upperBoundLeadTimeDays = null,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(ProductLeadTimeQueries.countWithLowerBoundExceedingUpperBound(session)).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `hasActiveCustomizations returns true for product with active customization`() {
        val productToken = seedProductWithCustomizationAndLeadTime(customizationActive = true)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProduct.hasActiveCustomizations()).isTrue()
        }
    }

    @Test
    fun `hasActiveCustomizations returns false for product without customizations`() {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProduct.hasActiveCustomizations()).isFalse()
        }
    }

    @Test
    fun `hasActiveCustomizations returns false for product with only inactive customizations`() {
        val productToken = seedProductWithCustomizationAndLeadTime(customizationActive = false)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, productToken)
            }.uniqueResult()!!
            assertThat(dbProduct.hasActiveCustomizations()).isFalse()
        }
    }

    private fun seedProductWithCustomizationAndLeadTime(customizationActive: Boolean): Token<PRODUCT> {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.token, productToken)
            }.uniqueResult()!!
            val customization = dbProductCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = ProductCustomization(instructions = "Customizable"),
                localeKey = LocaleKey.ENGLISH,
            )
            if (!customizationActive) {
                customization.active = false
            }
            productLeadTimeFactory.create(
                session = session,
                productToken = productToken,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }
        return productToken
    }
}
