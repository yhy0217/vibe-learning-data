package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.EffectiveOptionLifecycle
import com.faire.persistence.MultiColumnCustomOrderBy
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.SortOrder
import org.hibernate.Criteria
import org.hibernate.criterion.CriteriaQuery

/**
 * Hibernate `ORDER BY` for brand-inventory `SortBy.EFFECTIVE_LIFECYCLE_STATE`.
 *
 * Inventory UI shows the **effective** option lifecycle from [EffectiveOptionLifecycle] /
 * [InventoryProductOptionForInventoryWire]: a published option under an unpublished or draft
 * parent is demoted to that parent's state. Sorting must use the same rule so page order matches
 * the rendered `effectiveLifecycleState` column.
 *
 * Emits `ORDER BY CASE … END ASC|DESC` over the option and product lifecycle columns. Each of the
 * 16 option×product pairs maps to a rank of the effective state:
 * `PUBLISHED=1`, `UNPUBLISHED=2`, `DRAFT=3`, `SOFT_DELETED=4`. ASC puts published first; DESC
 * reverses that without changing the rank table.
 *
 * Column names come from Hibernate projections on [optionLifecycleProperty] and
 * [productLifecycleProperty] (typically `"states.lifecycleState"` and
 * `"p.states.lifecycleState"`).
 */
internal class EffectiveLifecycleStateOrder(
    sortOrder: SortOrder,
    private val optionLifecycleProperty: String,
    private val productLifecycleProperty: String,
) : MultiColumnCustomOrderBy(
    sortOrder = sortOrder,
    propertyNames = listOf(optionLifecycleProperty, productLifecycleProperty),
) {
    override fun toSqlString(criteria: Criteria?, criteriaQuery: CriteriaQuery?): String {
        requireNotNull(criteria)
        requireNotNull(criteriaQuery)

        val optionColumn = criteriaQuery.getColumnsUsingProjection(criteria, optionLifecycleProperty).single()
        val productColumn = criteriaQuery.getColumnsUsingProjection(criteria, productLifecycleProperty).single()

        return buildOrderByCaseSql(
            optionColumn = optionColumn,
            productColumn = productColumn,
            ascending = isAscending,
        )
    }

    companion object {
        fun buildOrderByCaseSql(
            optionColumn: String,
            productColumn: String,
            ascending: Boolean,
        ): String {
            val whenClauses = pairsGroupedByAscRank()
                .entries
                .sortedBy { it.key }
                .joinToString(separator = "\n") { (rank, pairs) ->
                    val conditions = pairs.joinToString(separator = " OR ") { pair ->
                        "($optionColumn = '${pair.optionLifecycleState.name}' AND " +
                            "$productColumn = '${pair.productLifecycleState.name}')"
                    }
                    "  WHEN $conditions THEN $rank"
                }

            val direction = if (ascending) "ASC" else "DESC"
            return "CASE\n$whenClauses\nEND\n$direction"
        }

        private fun ascRank(effectiveLifecycleState: LifecycleState): Int {
            return when (effectiveLifecycleState) {
                LifecycleState.PUBLISHED -> 1
                LifecycleState.UNPUBLISHED -> 2
                LifecycleState.DRAFT -> 3
                LifecycleState.SOFT_DELETED -> 4
            }
        }

        private fun pairsGroupedByAscRank(): Map<Int, List<EffectiveOptionLifecycle.OptionProductPair>> {
            return EffectiveOptionLifecycle.allOptionProductPairs()
                .groupBy { pair ->
                    ascRank(
                        EffectiveOptionLifecycle.of(
                            productLifecycleState = pair.productLifecycleState,
                            optionLifecycleState = pair.optionLifecycleState,
                        ),
                    )
                }
                .mapValues { (_, pairs) ->
                    pairs.sortedWith(
                        compareBy(
                            { it.optionLifecycleState.name },
                            { it.productLifecycleState.name },
                        ),
                    )
                }
        }
    }
}
