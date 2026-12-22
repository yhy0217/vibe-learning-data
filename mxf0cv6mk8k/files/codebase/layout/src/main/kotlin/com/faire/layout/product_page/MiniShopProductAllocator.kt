package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal enum class MiniShopSlot { CONTINUE_YOUR_SEARCH, JOURNEY, COLLECTION, GRID }
internal enum class MiniShopDropReason { BELOW_MIN, DROPPED_FOR_GRID }

internal object MiniShopProductAllocator {
    const val VISIBLE_ROW_SIZE = 6

    data class Allocation(
        val products: Map<MiniShopSlot, List<Token<PRODUCT>>>,
        val dropped: Map<MiniShopSlot, MiniShopDropReason>,
    )

    private sealed interface CarouselPolicy {
        data object AlwaysShown : CarouselPolicy
        data class Droppable(val minimumProducts: Int) : CarouselPolicy
    }

    private val carouselPolicies = mapOf(
        MiniShopSlot.CONTINUE_YOUR_SEARCH to CarouselPolicy.AlwaysShown,
        MiniShopSlot.COLLECTION to CarouselPolicy.Droppable(minimumProducts = VISIBLE_ROW_SIZE),
        MiniShopSlot.JOURNEY to CarouselPolicy.Droppable(minimumProducts = VISIBLE_ROW_SIZE),
    )

    private val dropPreference = dropSetsInPreferenceOrder(
        carouselPolicies.filterValues { it is CarouselPolicy.Droppable }.keys.toList(),
    )

    fun allocate(
        sections: Map<MiniShopSlot, List<Token<PRODUCT>>>,
        gridTarget: Int,
    ): Allocation {
        var allocation = allocateOnce(sections, gridTarget, setOf())
        val gridMinimum = minOf(VISIBLE_ROW_SIZE, gridTarget.coerceAtLeast(0))
        if (sections[MiniShopSlot.GRID].isNullOrEmpty() ||
            allocation.products[MiniShopSlot.GRID].orEmpty().size >= gridMinimum
        ) {
            return allocation
        }

        for (drops in dropPreference) {
            if (drops.any { it !in sections }) continue

            val candidate = allocateOnce(sections, gridTarget, drops)
            val gridSize = candidate.products[MiniShopSlot.GRID].orEmpty().size
            if (gridSize >= gridMinimum) return candidate
            if (gridSize > allocation.products[MiniShopSlot.GRID].orEmpty().size) allocation = candidate
        }
        return allocation
    }

    private fun allocateOnce(
        sections: Map<MiniShopSlot, List<Token<PRODUCT>>>,
        gridTarget: Int,
        forcedDrops: Set<MiniShopSlot>,
    ): Allocation {
        val claimed = mutableSetOf<Token<PRODUCT>>()
        val shown = mutableMapOf<MiniShopSlot, List<Token<PRODUCT>>>()
        val dropped = forcedDrops.associateWith { MiniShopDropReason.DROPPED_FOR_GRID }.toMutableMap()
        for ((slot, policy) in carouselPolicies) {
            val input = sections[slot] ?: continue
            if (slot in forcedDrops) continue

            val products = input.asSequence().distinct().filterNot { it in claimed }.toList()
            if (policy is CarouselPolicy.Droppable && products.size < policy.minimumProducts) {
                dropped[slot] = MiniShopDropReason.BELOW_MIN
                continue
            }
            val row = products.take(VISIBLE_ROW_SIZE)
            shown[slot] = products
            claimed.addAll(row)
        }
        val grid = sections[MiniShopSlot.GRID].orEmpty().asSequence()
            .distinct()
            .filterNot { it in claimed }
            .take(gridTarget.coerceAtLeast(0))
            .toList()
        return Allocation(products = shown + (MiniShopSlot.GRID to grid), dropped = dropped)
    }

    private fun dropSetsInPreferenceOrder(slots: List<MiniShopSlot>): List<Set<MiniShopSlot>> {
        return slots.fold(listOf(setOf<MiniShopSlot>())) { subsets, slot -> subsets + subsets.map { it + slot } }
            .asSequence()
            .filter { it.isNotEmpty() }
            .sortedBy { it.size }
            .toList()
    }
}
