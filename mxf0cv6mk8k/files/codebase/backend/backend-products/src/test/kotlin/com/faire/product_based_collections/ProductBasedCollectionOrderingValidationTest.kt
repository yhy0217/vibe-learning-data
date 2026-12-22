package com.faire.product_based_collections

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductBasedCollectionOrderingRequest.ProductBasedCollectionOrdering
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionOrderingValidationTest {
    private val acceptAnyToken: (String) -> Unit = { /* accept any */ }

    @Test
    fun `returns the inclusive range for a simple two-entry swap`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = 2),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 2, newIndex = 0),
        )
        val range = orderings.validateAndGetRange(acceptAnyToken)
        assertThat(range).isEqualTo(
            ProductBasedCollectionOrderingRange(orderingStart = 0, orderingEnd = 2),
        )
    }

    @Test
    fun `range covers the smallest old or newIndex and the largest old or newIndex across all entries`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 4),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 5, newIndex = 2),
        )
        val range = orderings.validateAndGetRange(acceptAnyToken)
        assertThat(range).isEqualTo(
            ProductBasedCollectionOrderingRange(orderingStart = 1, orderingEnd = 5),
        )
    }

    @Test
    fun `validateToken predicate is invoked for every key`() {
        val seenTokens = mutableListOf<String>()
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = 1),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 0),
        )
        orderings.validateAndGetRange { seenTokens.add(it) }
        assertThat(seenTokens).containsExactlyInAnyOrder("tok-a", "tok-b")
    }

    @Test
    fun `throws bad request when oldIndex is null`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = null, newIndex = 1),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 0),
        )
        assertThatThrownBy { orderings.validateAndGetRange(acceptAnyToken) }
            .isBadRequest("both oldIndex and newIndex must be provided for each ordering")
    }

    @Test
    fun `throws bad request when newIndex is null`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = null),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 0),
        )
        assertThatThrownBy { orderings.validateAndGetRange(acceptAnyToken) }
            .isBadRequest("both oldIndex and newIndex must be provided for each ordering")
    }

    @Test
    fun `throws bad request when oldIndex equals newIndex (no-op move)`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 1),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = 2),
        )
        assertThatThrownBy { orderings.validateAndGetRange(acceptAnyToken) }
            .isBadRequest("oldIndex and newIndex must be different")
    }

    @Test
    fun `throws bad request when two entries share the same newIndex destination`() {
        val orderings = mapOf(
            "tok-a" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = 2),
            "tok-b" to ProductBasedCollectionOrdering(oldIndex = 1, newIndex = 2),
        )
        assertThatThrownBy { orderings.validateAndGetRange(acceptAnyToken) }
            .isBadRequest("newIndex must be unique")
    }

    @Test
    fun `throws bad request for an empty ordering map (range invariant violated)`() {
        val orderings = mapOf<String, ProductBasedCollectionOrdering>()
        assertThatThrownBy { orderings.validateAndGetRange(acceptAnyToken) }
            .isBadRequest("orderingStart must be less than orderingEnd")
    }

    @Test
    fun `propagates the validateToken callback's exception`() {
        val orderings = mapOf(
            "bad-token" to ProductBasedCollectionOrdering(oldIndex = 0, newIndex = 1),
        )
        assertThatThrownBy {
            orderings.validateAndGetRange { token ->
                if (token == "bad-token") error("rejected: $token")
            }
        }.hasMessage("rejected: bad-token")
    }
}
