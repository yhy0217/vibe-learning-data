package com.faire.catalogs.false_oos.persistence.queries

import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

/**
 * Read-only queries for [DbFalseOosProductOptionExclusion].
 *
 * Mutations are performed directly via `session.save`/`update`/`delete` in
 * `FalseOosExclusionService`, which orchestrates the upsert + tiered-cadence + banner-cache
 * invalidation flow.
 */
internal object FalseOosProductOptionExclusionQueries :
    EntityQueries<DbFalseOosProductOptionExclusion>(DbFalseOosProductOptionExclusion::class.java) {

    /**
     * Look up the exclusion row for a `(brandToken, productOptionToken)` pair. Returns null if the
     * brand has never excluded this option.
     *
     * The JSONB `exclusionHistory` column is lazily fetched, so this read does not pay the
     * deserialization cost on the banner hot path.
     */
    fun singleOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbFalseOosProductOptionExclusion? {
        return session.createYawnCriteria(DbFalseOosProductOptionExclusionTable) { exclusion ->
            addEq(exclusion.brandToken, brandToken)
            addEq(exclusion.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    /**
     * Projection of just `first_excluded_at` for a `(brandToken, productOptionToken)` pair. Avoids
     * hydrating the entity (and lazy-loading the JSONB history) when only the suppression-window
     * check is needed.
     */
    fun firstExcludedAt(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DateTime? {
        return session.createYawnCriteria(DbFalseOosProductOptionExclusionTable) { exclusion ->
            addEq(exclusion.brandToken, brandToken)
            addEq(exclusion.productOptionToken, productOptionToken)
        }.applyProjection { project(it.firstExcludedAt) }.uniqueResult()
    }

    /**
     * Look up exclusion rows matching any of the given `(brandToken, productOptionToken)` keys.
     * Empty input returns an empty list without hitting the database.
     */
    fun findByKeys(
        session: ReadSession,
        keys: Collection<BrandProductOptionExclusionKey>,
    ): List<DbFalseOosProductOptionExclusion> {
        if (keys.isEmpty()) return listOf()
        return session.createYawnCriteria(DbFalseOosProductOptionExclusionTable) { exclusion ->
            val disjunction = keys.map { key ->
                YawnRestrictions.and(
                    YawnRestrictions.eq(exclusion.brandToken, key.brandToken),
                    YawnRestrictions.eq(exclusion.productOptionToken, key.productOptionToken),
                )
            }
            add(YawnRestrictions.or(*disjunction.toTypedArray()))
        }.list()
    }
}

/**
 * Composite key for batched lookups and deletes against [DbFalseOosProductOptionExclusion].
 */
data class BrandProductOptionExclusionKey(
    val brandToken: Token<BRAND>,
    val productOptionToken: Token<PRODUCT_OPTION>,
)
