package com.faire.catalogs.persistence.pricing_parity.price_violation.queries
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolationTable
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolationTableDefType
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

private const val DEFAULT_MAX_RESULTS = 100_000

object ProductOptionPriceViolationQueries :
    EntityWithTokenQueries<DbCatalogProductOptionPriceViolation, PRODUCT_OPTION_PRICE_VIOLATION>
    (DbCatalogProductOptionPriceViolation::class.java) {

    fun checkProductForViolationsInState(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        violationState: ViolationState,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductOptionPriceViolationTable) { violation ->
            addEq(violation.violationState, violationState)
            addEq(violation.productToken, productToken)
        }.exists()
    }

    /**
     * Distinct products with a non-appealed violation in [violationState] under any of [auditTokens],
     * restricted to products currently in [productState] when it is set. Soft-deleted products are skipped;
     * a product with no catalogs row is still returned, so replication lag never hides a violation.
     */
    fun findValidProductTokensByAuditTokens(
        session: ReadSession,
        auditTokens: Collection<Token<PRICING_VIOLATION_AUDIT>>,
        violationState: ViolationState,
        productState: Product.State? = null,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): Set<Token<PRODUCT>> {
        if (auditTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
            addIn(violations.pricingViolationAuditToken, auditTokens)
            addEq(violations.violationState, violationState)
            addOr(
                YawnRestrictions.isNull(violations.resolutionType),
                YawnRestrictions.ne(violations.resolutionType, ResolutionType.APPEALED),
            )
            if (productState != null) {
                addExists(DbCatalogProductTable.forSubQuery()) { products ->
                    addEq(products.token, violations.productToken)
                    addEq(products.states.state, productState)
                }
            }
            addNotExists(DbCatalogProductTable.forSubQuery()) { products ->
                addEq(products.token, violations.productToken)
                addEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            }
            project(violations.productToken)
        }.distinct().maxResults(maxResults).set()
    }

    /**
     * Of [productTokens], those with a violation in [violationState] on any of [brandToken]'s audits, restricted to
     * products currently in [productState] when it is set. Soft-deleted products are skipped, as in
     * [findValidProductTokensByAuditTokens].
     */
    fun findProductTokensWithBrandViolationInState(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
        violationState: ViolationState,
        productState: Product.State? = null,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
            addIn(violations.productToken, productTokens)
            addEq(violations.violationState, violationState)
            addExists(DbCatalogPricingViolationAuditTable.forSubQuery()) { audits ->
                addEq(violations.pricingViolationAuditToken, nullable(audits.token))
                addEq(audits.brandToken, brandToken)
            }
            if (productState != null) {
                addExists(DbCatalogProductTable.forSubQuery()) { products ->
                    addEq(products.token, violations.productToken)
                    addEq(products.states.state, productState)
                }
            }
            addNotExists(DbCatalogProductTable.forSubQuery()) { products ->
                addEq(products.token, violations.productToken)
                addEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            }
            project(violations.productToken)
        }.distinct().set()
    }

    fun findByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
        maxResults: Int,
    ): List<DbCatalogProductOptionPriceViolation> {
        return session.createYawnCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
            addEq(violations.pricingViolationAuditToken, pricingViolationAuditToken)
            orderDesc(violations.token)
        }.maxResults(maxResults).list()
    }

    /** Counts the violations of each audit in [pricingViolationAuditTokens]; audits with none are absent. */
    fun countByPricingViolationAuditTokens(
        session: ReadSession,
        pricingViolationAuditTokens: Set<Token<PRICING_VIOLATION_AUDIT>>,
    ): Map<Token<PRICING_VIOLATION_AUDIT>, Long> {
        if (pricingViolationAuditTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
            val auditToken = addIsNotNull(violations.pricingViolationAuditToken)
            addIn(auditToken, pricingViolationAuditTokens)
            project(YawnProjections.pair(YawnProjections.groupBy(auditToken), YawnProjections.count(violations.token)))
        }.list().toMap()
    }

    /** How many of the audit's violations have each violation state and resolution type, counted in SQL. */
    fun countByStateAndResolutionTypeForPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): List<StateAndResolutionTypeCount> {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
            addEq(violations.pricingViolationAuditToken, pricingViolationAuditToken)
            project(
                ProductOptionPriceViolationQueries_StateAndResolutionTypeCountProjection.create(
                    violationState = YawnProjections.groupBy(violations.violationState),
                    resolutionType = YawnProjections.groupBy(violations.resolutionType),
                    count = YawnProjections.count(violations.id),
                ),
            )
        }.list()
    }

    fun countDistinctValidProductsByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): Long {
        return validByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken)
            .countDistinct { productToken }
    }

    fun countResolvedValidByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): Long {
        return resolvedValidByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken).rowCount()
    }

    fun countDistinctUnresolvedValidProductsByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): Long {
        return validByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken)
            .applyFilter { violations ->
                addNotEq(violations.violationState, ViolationState.RESOLVED)
            }
            .countDistinct { productToken }
    }

    fun findLatestValidResolvedAtByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): DateTime? {
        val hasUntimedResolution = resolvedValidByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken)
            .applyFilter { violations -> addIsNull(violations.resolvedAt) }
            .exists()
        if (hasUntimedResolution) return null

        return resolvedValidByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken)
            .applyProjection { violations ->
                val nonNullResolvedAt = addIsNotNull(violations.resolvedAt)
                project(YawnProjections.max(nonNullResolvedAt))
            }
            .uniqueResult()
    }

    private fun resolvedValidByPricingViolationAuditTokenCriteria(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): EntityYawnQueryBuilder<DbCatalogProductOptionPriceViolation, DbCatalogProductOptionPriceViolationTableDefType> {
        return validByPricingViolationAuditTokenCriteria(session, pricingViolationAuditToken)
            .applyFilter { violations ->
                addEq(violations.violationState, ViolationState.RESOLVED)
            }
    }

    private fun validByPricingViolationAuditTokenCriteria(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
    ): EntityYawnQueryBuilder<
        DbCatalogProductOptionPriceViolation,
        DbCatalogProductOptionPriceViolationTableDefType,
        > = session.createYawnCriteria(DbCatalogProductOptionPriceViolationTable) { violations ->
        addEq(violations.pricingViolationAuditToken, pricingViolationAuditToken)
        addOr(
            YawnRestrictions.isNull(violations.resolutionType),
            YawnRestrictions.ne(violations.resolutionType, ResolutionType.APPEALED),
        )
    }

    @YawnProjection
    data class StateAndResolutionTypeCount(
        val violationState: ViolationState,
        val resolutionType: ResolutionType?,
        val count: Long,
    )
}
