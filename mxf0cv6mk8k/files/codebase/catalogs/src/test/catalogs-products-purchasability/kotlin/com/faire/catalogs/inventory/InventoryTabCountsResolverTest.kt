package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.InventoryTabCountsResolver
import com.faire.catalogs.inventory.service.InventoryTabCountsResolver.resolveInventoryTabCounts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.RequestFilters.BooleanFilter.ALL
import com.faire.proto.data.RequestFilters.BooleanFilter.BOOLEAN_FILTER_UNKNOWN
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_FALSE
import com.faire.proto.data.RequestFilters.BooleanFilter.ONLY_TRUE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val LOW_STOCK_COUNT = 4L
private const val DORMANT_PRODUCTS_COUNT = 3L

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class InventoryTabCountsResolverTest {
    @Test
    fun `the low activity count key matches the string brand web reads`() {
        assertThat(LOW_ACTIVITY_PRODUCTS.toString()).isEqualTo("LOW_ACTIVITY_PRODUCTS")
    }

    @Test
    fun `resolveInventoryTabCounts exposes the overlapping counts under their own keys`() {
        val tabCounts = resolve(ALL)

        with(tabCounts.countsByTab) {
            assertThat(this[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(DORMANT_PRODUCTS_COUNT)
            assertThat(this[FilterBy.LOW_STOCK.toString()]).isEqualTo(LOW_STOCK_COUNT)
        }
    }

    @Test
    fun `resolveInventoryTabCounts omits the low activity key when the count is unavailable`() {
        val tabCounts = resolveInventoryTabCounts(
            availabilityCounts = availabilityCounts(),
            lowStockCount = LOW_STOCK_COUNT,
            dormantProductsCount = null,
            dormantProductsFilter = ALL,
        )

        assertThat(tabCounts.countsByTab).doesNotContainKey(LOW_ACTIVITY_PRODUCTS.toString())
    }

    @Test
    fun `the unknown constant counts identically to an explicit all`() {
        assertThat(resolve(BOOLEAN_FILTER_UNKNOWN)).isEqualTo(resolve(ALL))
    }

    @Test
    fun `all leaves the disjoint availability buckets untouched`() {
        val availabilityCounts = availabilityCounts()

        val tabCounts = resolve(ALL)

        with(tabCounts) {
            assertThat(countsByTab).containsAllEntriesOf(availabilityCounts)
            assertThat(availabilitySum).isEqualTo(availabilityCounts.values.sum())
        }
    }

    @Test
    fun `only false takes dormant products out of the out of stock bucket and the all total`() {
        val availabilityCounts = availabilityCounts()

        val tabCounts = resolve(ONLY_FALSE)

        with(tabCounts) {
            assertThat(countsByTab[AVAILABILITY_OUT_OF_STOCK.toString()])
                .isEqualTo(availabilityCounts.getValue(AVAILABILITY_OUT_OF_STOCK.toString()) - DORMANT_PRODUCTS_COUNT)
            assertThat(availabilitySum).isEqualTo(availabilityCounts.values.sum() - DORMANT_PRODUCTS_COUNT)
        }
    }

    @Test
    fun `only false leaves the other cross-tab badges alone`() {
        val availabilityCounts = availabilityCounts()

        val tabCounts = resolve(ONLY_FALSE)

        with(tabCounts.countsByTab) {
            assertThat(this[AVAILABILITY_IN_STOCK.toString()])
                .isEqualTo(availabilityCounts.getValue(AVAILABILITY_IN_STOCK.toString()))
            assertThat(this[ORDERABILITY_PREORDER.toString()])
                .isEqualTo(availabilityCounts.getValue(ORDERABILITY_PREORDER.toString()))
            assertThat(this[AVAILABILITY_UNPUBLISHED.toString()])
                .isEqualTo(availabilityCounts.getValue(AVAILABILITY_UNPUBLISHED.toString()))
            assertThat(this[FilterBy.LOW_STOCK.toString()]).isEqualTo(LOW_STOCK_COUNT)
        }
    }

    @Test
    fun `only true narrows the out of stock bucket to just those rows`() {
        val availabilityCounts = availabilityCounts()

        val tabCounts = resolve(ONLY_TRUE)

        with(tabCounts) {
            assertThat(countsByTab[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(DORMANT_PRODUCTS_COUNT)
            assertThat(availabilitySum).isEqualTo(
                availabilityCounts.values.sum() -
                    availabilityCounts.getValue(AVAILABILITY_OUT_OF_STOCK.toString()) + DORMANT_PRODUCTS_COUNT,
            )
        }
    }

    @Test
    fun `only true leaves the other cross-tab badges alone`() {
        val availabilityCounts = availabilityCounts()

        val tabCounts = resolve(ONLY_TRUE)

        with(tabCounts.countsByTab) {
            assertThat(this[AVAILABILITY_IN_STOCK.toString()])
                .isEqualTo(availabilityCounts.getValue(AVAILABILITY_IN_STOCK.toString()))
            assertThat(this[ORDERABILITY_PREORDER.toString()])
                .isEqualTo(availabilityCounts.getValue(ORDERABILITY_PREORDER.toString()))
            assertThat(this[AVAILABILITY_UNPUBLISHED.toString()])
                .isEqualTo(availabilityCounts.getValue(AVAILABILITY_UNPUBLISHED.toString()))
            assertThat(this[FilterBy.LOW_STOCK.toString()]).isEqualTo(LOW_STOCK_COUNT)
        }
    }

    @ParameterizedTest
    @EnumSource(BooleanFilter::class)
    fun `every mode keeps reporting the true low activity total for the control`(
        filter: BooleanFilter,
    ) {
        assertThat(resolve(filter).countsByTab[LOW_ACTIVITY_PRODUCTS.toString()]).isEqualTo(DORMANT_PRODUCTS_COUNT)
    }

    private fun resolve(
        filter: BooleanFilter,
    ): InventoryTabCountsResolver.InventoryTabCounts {
        return resolveInventoryTabCounts(
            availabilityCounts = availabilityCounts(),
            lowStockCount = LOW_STOCK_COUNT,
            dormantProductsCount = DORMANT_PRODUCTS_COUNT,
            dormantProductsFilter = filter,
        )
    }

    private fun availabilityCounts(): Map<String, Long> = mapOf(
        AVAILABILITY_IN_STOCK.toString() to 9L,
        ORDERABILITY_PREORDER.toString() to 2L,
        AVAILABILITY_OUT_OF_STOCK.toString() to 6L,
        AVAILABILITY_UNPUBLISHED.toString() to 5L,
    )
}
