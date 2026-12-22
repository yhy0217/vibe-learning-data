package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.query.YawnQueryScopeWithWhere
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.sql.JoinType
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal object BrandQueries : EntityWithTokenQueries<DbBrand, BRAND>(DbBrand::class.java) {

    fun getShopCurrencyByBrandTokens(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, CurrencyUnit> {
        if (brandTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addIn(brands.token, brandTokens)
            project(YawnProjections.pair(brands.token, brands.shopCurrency))
        }.list().toMap()
    }

    fun getFulfilledByFaireStatusByToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): FulfilledByFaireStatusType {
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addEq(brands.token, brandToken)
            project(brands.fulfilledByFaireStatus)
        }.uniqueResult() ?: throw notFound(message = "Brand with token $brandToken has fulfilledByFaireStatus as null")
    }

    fun findFulfilledByFaireStatusByToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): FulfilledByFaireStatusType? {
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addEq(brands.token, brandToken)
            project(brands.fulfilledByFaireStatus)
        }.uniqueResult()
    }

    fun getFulfilledByFaireStatusMapByTokens(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, FulfilledByFaireStatusType> {
        return session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addIn(brands.token, brandTokens)
            project(
                YawnProjections.pair(brands.token, brands.fulfilledByFaireStatus),
            )
        }.list().toMap()
    }

    fun findFirstActivatedSinceBrandTokens(
        session: ReadSession,
        now: DateTime,
        firstActiveAt: DateTime,
    ): List<Token<BRAND>> {
        return session.createActiveBrandCriteria(now)
            .applyFilter { brands ->
                addGe(brands.firstActiveAt, firstActiveAt)
                addLe(brands.firstActiveAt, now)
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
        return findBrandsByFyvClassification(
            session = session,
            now = now,
            lowFyvCutoff = featuredNewArrivalsAtCutoffLowFYV,
            standardFyvCutoff = featuredNewArrivalsAtCutoff,
        ) { _, accounts, cutoff ->
            addGe(accounts.featuredNewArrivalsStartAt, cutoff)
        }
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
        return findBrandsByFyvClassification(
            session = session,
            now = now,
            lowFyvCutoff = featuredNewArrivalsWithFDIncentiveCutoffLowFYV,
            standardFyvCutoff = featuredNewArrivalsWithFDIncentiveCutoff,
        ) { _, accounts, cutoff ->
            addIsNotNull(accounts.fdAdoptionIncentiveCompletedAt)
            addGe(accounts.featuredNewArrivalsStartAt, cutoff)
        }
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
        return findBrandsByFyvClassification(
            session = session,
            now = now,
            lowFyvCutoff = featuredNonNewArrivalsWithFDIncentiveCutoff,
            standardFyvCutoff = featuredNonNewArrivalsWithFDIncentiveCutoff,
        ) { _, accounts, cutoff ->
            addIsNull(accounts.featuredNewArrivalsStartAt)
            addGe(accounts.fdAdoptionIncentiveCompletedAt, cutoff)
        }
    }

    /**
     * Helper to find brands split by FYV classification with custom criteria.
     * Queries LOW FYV brands and STANDARD FYV brands separately using different cutoffs,
     * then combines the results.
     */
    private fun findBrandsByFyvClassification(
        session: ReadSession,
        now: DateTime,
        lowFyvCutoff: DateTime,
        standardFyvCutoff: DateTime,
        additionalCriteria: YawnQueryScopeWithWhere<DbBrand, DbBrand>.(
            brands: DbBrandTableDefType,
            accounts: DbBrandAccountTableDef<DbBrand>,
            cutoff: DateTime,
        ) -> Unit,
    ): Set<Token<BRAND>> {
        val lowFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)

            additionalCriteria(brands, accounts, lowFyvCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        val standardFyvBrands = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
            addActiveBrandCriteria(brands, now)
            val accounts = join(brands.brandAccounts)

            additionalCriteria(brands, accounts, standardFyvCutoff)

            val lowFyvBrandTokens = createProjectedSubQuery(DbBrandFirstYearValueClassificationTable.forSubQuery()) { classifications ->
                addEq(classifications.classification, BrandFirstYearValueClassification.LOW)
                project(classifications.brandToken)
            }
            addNotIn(brands.token, lowFyvBrandTokens)

            project(brands.token)
        }.distinct().set()

        return lowFyvBrands + standardFyvBrands
    }

    fun getBrandsDataForCartItemIssuesValidation(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): List<BrandDataForCartItemIssuesValidation> {
        return session.createYawnProjectedCriteria(DbBrandTable) { brand ->
            val shippingAddress = join(brand.shippingAddress, JoinType.LEFT_OUTER_JOIN)

            addIn(brand.token, brandTokens)

            project(
                BrandQueries_BrandDataForCartItemIssuesValidationProjection.create(
                    token = brand.token,
                    active = brand.active,
                    shipsFrom = brand.shipsFrom,
                    shippingAddressCountry = shippingAddress.country,
                    basedIn = brand.basedIn,
                ),
            )
        }.list()
    }

    @YawnProjection
    internal data class BrandDataForCartItemIssuesValidation(
        val token: Token<BRAND>,
        val active: Boolean,
        val shipsFrom: Country?,
        val shippingAddressCountry: Country?,
        val basedIn: Country?,
    ) {
        fun shipsFromCountry(): Country = shipsFrom ?: shippingAddressCountry ?: basedIn ?: Country.USA
    }
}

private fun ReadSession.createActiveBrandCriteria(
    now: DateTime,
): EntityYawnQueryBuilder<DbBrand, DbBrandTableDefType> {
    return createYawnCriteria(DbBrandTable) { brands ->
        addActiveBrandCriteria(brands, now)
    }
}

private fun <T : Any> YawnQueryScopeWithWhere<T, T>.addActiveBrandCriteria(
    brands: DbBrandTableDef<T>,
    now: DateTime,
) {
    addEq(brands.active, true)
    addOr(
        YawnRestrictions.isNull(brands.vacationStartDate),
        YawnRestrictions.isNull(brands.vacationEndDate),
        YawnRestrictions.ge(brands.vacationStartDate, now),
        YawnRestrictions.le(brands.vacationEndDate, now),
    )
}
