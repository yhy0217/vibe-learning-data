package com.faire.catalogs.persistence.queries

import com.faire.catalogs.brand.service.CatalogsBrandMilestones
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestone
import com.faire.catalogs.persistence.replicated.entities.DbCatalogBrandMilestoneTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.UserMilestone.BrandMilestone
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

private const val BRAND_IN_CHUNK_SIZE = 500

object BrandMilestoneQueries {
    fun getOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandMilestone: BrandMilestone,
    ): DbCatalogBrandMilestone? {
        // If the milestone you're looking for is not replicated to catalogs service,
        // add it to the list of allowed milestones and re-run the backfill.
        require(brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES) {
            "Requested milestone of type $brandMilestone is not in the set of milestones replicated to catalogs."
        }
        return session.createYawnCriteria(DbCatalogBrandMilestoneTable) { milestone ->
            addEq(milestone.brandMilestone, brandMilestone)
            addEq(milestone.brandToken, brandToken)
        }.uniqueResult()
    }

    fun wasMilestoneUpdatedSince(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandMilestone: BrandMilestone,
        sinceExclusive: DateTime,
    ): Boolean {
        require(brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES) {
            "Requested milestone of type $brandMilestone is not in the set of milestones replicated to catalogs."
        }
        val dbBrandMilestone = getOrNull(session, brandToken, brandMilestone) ?: return false
        return dbBrandMilestone.updatedAt.isAfter(sinceExclusive)
    }

    /**
     * Returns the subset of [brandTokens] whose [brandMilestone] row has `updatedAt > [sinceExclusive]`. Brands without
     * any milestone row of this type are not included. Chunks the brand-token IN list at [BRAND_IN_CHUNK_SIZE].
     */
    fun findBrandTokensWithMilestoneUpdatedSince(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        brandMilestone: BrandMilestone,
        sinceExclusive: DateTime,
    ): Set<Token<BRAND>> {
        require(brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES) {
            "Requested milestone of type $brandMilestone is not in the set of milestones replicated to catalogs."
        }
        if (brandTokens.isEmpty()) return setOf()
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbCatalogBrandMilestoneTable) { milestones ->
                addIn(milestones.brandToken, chunk)
                addEq(milestones.brandMilestone, brandMilestone)
                addGt(milestones.updatedAt, sinceExclusive)
                project(milestones.brandToken)
            }.list()
        }
    }

    /**
     * Returns the `updatedAt` of each brand's [brandMilestone] row, for whichever of [brandTokens] have one. Use this
     * when a decision compares two milestones against each other; prefer the window helpers here when a fixed cutoff
     * is enough. Chunks the brand-token IN list at [BRAND_IN_CHUNK_SIZE].
     */
    fun findMilestoneUpdatedAtByBrandToken(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        brandMilestone: BrandMilestone,
    ): Map<Token<BRAND>, DateTime> {
        require(brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES) {
            "Requested milestone of type $brandMilestone is not in the set of milestones replicated to catalogs."
        }
        if (brandTokens.isEmpty()) return mapOf()
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbCatalogBrandMilestoneTable) { milestones ->
                addIn(milestones.brandToken, chunk)
                addEq(milestones.brandMilestone, brandMilestone)
                project(YawnProjections.pair(milestones.brandToken, milestones.updatedAt))
            }.list()
        }.toMap()
    }

    /**
     * Returns the subset of [brandTokens] whose [brandMilestone] row has
     * `updatedAt >= [updatedAtInclusiveStart]` and `updatedAt < [updatedAtExclusiveEnd]`.
     */
    fun findBrandTokensWithMilestoneUpdatedInRange(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        brandMilestone: BrandMilestone,
        updatedAtInclusiveStart: DateTime,
        updatedAtExclusiveEnd: DateTime,
    ): Set<Token<BRAND>> {
        require(brandMilestone in CatalogsBrandMilestones.ALLOWED_MILESTONES) {
            "Requested milestone of type $brandMilestone is not in the set of milestones replicated to catalogs."
        }
        if (brandTokens.isEmpty()) return setOf()
        return brandTokens.chunked(BRAND_IN_CHUNK_SIZE).flatMapTo(mutableSetOf()) { chunk ->
            session.createYawnProjectedCriteria(DbCatalogBrandMilestoneTable) { milestones ->
                addIn(milestones.brandToken, chunk)
                addEq(milestones.brandMilestone, brandMilestone)
                addGe(milestones.updatedAt, updatedAtInclusiveStart)
                addLt(milestones.updatedAt, updatedAtExclusiveEnd)
                project(milestones.brandToken)
            }.list()
        }
    }
}
