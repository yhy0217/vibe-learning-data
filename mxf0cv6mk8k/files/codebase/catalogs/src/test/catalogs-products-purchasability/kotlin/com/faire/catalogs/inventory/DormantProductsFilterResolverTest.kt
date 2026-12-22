package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.DormantProductsFilterResolver.resolveFilter
import com.faire.catalogs.inventory.service.DormantProductsFilterResolver.resolveRowFilter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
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

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class DormantProductsFilterResolverTest {
    @ParameterizedTest
    @EnumSource(BooleanFilter::class)
    fun `an available brand gets the requested filter, with the unknown constant folded into all`(
        filter: BooleanFilter,
    ) {
        val resolved = resolveFilter(
            isDormantEligibilityAvailableForBrand = true,
            requestedFilter = filter,
        )

        val expected = if (filter == BOOLEAN_FILTER_UNKNOWN) ALL else filter
        assertThat(resolved).isEqualTo(expected)
    }

    @Test
    fun `the unknown constant is treated as all, so a client that does not know a value keeps every row`() {
        assertThat(resolveFilter(isDormantEligibilityAvailableForBrand = true, requestedFilter = BOOLEAN_FILTER_UNKNOWN))
            .isEqualTo(ALL)
        assertThat(rowFilter(BOOLEAN_FILTER_UNKNOWN, state = null, isPreorder = true, isUnpublished = true))
            .isEqualTo(ALL)
    }

    @ParameterizedTest
    @EnumSource(BooleanFilter::class)
    fun `the request value is ignored while the dormant status setting is off`(filter: BooleanFilter) {
        val resolved = resolveFilter(
            isDormantEligibilityAvailableForBrand = false,
            requestedFilter = filter,
        )

        assertThat(resolved).isEqualTo(ALL)
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `only false skips the predicate on the three tabs that own their own bucket`(state: State) {
        val cannotHoldADormantRow = state == AVAILABILITY_IN_STOCK ||
            state == ORDERABILITY_PREORDER ||
            state == AVAILABILITY_UNPUBLISHED

        assertThat(rowFilter(ONLY_FALSE, state, isPreorder = true, isUnpublished = true))
            .isEqualTo(if (cannotHoldADormantRow) ALL else ONLY_FALSE)
    }

    @Test
    fun `only false keeps the predicate on the all tab`() {
        assertThat(rowFilter(ONLY_FALSE, state = null, isPreorder = true, isUnpublished = true))
            .isEqualTo(ONLY_FALSE)
    }

    @Test
    fun `only false keeps the predicate on the in stock tab regardless of the bucket flags`() {
        assertThat(rowFilter(ONLY_FALSE, AVAILABILITY_IN_STOCK, isPreorder = false, isUnpublished = false))
            .isEqualTo(ALL)
    }

    @Test
    fun `only false skips the preorder and unpublished tabs only while they own their bucket`() {
        assertThat(rowFilter(ONLY_FALSE, ORDERABILITY_PREORDER, isPreorder = true, isUnpublished = true))
            .isEqualTo(ALL)
        assertThat(rowFilter(ONLY_FALSE, ORDERABILITY_PREORDER, isPreorder = false, isUnpublished = true))
            .isEqualTo(ONLY_FALSE)
        assertThat(rowFilter(ONLY_FALSE, AVAILABILITY_UNPUBLISHED, isPreorder = true, isUnpublished = true))
            .isEqualTo(ALL)
        assertThat(rowFilter(ONLY_FALSE, AVAILABILITY_UNPUBLISHED, isPreorder = true, isUnpublished = false))
            .isEqualTo(ONLY_FALSE)
    }

    @Test
    fun `only false keeps the predicate on the deprecated states applyInventoryStateFilter leaves open`() {
        listOf(State.ACTIVE, State.BACKORDERED, State.INACTIVE).forEach { state ->
            assertThat(rowFilter(ONLY_FALSE, state, isPreorder = true, isUnpublished = true))
                .isEqualTo(ONLY_FALSE)
        }
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `only true is never skipped, because dropping it would return every row`(state: State) {
        assertThat(rowFilter(ONLY_TRUE, state, isPreorder = true, isUnpublished = true))
            .isEqualTo(ONLY_TRUE)
        assertThat(rowFilter(ONLY_TRUE, state, isPreorder = false, isUnpublished = false))
            .isEqualTo(ONLY_TRUE)
    }

    @Test
    fun `only true is never skipped on the all tab either`() {
        assertThat(rowFilter(ONLY_TRUE, state = null, isPreorder = true, isUnpublished = true))
            .isEqualTo(ONLY_TRUE)
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `all needs no predicate on any tab`(state: State) {
        assertThat(rowFilter(ALL, state, isPreorder = true, isUnpublished = true)).isEqualTo(ALL)
        assertThat(rowFilter(ALL, state, isPreorder = false, isUnpublished = false)).isEqualTo(ALL)
        assertThat(rowFilter(BOOLEAN_FILTER_UNKNOWN, state, isPreorder = true, isUnpublished = true))
            .isEqualTo(ALL)
    }

    private fun rowFilter(
        filter: BooleanFilter,
        state: State?,
        isPreorder: Boolean,
        isUnpublished: Boolean,
    ): BooleanFilter {
        return resolveRowFilter(
            filter = filter,
            state = state,
            isPreorderItsOwnBucket = isPreorder,
            isUnpublishedItsOwnBucket = isUnpublished,
        )
    }
}
