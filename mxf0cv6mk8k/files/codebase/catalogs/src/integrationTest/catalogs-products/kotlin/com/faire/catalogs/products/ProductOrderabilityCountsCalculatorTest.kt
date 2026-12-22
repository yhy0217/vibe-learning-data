package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductOrderabilityCountsCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOrderabilityCountsCalculatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productOrderabilityCountsCalculator: ProductOrderabilityCountsCalculator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `productOrderabilityCounts counts are properly calculated for mixed orderabilityTypes between options`() {
        val preorderableProduct = productBuilderProvider.get()
            .addVariations("color", "red", "blue", "green")
            .build(brand)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, preorderableProduct.token!!)
            val dbProductOption = dbProduct.getNonDeletedOptions().first()
            dbProductOption.orderability.orderabilityType = ProductOption.OrderabilityType.PREORDER
            dbProductOption.orderability.expectedShipDate = clock.currentDateTime().plusDays(30)
            dbProductOption.orderability.expectedShipWindowDays = 5
            dbProductOption.stopSellingAt = clock.currentDateTime().plusDays(30)
            session.update(dbProductOption)

            with(productOrderabilityCountsCalculator.createOrUpdateOrderabilityCounts(session, dbProduct)) {
                assertThat(preorderableOptionsCount).isEqualTo(1)
                assertThat(immediatelyOrderableOptionsCount).isEqualTo(2)
            }
        }
    }
}
