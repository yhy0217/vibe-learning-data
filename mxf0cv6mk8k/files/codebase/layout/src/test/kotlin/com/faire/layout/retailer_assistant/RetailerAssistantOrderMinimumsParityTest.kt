package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.MinimumPurchaseCalculator
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantOrderMinimumsParityTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedRules")
    fun `matches MinimumPurchaseCalculator`(case: ParityCase) {
        assertThat(case.calculatorUnits).isEqualTo(case.expectedCalculatorUnits)
        assertThat(case.retailerAssistantUnits).isEqualTo(case.calculatorUnits)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("intentionalDifferences")
    fun `differs from MinimumPurchaseCalculator on purpose`(case: ParityCase) {
        assertThat(case.calculatorUnits).isEqualTo(case.expectedCalculatorUnits)
        assertThat(case.retailerAssistantUnits).isEqualTo(case.expectedRetailerAssistantUnits)
        assertThat(case.retailerAssistantUnits).isNotEqualTo(case.calculatorUnits)
    }

    data class ParityCase(
        val rule: String,
        val product: Product,
        val option: ProductOption = product.options.first(),
        val requiredCustomizationMinOrderQuantity: Long? = null,
        val expectedCalculatorUnits: Long?,
        val expectedRetailerAssistantUnits: Long? = expectedCalculatorUnits,
    ) {
        val calculatorUnits: Long?
            get() = MinimumPurchaseCalculator.calculate(product)?.quantity

        val retailerAssistantUnits: Long
            get() = RetailerAssistantOrderMinimums.minCartItems(
                option = option,
                product = LayoutProduct(
                    minOrderQuantity = product.minOrderQuantity,
                    perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
                ),
                requiredCustomizationMinOrderQuantity = requiredCustomizationMinOrderQuantity,
            )

        override fun toString(): String = rule
    }

    companion object {
        @JvmStatic
        fun sharedRules(): List<ParityCase> = listOf(
            ParityCase(
                rule = "uses the product minimum order quantity",
                product = product(minOrderQuantity = 4),
                expectedCalculatorUnits = 4,
            ),
            ParityCase(
                rule = "defaults to one unit without a minimum order quantity",
                product = product(),
                expectedCalculatorUnits = 1,
            ),
            ParityCase(
                rule = "rounds the minimum up to whole cases",
                product = product(minOrderQuantity = 7, unitMultiplier = 6),
                expectedCalculatorUnits = 12,
            ),
            ParityCase(
                rule = "orders at least one whole case",
                product = product(minOrderQuantity = 2, unitMultiplier = 6),
                expectedCalculatorUnits = 6,
            ),
            ParityCase(
                rule = "uses the per-style minimum for open sizing",
                product = product(minOrderQuantity = 2, perStyleMinOrderQuantity = 12),
                expectedCalculatorUnits = 12,
            ),
            ParityCase(
                rule = "ignores a required customization minimum for open sizing, like the cart",
                product = product(minOrderQuantity = 2, perStyleMinOrderQuantity = 12),
                requiredCustomizationMinOrderQuantity = 20,
                expectedCalculatorUnits = 12,
            ),
            ParityCase(
                rule = "keeps the per-style minimum for loose sizes when the product also has pre-packs",
                product = product(minOrderQuantity = 2, perStyleMinOrderQuantity = 12)
                    .let { it.copy(options = it.options + prePackOption()) },
                expectedCalculatorUnits = 12,
            ),
            ParityCase(
                rule = "ignores a zero per-style minimum",
                product = product(minOrderQuantity = 3, perStyleMinOrderQuantity = 0),
                expectedCalculatorUnits = 3,
            ),
        )

        @JvmStatic
        fun intentionalDifferences(): List<ParityCase> {
            val withOptionMinimum = product(minOrderQuantity = 4)
                .let { it.copy(options = listOf(it.options.single().copy(minOrderQuantity = 10))) }
            val withOptionCaseSize = product(minOrderQuantity = 5)
                .let { it.copy(options = listOf(it.options.single().copy(unitMultiplier = 6))) }
            return listOf(
                ParityCase(
                    rule = "a required customization minimum replaces the product minimum, like the cart",
                    product = product(minOrderQuantity = 4),
                    requiredCustomizationMinOrderQuantity = 20,
                    expectedCalculatorUnits = 4,
                    expectedRetailerAssistantUnits = 20,
                ),
                ParityCase(
                    rule = "an option minimum order quantity overrides the product minimum",
                    product = withOptionMinimum,
                    expectedCalculatorUnits = 4,
                    expectedRetailerAssistantUnits = 10,
                ),
                ParityCase(
                    rule = "rounds to the option case size rather than the product case size",
                    product = withOptionCaseSize,
                    expectedCalculatorUnits = 5,
                    expectedRetailerAssistantUnits = 6,
                ),
                ParityCase(
                    rule = "a pre-pack is orderable as one pack while the calculator skips pre-packs",
                    product = product(minOrderQuantity = 6).copy(options = listOf(prePackOption())),
                    expectedCalculatorUnits = null,
                    expectedRetailerAssistantUnits = 1,
                ),
            )
        }

        private fun product(
            minOrderQuantity: Long? = null,
            perStyleMinOrderQuantity: Long? = null,
            unitMultiplier: Long? = null,
        ): Product {
            return Product(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
                minOrderQuantity = minOrderQuantity,
                perStyleMinOrderQuantity = perStyleMinOrderQuantity,
                unitMultiplier = unitMultiplier,
                options = listOf(
                    ProductOption(
                        token = "po_1",
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        state = Product.State.FOR_SALE,
                        wholesalePriceCents = 10_00L,
                        minOrderQuantity = minOrderQuantity,
                        unitMultiplier = unitMultiplier,
                    ),
                ),
            )
        }

        private fun prePackOption(): ProductOption {
            return ProductOption(
                token = Token.generate<PREPACK>().id,
                type = ProductOption.Type.PRE_PACK,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
                wholesalePriceCents = 60_00L,
                minOrderQuantity = 1L,
                unitMultiplier = 1L,
            )
        }
    }
}
