package com.faire.catalogs.inventory.api

import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.Restrictions

object ProductOptionInventoryCriteria {
    const val ORDERABILITY_TYPE_PATH = "orderability.orderabilityType"

    /**
     * `orderability_type` is nullable, so the `IS NULL` arm is required rather than a bare `<> 'PREORDER'`,
     * which is NULL for those rows: they would be dropped from a positive filter, and dropped again by any
     * enclosing negation.
     */
    fun notPreorderOrderabilityCriterion(): Criterion {
        return Restrictions.or(
            Restrictions.isNull(ORDERABILITY_TYPE_PATH),
            Restrictions.not(Restrictions.eq(ORDERABILITY_TYPE_PATH, ProductOption.OrderabilityType.PREORDER)),
        )
    }

    /**
     * Matches rows whose [EffectiveOptionLifecycle] — the option row reconciled with its parent product at
     * [productLifecycleStatePath] — falls in [targets], expanded to exact option/parent pairs because the
     * effective lifecycle is not a column.
     *
     * Empty [targets] MUST short-circuit to a false predicate: an empty Hibernate junction renders `1=1`,
     * which would match every row and silently invert any enclosing negation.
     */
    fun effectiveOptionLifecycleCriterion(
        targets: Set<Product.LifecycleState>,
        productLifecycleStatePath: String,
    ): Criterion {
        if (targets.isEmpty()) {
            return Restrictions.sqlRestriction("0=1")
        }
        return Restrictions.disjunction().apply {
            EffectiveOptionLifecycle.pairsMatching(targets).forEach { pair ->
                add(
                    Restrictions.and(
                        Restrictions.eq("states.lifecycleState", pair.optionLifecycleState),
                        Restrictions.eq(productLifecycleStatePath, pair.productLifecycleState),
                    ),
                )
            }
        }
    }
}
