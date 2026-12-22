package com.faire.catalogs.inventory.api

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class EffectiveOptionLifecycleTest {
    @Test
    fun `of demotes a published option to its parent product's lifecycle when the parent is unpublished or draft`() {
        assertThat(EffectiveOptionLifecycle.of(productLifecycleState = UNPUBLISHED, optionLifecycleState = PUBLISHED))
            .isEqualTo(UNPUBLISHED)
        assertThat(EffectiveOptionLifecycle.of(productLifecycleState = DRAFT, optionLifecycleState = PUBLISHED))
            .isEqualTo(DRAFT)
    }

    @Test
    fun `of leaves a published option as published when the parent is published or soft-deleted`() {
        assertThat(EffectiveOptionLifecycle.of(productLifecycleState = PUBLISHED, optionLifecycleState = PUBLISHED))
            .isEqualTo(PUBLISHED)
        assertThat(EffectiveOptionLifecycle.of(productLifecycleState = SOFT_DELETED, optionLifecycleState = PUBLISHED))
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `of ignores the parent product lifecycle for non-published options`() {
        for (optionLifecycleState in listOf(UNPUBLISHED, DRAFT, SOFT_DELETED)) {
            for (productLifecycleState in LifecycleState.entries) {
                assertThat(
                    EffectiveOptionLifecycle.of(
                        productLifecycleState = productLifecycleState,
                        optionLifecycleState = optionLifecycleState,
                    ),
                ).isEqualTo(optionLifecycleState)
            }
        }
    }

    @Test
    fun `allOptionProductPairs returns every option-product lifecycle combination exactly once`() {
        val pairs = EffectiveOptionLifecycle.allOptionProductPairs()

        assertThat(pairs).hasSize(LifecycleState.entries.size * LifecycleState.entries.size)
        assertThat(pairs).doesNotHaveDuplicates()
    }

    // The downcast is the point: it proves the shared list throws on mutation.
    @Suppress("DontDowncastCollectionTypes")
    @Test
    fun `allOptionProductPairs hands out a list callers cannot mutate`() {
        val pairs = EffectiveOptionLifecycle.allOptionProductPairs()

        assertThatThrownBy { (pairs as MutableList<EffectiveOptionLifecycle.OptionProductPair>).clear() }
            .isInstanceOf(UnsupportedOperationException::class.java)
        assertThat(EffectiveOptionLifecycle.allOptionProductPairs())
            .hasSize(LifecycleState.entries.size * LifecycleState.entries.size)
    }

    @Test
    fun `pairsMatching PUBLISHED returns published options under published or soft-deleted parents`() {
        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf(PUBLISHED))).containsExactlyInAnyOrder(
            EffectiveOptionLifecycle.OptionProductPair(PUBLISHED, PUBLISHED),
            EffectiveOptionLifecycle.OptionProductPair(PUBLISHED, SOFT_DELETED),
        )
    }

    @Test
    fun `pairsMatching UNPUBLISHED returns published options under unpublished parents plus all unpublished options`() {
        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf(UNPUBLISHED))).containsExactlyInAnyOrder(
            EffectiveOptionLifecycle.OptionProductPair(PUBLISHED, UNPUBLISHED),
            EffectiveOptionLifecycle.OptionProductPair(UNPUBLISHED, DRAFT),
            EffectiveOptionLifecycle.OptionProductPair(UNPUBLISHED, PUBLISHED),
            EffectiveOptionLifecycle.OptionProductPair(UNPUBLISHED, SOFT_DELETED),
            EffectiveOptionLifecycle.OptionProductPair(UNPUBLISHED, UNPUBLISHED),
        )
    }

    @Test
    fun `pairsMatching DRAFT returns published options under draft parents plus all draft options`() {
        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf(DRAFT))).containsExactlyInAnyOrder(
            EffectiveOptionLifecycle.OptionProductPair(PUBLISHED, DRAFT),
            EffectiveOptionLifecycle.OptionProductPair(DRAFT, DRAFT),
            EffectiveOptionLifecycle.OptionProductPair(DRAFT, PUBLISHED),
            EffectiveOptionLifecycle.OptionProductPair(DRAFT, SOFT_DELETED),
            EffectiveOptionLifecycle.OptionProductPair(DRAFT, UNPUBLISHED),
        )
    }

    @Test
    fun `pairsMatching SOFT_DELETED returns only soft-deleted options`() {
        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf(SOFT_DELETED))).containsExactlyInAnyOrder(
            EffectiveOptionLifecycle.OptionProductPair(SOFT_DELETED, DRAFT),
            EffectiveOptionLifecycle.OptionProductPair(SOFT_DELETED, PUBLISHED),
            EffectiveOptionLifecycle.OptionProductPair(SOFT_DELETED, SOFT_DELETED),
            EffectiveOptionLifecycle.OptionProductPair(SOFT_DELETED, UNPUBLISHED),
        )
    }

    @Test
    fun `pairsMatching with multiple targets unions the per-target pairs`() {
        val published = EffectiveOptionLifecycle.pairsMatching(setOf(PUBLISHED))
        val draft = EffectiveOptionLifecycle.pairsMatching(setOf(DRAFT))

        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf(PUBLISHED, DRAFT)))
            .containsExactlyInAnyOrderElementsOf(published + draft)
    }

    @Test
    fun `pairsMatching with no targets returns no pairs`() {
        assertThat(EffectiveOptionLifecycle.pairsMatching(setOf())).isEmpty()
    }
}
