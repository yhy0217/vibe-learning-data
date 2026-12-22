package com.faire.catalogs.products.internal

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.products.internal.service.InternalProductsAdapter
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INTERNAL_API_PRODUCTS)
internal class InternalProductsAdapterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalProductsAdapter: InternalProductsAdapter

    @Inject
    private lateinit var brandWithProductTestScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var product: Product

    @BeforeEach
    fun `set up`() {
        val testScenario = testScenarioRunner.setup(brandWithProductTestScenarioFactory)
        product = testScenario.product
    }

    @Test
    fun `verify images are sorted`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            val firstProductImage = dbProduct.images.single()
            firstProductImage.sequence = 0

            val secondProductImage = DbCatalogImage().apply {
                token = "i_second".toToken()
                sequence = 10
            }

            // put them in out of order:
            dbProduct.images.clear()
            dbProduct.images.addAll(listOf(secondProductImage, firstProductImage))

            for (dbOption in dbProduct.optionsIncludingDeleted) {
                dbOption.images.clear()
                dbOption.images.addAll(listOf(secondProductImage, firstProductImage))
            }

            val internalProduct = internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = false,
            ).single()

            // verify both product and option images
            assertThat(internalProduct.images)
                .extracting<String> { it.token!! }
                .containsExactly(firstProductImage.token.id, secondProductImage.token.id)

            assertThat(internalProduct.options).allSatisfy { dbOption ->
                assertThat(dbOption.images).extracting<String> { it.token!! }
                    .containsExactly(firstProductImage.token.id, secondProductImage.token.id)
            }
        }
    }

    @Test
    fun `internal images are populated on InternalProducts and InternalProductOptions`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)

            val firstProductImage = dbProduct.images.single()
            firstProductImage.sequence = 0
            firstProductImage.url = "https://example.com/first.jpg"
            firstProductImage.width = 100
            firstProductImage.height = 200

            val secondProductImage = DbCatalogImage().apply {
                token = "i_second".toToken()
                sequence = 1
                url = "https://example.com/second.jpg"
                width = 300
                height = 400
            }

            // put images out of order to confirm sorting
            dbProduct.images.clear()
            dbProduct.images.addAll(listOf(secondProductImage, firstProductImage))

            for (dbOption in dbProduct.optionsIncludingDeleted) {
                dbOption.images.clear()
                dbOption.images.addAll(listOf(secondProductImage, firstProductImage))
            }

            val internalProduct = internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = false,
            ).single()

            // verify both product and option images
            assertThat(internalProduct.images)
                .extracting<String> { it.token!! }
                .containsExactly(firstProductImage.token.id, secondProductImage.token.id)

            // verify product-level internal images with all fields
            assertThat(internalProduct.internalImages).hasSize(2)
            with(internalProduct.internalImages[0]) {
                assertThat(token).isEqualTo(firstProductImage.token.id)
                assertThat(url).isEqualTo(firstProductImage.url)
                assertThat(sequence).isEqualTo(0)
                assertThat(width).isEqualTo(firstProductImage.width)
                assertThat(height).isEqualTo(firstProductImage.height)
                assertThat(originalUrl).isEqualTo(firstProductImage.originalUrl)
            }
            with(internalProduct.internalImages[1]) {
                assertThat(token).isEqualTo(secondProductImage.token.id)
                assertThat(url).isEqualTo(secondProductImage.url)
                assertThat(sequence).isEqualTo(1)
                assertThat(width).isEqualTo(secondProductImage.width)
                assertThat(height).isEqualTo(secondProductImage.height)
                assertThat(originalUrl).isEqualTo(secondProductImage.originalUrl)
            }

            // verify option-level internal images with all fields
            assertThat(internalProduct.options).allSatisfy { option ->
                assertThat(option.internalImages).hasSize(2)
                with(option.internalImages[0]) {
                    assertThat(token).isEqualTo(firstProductImage.token.id)
                    assertThat(sequence).isEqualTo(0)
                    assertThat(url).isEqualTo(firstProductImage.url)
                    assertThat(width).isEqualTo(firstProductImage.width)
                    assertThat(height).isEqualTo(firstProductImage.height)
                    assertThat(originalUrl).isEqualTo(firstProductImage.originalUrl)
                }
                with(option.internalImages[1]) {
                    assertThat(token).isEqualTo(secondProductImage.token.id)
                    assertThat(url).isEqualTo(secondProductImage.url)
                    assertThat(sequence).isEqualTo(1)
                    assertThat(width).isEqualTo(secondProductImage.width)
                    assertThat(height).isEqualTo(secondProductImage.height)
                    assertThat(originalUrl).isEqualTo(secondProductImage.originalUrl)
                }
            }
        }
    }

    @Test
    fun `unit multiplier is populated on internal product`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val internalProduct = internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = false,
            ).single()

            assertThat(internalProduct.unitMultiplier)
                .isEqualTo(dbProduct.orderability.unitMultiplier)
                .isEqualTo(1L)
        }
    }

    @Test
    fun `has testers is populated on internal product options`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val dbOptions = dbProduct.getNonDeletedOptions()
            for ((index, dbOption) in dbOptions.withIndex()) { dbOption.hasTesters = index == 0 }

            val internalProduct = internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = false,
            ).single()

            assertThat(internalProduct.options.associate { it.token to it.hasTesters })
                .containsExactlyInAnyOrderEntriesOf(dbOptions.associate { it.token.id to it.hasTesters })
        }
    }

    @Test
    fun `available quantity is null for options without inventory`() {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token!!)
            val internalProduct = internalProductsAdapter.toInternalProducts(
                session = session,
                dbProducts = listOf(dbProduct),
                includeDeleted = false,
            ).single()

            assertThat(internalProduct.options).isNotEmpty()
            assertThat(internalProduct.options.map { it.availableQuantity }).containsOnlyNulls()
        }
    }
}
