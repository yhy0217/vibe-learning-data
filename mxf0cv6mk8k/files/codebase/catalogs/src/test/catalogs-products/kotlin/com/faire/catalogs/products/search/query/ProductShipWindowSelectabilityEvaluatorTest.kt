package com.faire.catalogs.products.search.query

import com.faire.catalogs.products.search.query.service.ProductShipWindowSelectabilityEvaluator
import com.faire.catalogs.products.service.BrandProductsSearchService.ProductSelectabilityFilter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val START_DATE = DateTime(2025, 3, 1, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class ProductShipWindowSelectabilityEvaluatorTest {

    // region isSelectable

    @Test
    fun `returns true when filter is fully permissive and product has options`() {
        val product = productWithOptions(option())
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(product, permissiveFilter())).isTrue()
    }

    @Test
    fun `returns false when product has no options`() {
        val product = productWithOptions()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(product, permissiveFilter())).isFalse()
    }

    @Test
    fun `preorderFilter ONLY accepts PREORDER option and rejects IN_SEASON`() {
        val filter = permissiveFilter().copy(preorderFilter = PreorderFilter.ONLY)
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(preorderOption()), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(immediateOption()), filter)).isFalse()
    }

    @Test
    fun `preorderFilter EXCEPT accepts IMMEDIATE option and rejects PREORDER`() {
        val filter = permissiveFilter().copy(preorderFilter = PreorderFilter.EXCEPT)
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(immediateOption()), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(preorderOption()), filter)).isFalse()
    }

    @Test
    fun `excludeNotForSaleProducts accepts FOR_SALE option and rejects NOT_FOR_SALE`() {
        val filter = permissiveFilter().copy(excludeNotForSaleProducts = true)
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(option(state = Product.State.FOR_SALE)), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(option(state = Product.State.NOT_FOR_SALE)), filter)).isFalse()
    }

    @Test
    fun `shippingWindow accepts option with matching window and rejects non-matching`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(shippingWindow = window)
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(optionWithWindow(START_DATE, 30)), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(optionWithWindow(START_DATE.plusDays(1), 30)), filter)).isFalse()
    }

    @Test
    fun `returns true when at least one of multiple options satisfies all conditions`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = window,
        )
        val matchingOption = optionWithWindow(START_DATE, 30, orderabilityType = ProductOption.OrderabilityType.PREORDER)
        val nonMatchingByType = optionWithWindow(START_DATE, 30, orderabilityType = ProductOption.OrderabilityType.IMMEDIATE)
        val nonMatchingByWindow = optionWithWindow(START_DATE.plusDays(1), 30, orderabilityType = ProductOption.OrderabilityType.PREORDER)

        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(nonMatchingByType, matchingOption), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(nonMatchingByType, nonMatchingByWindow), filter)).isFalse()
    }

    @Test
    fun `all conditions are ANDed - option must satisfy every condition simultaneously`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(
            preorderFilter = PreorderFilter.ONLY,
            excludeNotForSaleProducts = true,
            shippingWindow = window,
        )

        // Option satisfying all three conditions
        val allGood = ProductOption(
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            state = Product.State.FOR_SALE,
            expectedShipDate = START_DATE.millis,
            expectedShipWindowDays = 30L,
        )
        // Option passing preorder + state but wrong window
        val badWindow = ProductOption(
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            state = Product.State.FOR_SALE,
            expectedShipDate = START_DATE.plusMonths(1).millis,
            expectedShipWindowDays = 30L,
        )

        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(allGood), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(badWindow), filter)).isFalse()
    }

    @Test
    fun `no option satisfies all conditions simultaneously even when each condition is met by a different option`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(
            preorderFilter = PreorderFilter.ONLY,
            shippingWindow = window,
        )
        // Option A: correct type (PREORDER) but wrong ship date
        val rightTypeWrongDate = optionWithWindow(START_DATE.plusDays(1), 30, orderabilityType = ProductOption.OrderabilityType.PREORDER)
        // Option B: correct ship date but wrong type (IMMEDIATE)
        val rightDateWrongType = optionWithWindow(START_DATE, 30, orderabilityType = ProductOption.OrderabilityType.IMMEDIATE)

        // Neither option satisfies both conditions at once, so the product should not be selectable.
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(rightTypeWrongDate, rightDateWrongType), filter)).isFalse()
    }

    @Test
    fun `shippingWindow rejects option with null ship date`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(shippingWindow = window)
        val noWindowOption = ProductOption(
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            state = Product.State.FOR_SALE,
            expectedShipDate = null,
            expectedShipWindowDays = null,
        )
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(noWindowOption), filter)).isFalse()
    }

    @Test
    fun `preorderFilter EXCEPT combined with excludeNotForSaleProducts requires both conditions`() {
        val filter = permissiveFilter().copy(
            preorderFilter = PreorderFilter.EXCEPT,
            excludeNotForSaleProducts = true,
        )
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(option()), filter)).isTrue()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(preorderOption()), filter)).isFalse()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(option(state = Product.State.NOT_FOR_SALE)), filter)).isFalse()
    }

    @Test
    fun `preorderFilter EXCEPT combined with shippingWindow requires both conditions`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(
            preorderFilter = PreorderFilter.EXCEPT,
            shippingWindow = window,
        )
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(optionWithWindow(START_DATE, 30)), filter)).isTrue()
        assertThat(
            ProductShipWindowSelectabilityEvaluator.isSelectable(
                productWithOptions(
                    optionWithWindow(START_DATE, 30, orderabilityType = ProductOption.OrderabilityType.PREORDER),
                ),
                filter,
            ),
        ).isFalse()
        assertThat(ProductShipWindowSelectabilityEvaluator.isSelectable(productWithOptions(optionWithWindow(START_DATE.plusDays(1), 30)), filter)).isFalse()
    }

    // endregion

    // region filterFalsePositives

    @Test
    fun `filterFalsePositives with no shippingWindow returns all products unchanged`() {
        val products = listOf(productWithOptions(option()), productWithOptions(option()))
        assertThat(ProductShipWindowSelectabilityEvaluator.filterFalsePositives(products, permissiveFilter())).isEqualTo(products)
    }

    @Test
    fun `filterFalsePositives with shippingWindow filters out non-matching products`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(shippingWindow = window)
        val matching = productWithOptions(optionWithWindow(START_DATE, 30))
        val nonMatching = productWithOptions(optionWithWindow(START_DATE.plusDays(1), 30))

        assertThat(ProductShipWindowSelectabilityEvaluator.filterFalsePositives(listOf(matching, nonMatching), filter)).containsExactly(matching)
    }

    @Test
    fun `filterFalsePositives returns empty list when input is empty`() {
        assertThat(ProductShipWindowSelectabilityEvaluator.filterFalsePositives(listOf(), permissiveFilter())).isEmpty()
    }

    @Test
    fun `filterFalsePositives with excludeNotForSaleProducts but no shippingWindow is a no-op`() {
        val filter = permissiveFilter().copy(excludeNotForSaleProducts = true)
        val forSale = productWithOptions(option(state = Product.State.FOR_SALE))
        val notForSale = productWithOptions(option(state = Product.State.NOT_FOR_SALE))
        assertThat(ProductShipWindowSelectabilityEvaluator.filterFalsePositives(listOf(forSale, notForSale), filter))
            .containsExactly(forSale, notForSale)
    }

    // endregion

    // region reorderBySelectability

    @Test
    fun `reorderBySelectability places selectables before unselectables`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(shippingWindow = window)

        val selectable1 = productWithOptions(optionWithWindow(START_DATE, 30))
        val unselectable1 = productWithOptions(optionWithWindow(START_DATE.plusDays(1), 30))
        val selectable2 = productWithOptions(optionWithWindow(START_DATE, 30))
        val unselectable2 = productWithOptions(optionWithWindow(START_DATE.plusDays(2), 30))

        val result = ProductShipWindowSelectabilityEvaluator.reorderBySelectability(
            products = listOf(unselectable1, selectable1, unselectable2, selectable2),
            filter = filter,
        )
        assertThat(result).containsExactly(selectable1, selectable2, unselectable1, unselectable2)
    }

    @Test
    fun `reorderBySelectability preserves ES sort order within each group`() {
        val window = ShippingWindow(START_DATE, durationDays = 30)
        val filter = permissiveFilter().copy(shippingWindow = window)

        val sel1 = productWithOptions(optionWithWindow(START_DATE, 30))
        val sel2 = productWithOptions(optionWithWindow(START_DATE, 30))
        val unsel1 = productWithOptions(optionWithWindow(START_DATE.plusDays(1), 30))
        val unsel2 = productWithOptions(optionWithWindow(START_DATE.plusDays(2), 30))

        val result = ProductShipWindowSelectabilityEvaluator.reorderBySelectability(
            products = listOf(sel2, unsel1, sel1, unsel2),
            filter = filter,
        )
        assertThat(result).containsExactly(sel2, sel1, unsel1, unsel2)
    }

    @Test
    fun `reorderBySelectability without shippingWindow is a no-op`() {
        // Without a shippingWindow the ES 2-query partition already uses product-level flags,
        // matching OptionSelectabilityOrder. Re-partitioning here would diverge for mixed-option
        // products under preorderFilter=EXCEPT.
        val preorderFilter = permissiveFilter().copy(preorderFilter = PreorderFilter.ONLY)
        val forSaleFilter = permissiveFilter().copy(excludeNotForSaleProducts = true)
        val products = listOf(productWithOptions(immediateOption()), productWithOptions(preorderOption()))

        assertThat(ProductShipWindowSelectabilityEvaluator.reorderBySelectability(products, preorderFilter)).containsExactlyElementsOf(products)
        assertThat(ProductShipWindowSelectabilityEvaluator.reorderBySelectability(products, forSaleFilter)).containsExactlyElementsOf(products)
    }

    @Test
    fun `reorderBySelectability without shippingWindow does not re-classify mixed-option products`() {
        // A mixed-option product (isPreorderable=true but has an IMMEDIATE option) lands in the
        // unselectable ES partition under preorderFilter=EXCEPT. Preserving that without re-partition.
        val filter = permissiveFilter().copy(preorderFilter = PreorderFilter.EXCEPT)
        val pureImmediateProduct = productWithOptions(immediateOption())
        val mixedProduct = productWithOptions(preorderOption(), immediateOption())

        val result = ProductShipWindowSelectabilityEvaluator.reorderBySelectability(
            products = listOf(pureImmediateProduct, mixedProduct),
            filter = filter,
        )
        assertThat(result).containsExactly(pureImmediateProduct, mixedProduct)
    }

    // endregion

    // region helpers

    private fun permissiveFilter() = ProductSelectabilityFilter(
        excludeNotForSaleProducts = false,
        preorderFilter = PreorderFilter.ALL,
        shippingWindow = null,
    )

    private fun option(
        orderabilityType: ProductOption.OrderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        state: Product.State = Product.State.FOR_SALE,
    ) = ProductOption(orderabilityType = orderabilityType, state = state)

    private fun immediateOption() = option(orderabilityType = ProductOption.OrderabilityType.IMMEDIATE)

    private fun preorderOption() = option(orderabilityType = ProductOption.OrderabilityType.PREORDER)

    private fun optionWithWindow(
        shipDate: DateTime,
        windowDays: Int,
        orderabilityType: ProductOption.OrderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
    ) = ProductOption(
        orderabilityType = orderabilityType,
        state = Product.State.FOR_SALE,
        expectedShipDate = shipDate.millis,
        expectedShipWindowDays = windowDays.toLong(),
    )

    private fun productWithOptions(vararg options: ProductOption) = Product(options = options.toList())

    // endregion
}
