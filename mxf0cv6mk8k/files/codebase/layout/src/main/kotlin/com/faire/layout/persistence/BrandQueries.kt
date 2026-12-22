package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.query.YawnRestrictions.ge
import com.faire.yawn.query.YawnRestrictions.isNull
import com.faire.yawn.query.YawnRestrictions.le
import org.joda.time.DateTime

internal object BrandQueries : EntityWithTokenQueries<DbBrand, BRAND>(DbBrand::class.java) {
    fun findFirstActivatedSinceBrandTokens(
        session: ReadSession,
        now: DateTime,
        firstActiveAt: DateTime,
    ): List<Token<BRAND>> {
        return session.createActiveBrandCriteria(now)
            .applyFilter { row ->
                addGe(row.firstActiveAt, firstActiveAt)
            }
            .applyProjection { project(it.token) }.distinct()
            .list()
    }

    fun findNewArrivalBrandTokensFilteredByFyv(
        session: ReadSession,
        now: DateTime,
        featuredNewArrivalsAtCutoff: DateTime,
        featuredNewArrivalsAtCutoffLowFYV: DateTime,
        featuredNewArrivalsWithFDIncentiveCutoff: DateTime,
        featuredNewArrivalsWithFDIncentiveCutoffLowFYV: DateTime,
        featuredNonNewArrivalsWithFDIncentiveCutoff: DateTime,
    ): List<Token<BRAND>> {
        // Tier 1: Featured new arrivals (brands within their featured period based on FYV classification)
        val tier1Brands = findFeaturedNewArrivalBrands(
            session = session,
            now = now,
            featuredNewArrivalsAtCutoff = featuredNewArrivalsAtCutoff,
            featuredNewArrivalsAtCutoffLowFYV = featuredNewArrivalsAtCutoffLowFYV,
        )

        // Tier 2: Featured new arrivals with FD adoption incentive completed
        val tier2Brands = findFeaturedNewArrivalBrandsWithFDIncentive(
            session = session,
            now = now,
            featuredNewArrivalsWithFDIncentiveCutoff = featuredNewArrivalsWithFDIncentiveCutoff,
            featuredNewArrivalsWithFDIncentiveCutoffLowFYV = featuredNewArrivalsWithFDIncentiveCutoffLowFYV,
        )

        // Tier 3: Non-featured brands with FD adoption incentive completed
        val tier3Brands = findNonFeaturedBrandsWithFDIncentive(
            session = session,
            now = now,
            featuredNonNewArrivalsWithFDIncentiveCutoff = featuredNonNewArrivalsWithFDIncentiveCutoff,
        )

        return (tier1Brands + tier2Brands + tier3Brands).toList()
    }

    /**
     * Tier 1: Featured new arrival brands (within their featured period based on FYV classification)
     */
    private fun findFeaturedNewArrivalBrands(
        session: ReadSession,
        now: DateTime,
        featuredNewArrivalsAtCutoff: DateTime,
        featuredNewArrivalsAtCutoffLowFYV: DateTime,
    ): Set<Token<BRAND>> {
        // LOW FYV brands (14-day window)
        val lowFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addGe(accounts.featuredNewArrivalsStartAt, featuredNewArrivalsAtCutoffLowFYV)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        // STANDARD FYV brands (21-day window)
        val standardFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addGe(accounts.featuredNewArrivalsStartAt, featuredNewArrivalsAtCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addNotIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        return lowFyvBrands + standardFyvBrands
    }

    /**
     * Tier 2: Featured new arrival brands with FD adoption incentive completed
     */
    private fun findFeaturedNewArrivalBrandsWithFDIncentive(
        session: ReadSession,
        now: DateTime,
        featuredNewArrivalsWithFDIncentiveCutoff: DateTime,
        featuredNewArrivalsWithFDIncentiveCutoffLowFYV: DateTime,
    ): Set<Token<BRAND>> {
        // LOW FYV brands (14-day window)
        val lowFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addIsNotNull(accounts.fdAdoptionIncentiveCompletedAt)
            addGe(accounts.featuredNewArrivalsStartAt, featuredNewArrivalsWithFDIncentiveCutoffLowFYV)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        // STANDARD FYV brands (21-day window)
        val standardFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addIsNotNull(accounts.fdAdoptionIncentiveCompletedAt)
            addGe(accounts.featuredNewArrivalsStartAt, featuredNewArrivalsWithFDIncentiveCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addNotIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        return lowFyvBrands + standardFyvBrands
    }

    /**
     * Tier 3: Non-featured brands with FD adoption incentive completed
     * (brands that never had featuredNewArrivalsStartAt set but completed FD adoption)
     */
    private fun findNonFeaturedBrandsWithFDIncentive(
        session: ReadSession,
        now: DateTime,
        featuredNonNewArrivalsWithFDIncentiveCutoff: DateTime,
    ): Set<Token<BRAND>> {
        // LOW FYV brands
        val lowFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addIsNull(accounts.featuredNewArrivalsStartAt)
            addGe(accounts.fdAdoptionIncentiveCompletedAt, featuredNonNewArrivalsWithFDIncentiveCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        // STANDARD FYV brands
        val standardFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)
            addIsNull(accounts.featuredNewArrivalsStartAt)
            addGe(accounts.fdAdoptionIncentiveCompletedAt, featuredNonNewArrivalsWithFDIncentiveCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addNotIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        return lowFyvBrands + standardFyvBrands
    }

    fun getActiveBrandTokensByTokens(
        session: ReadSession,
        tokens: List<Token<BRAND>>,
    ): List<Token<BRAND>> {
        if (tokens.isEmpty()) return listOf()

        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addIn(brands.token, tokens)
            addEq(brands.active, true)
            project(brands.token)
        }.list()
    }

    fun getMadeIn(session: ReadSession, brandToken: Token<BRAND>): Country? {
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addEq(brands.token, brandToken)
            project(brands.madeInCountry)
        }.uniqueResult()
    }

    /** The brand's `lastProductAddedAt`. Null when it has none, and for an unknown brand. */
    fun getBrandLastProductAddedAtByToken(session: ReadSession, brandToken: Token<BRAND>): DateTime? {
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addEq(brands.token, brandToken)
            project(brands.lastProductAddedAt)
        }.uniqueResult()
    }

    fun singleOrNullByTokenOrAlias(session: ReadSession, tokenOrAlias: String): DbBrand? {
        return if (tokenOrAlias.isValidTokenOf(BRAND)) {
            BrandQueries.findByTokenOrNull(session, tokenOrAlias.toToken())
        } else {
            session.createYawnCriteria(DbBrandSubdomainTable) { row ->
                addEq(row.cid.subdomain, tokenOrAlias)
                addEq(row.deleted, false)
            }.uniqueResult()?.brand
        }
    }
}

private fun ReadSession.createActiveBrandCriteria(
    now: DateTime,
): EntityYawnQueryBuilder<DbBrand, DbBrandTableDefType> {
    return createYawnCriteria(DbBrandTable) { row ->
        addActiveBrandCriteria(row, now)
    }
}

private fun <T : Any> YawnQueryScopeWithWhere<T, T>.addActiveBrandCriteria(
    brands: DbBrandTableDef<T>,
    now: DateTime,
) {
    addEq(brands.active, true)
    addOr(
        isNull(brands.vacationStartDate),
        isNull(brands.vacationEndDate),
        ge(brands.vacationStartDate, now),
        le(brands.vacationEndDate, now),
    )
}
