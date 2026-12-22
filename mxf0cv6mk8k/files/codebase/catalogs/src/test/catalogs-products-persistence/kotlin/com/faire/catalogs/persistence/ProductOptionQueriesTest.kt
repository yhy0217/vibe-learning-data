package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.queries.ProductOptionQueries.AvailabilityCount
import com.faire.catalogs.persistence.queries.ProductOptionQueries.computeAvailabilityCounts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionQueriesTest {
    @Test
    fun `computeAvailabilityCounts keeps preorder in stock and out of stock when setting is off`() {
        val counts = computeAvailabilityCounts(
            counts = preorderMixCounts(),
            shouldExcludePreorderFromAvailabilityCounts = false,
            shouldCountUnpublishedInItsOwnBucket = false,
        )

        assertThat(counts[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(16L)
        assertThat(counts[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(20L)
        assertThat(counts[ORDERABILITY_PREORDER.toString()]).isEqualTo(0L)
    }

    @Test
    fun `computeAvailabilityCounts excludes preorder from in stock only when setting is on`() {
        val counts = computeAvailabilityCounts(
            counts = preorderMixCounts(),
            shouldExcludePreorderFromAvailabilityCounts = true,
            shouldCountUnpublishedInItsOwnBucket = false,
        )

        assertThat(counts[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(11L)
        assertThat(counts[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(13L)
        assertThat(counts[ORDERABILITY_PREORDER.toString()]).isEqualTo(12L)
    }

    @Test
    fun `computeAvailabilityCounts returns only the historical buckets when the unpublished tab is off`() {
        val counts = computeAvailabilityCounts(
            counts = publishedAndUnpublishedCounts(),
            shouldExcludePreorderFromAvailabilityCounts = true,
            shouldCountUnpublishedInItsOwnBucket = false,
        )

        assertThat(counts.keys).containsExactly(
            AVAILABILITY_IN_STOCK.toString(),
            ORDERABILITY_PREORDER.toString(),
            AVAILABILITY_OUT_OF_STOCK.toString(),
        )
        assertThat(counts[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(9L)
        assertThat(counts[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(6L)
        assertThat(counts[ORDERABILITY_PREORDER.toString()]).isEqualTo(4L)
    }

    @Test
    fun `computeAvailabilityCounts moves unpublished options out of the availability buckets`() {
        val counts = computeAvailabilityCounts(
            counts = publishedAndUnpublishedCounts(),
            shouldExcludePreorderFromAvailabilityCounts = true,
            shouldCountUnpublishedInItsOwnBucket = true,
        )

        assertThat(counts[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(5L)
        assertThat(counts[AVAILABILITY_OUT_OF_STOCK.toString()]).isEqualTo(2L)
        assertThat(counts[ORDERABILITY_PREORDER.toString()]).isEqualTo(3L)
        assertThat(counts[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(9L)
    }

    @Test
    fun `computeAvailabilityCounts counts a published option under an unpublished product as unpublished`() {
        val counts = computeAvailabilityCounts(
            counts = listOf(
                availabilityCount(
                    brandAvailability = Product.BrandAvailability.IN_STOCK,
                    optionLifecycleState = PUBLISHED,
                    productLifecycleState = UNPUBLISHED,
                    count = 7L,
                ),
            ),
            shouldExcludePreorderFromAvailabilityCounts = true,
            shouldCountUnpublishedInItsOwnBucket = true,
        )

        assertThat(counts[AVAILABILITY_IN_STOCK.toString()]).isEqualTo(0L)
        assertThat(counts[AVAILABILITY_UNPUBLISHED.toString()]).isEqualTo(7L)
    }

    @Test
    fun `computeAvailabilityCounts buckets sum to the total row count`() {
        val rows = publishedAndUnpublishedCounts()

        val counts = computeAvailabilityCounts(
            counts = rows,
            shouldExcludePreorderFromAvailabilityCounts = true,
            shouldCountUnpublishedInItsOwnBucket = true,
        )

        assertThat(counts.values.sum()).isEqualTo(rows.sumOf { it.count })
    }

    private fun preorderMixCounts(): List<AvailabilityCount> = listOf(
        availabilityCount(Product.BrandAvailability.IN_STOCK, ProductOption.OrderabilityType.IMMEDIATE, count = 11L),
        availabilityCount(Product.BrandAvailability.IN_STOCK, ProductOption.OrderabilityType.PREORDER, count = 5L),
        availabilityCount(Product.BrandAvailability.OUT_OF_STOCK, ProductOption.OrderabilityType.IMMEDIATE, count = 13L),
        availabilityCount(Product.BrandAvailability.OUT_OF_STOCK, ProductOption.OrderabilityType.PREORDER, count = 7L),
    )

    private fun publishedAndUnpublishedCounts(): List<AvailabilityCount> = listOf(
        availabilityCount(Product.BrandAvailability.IN_STOCK, count = 5L),
        availabilityCount(Product.BrandAvailability.OUT_OF_STOCK, count = 2L),
        availabilityCount(
            brandAvailability = Product.BrandAvailability.IN_STOCK,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            count = 3L,
        ),
        availabilityCount(
            brandAvailability = Product.BrandAvailability.IN_STOCK,
            optionLifecycleState = UNPUBLISHED,
            count = 4L,
        ),
        availabilityCount(
            brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
            optionLifecycleState = UNPUBLISHED,
            count = 4L,
        ),
        availabilityCount(
            brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            optionLifecycleState = UNPUBLISHED,
            count = 1L,
        ),
    )

    private fun availabilityCount(
        brandAvailability: Product.BrandAvailability,
        orderabilityType: ProductOption.OrderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        optionLifecycleState: LifecycleState = PUBLISHED,
        productLifecycleState: LifecycleState = PUBLISHED,
        count: Long,
    ): AvailabilityCount = AvailabilityCount(
        brandAvailability = brandAvailability,
        orderabilityType = orderabilityType,
        optionLifecycleState = optionLifecycleState,
        productLifecycleState = productLifecycleState,
        count = count,
    )
}
