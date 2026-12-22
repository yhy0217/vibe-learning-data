@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.product_based_collections

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateTransition.Result
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionState.DELETED
import com.faire.proto.data.ProductBasedCollectionState.DRAFT
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionStateMachineTest {
    @Test
    fun `valid transitions are accepted`() {
        val validTransitions = listOf(
            DRAFT to PUBLISHED,
            DRAFT to DELETED,
            PUBLISHED to ARCHIVED,
            PUBLISHED to DELETED,
            ARCHIVED to PUBLISHED,
            ARCHIVED to DELETED,
        )
        for ((from, to) in validTransitions) {
            assertTransition(from = from, to = to, expectValid = true)
        }
    }

    @Test
    fun `invalid transitions are rejected (including DELETED as terminal)`() {
        val invalidTransitions = listOf(
            DRAFT to ARCHIVED,
            PUBLISHED to DRAFT,
            ARCHIVED to DRAFT,
            // DELETED is terminal: no outbound transition is valid.
            DELETED to DRAFT,
            DELETED to PUBLISHED,
            DELETED to ARCHIVED,
            DELETED to DELETED,
        )
        for ((from, to) in invalidTransitions) {
            assertTransition(from = from, to = to, expectValid = false)
        }
    }

    @Test
    fun `invalid transition error message names the source and target states`() {
        val entity = mockEntity(DELETED)
        val transition = ProductBasedCollectionStateMachine.checkTransition(entity, PUBLISHED)
        assertThat(transition.result).isInstanceOf(Result.Invalid::class.java)
        val error = (transition.result as Result.Invalid).error
        assertThat(error).contains("DELETED").contains("PUBLISHED")
    }

    private fun assertTransition(
        from: ProductBasedCollectionState,
        to: ProductBasedCollectionState,
        expectValid: Boolean,
    ) {
        val entity = mockEntity(from)
        val result = ProductBasedCollectionStateMachine.checkTransition(entity, to).result
        if (expectValid) {
            assertThat(result)
                .withFailMessage("Expected $from -> $to to be valid, got %s", result)
                .isEqualTo(Result.Valid)
        } else {
            assertThat(result)
                .withFailMessage("Expected $from -> $to to be invalid, got %s", result)
                .isInstanceOf(Result.Invalid::class.java)
        }
    }

    private fun mockEntity(state: ProductBasedCollectionState): DbProductBasedCollection {
        val entity = mockk<DbProductBasedCollection>(relaxed = true)
        every { entity.state } returns state
        return entity
    }
}
