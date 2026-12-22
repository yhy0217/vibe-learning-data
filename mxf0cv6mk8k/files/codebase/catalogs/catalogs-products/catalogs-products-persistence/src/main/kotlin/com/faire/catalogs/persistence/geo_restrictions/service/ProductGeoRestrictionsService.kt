package com.faire.catalogs.persistence.geo_restrictions.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestriction
import com.faire.catalogs.persistence.geo_restrictions.queries.ProductGeoRestrictionQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_GEO_AVAILABILITY)

@Singleton
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
class ProductGeoRestrictionsService @Inject internal constructor(
    private val transactor: Transactor,
    private val factory: DbProductGeoRestriction.Factory,
    private val productFetcher: CatalogProductFetcher,
) {
    /**
     * Retrieves all active geo restrictions for a product as GeoConstraint protos.
     */
    fun getActiveGeoRestrictionsForProduct(
        productToken: Token<PRODUCT>,
    ): List<GeoConstraint> {
        return transactor.callPrimaryReadOnly { session ->
            ProductGeoRestrictionQueries.findActiveByProductToken(session, productToken)
                .map { it.toGeoConstraint() }
        }
    }

    /**
     * Reads current restrictions for already-authorized products from the primary so the grid sees recent edits.
     * The result has exactly one entry per requested token, even if it has no active restrictions, so the grid
     * can distinguish unrestricted products from unloaded products. An empty request needs no database read.
     */
    fun getActiveGeoRestrictionsForProducts(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, List<GeoConstraint>> {
        if (productTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            val restrictionsByProduct = ProductGeoRestrictionQueries.findActiveByProductTokens(session, productTokens)
                .groupBy({ it.productToken }, { it.toGeoConstraint() })
            productTokens.associateWith { restrictionsByProduct[it].orEmpty() }
        }
    }

    /**
     * Updates geo restrictions for a product by computing the diff between existing and new restrictions:
     * - Keeps existing active restrictions that overlap with new restrictions
     * - Deactivates existing active restrictions that are not in the new list
     * - Reactivates existing inactive restrictions that are in the new list
     * - Creates new restrictions for those that don't exist yet
     *
     * Throws notFound when the product is not owned by [brandToken]. The browser endpoint checks this
     * against the session before calling, but a service-to-service caller has no session to check, so the
     * guard lives here where every caller gets it. Checked inside the write transaction so ownership
     * cannot change between the check and the write.
     *
     * Deleted products are included on purpose. This guard asserts ownership and nothing else, and the
     * browser endpoint's own check resolves the owning brand from `OwningBrandCache`, which matches on
     * token alone. Excluding deleted products here would start rejecting a portal call that succeeds
     * today — a change to who can edit what, which is not this guard's business.
     */
    fun updateGeoRestrictions(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        geoRestrictions: List<GeoConstraint>,
    ): List<GeoConstraint> {
        return transactor.callPrimary { session ->
            productFetcher.findByTokenForBrand(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                includeDeleted = true,
            ) ?: throw notFound(productToken)

            val dbAllRestrictions = ProductGeoRestrictionQueries.findAllByProductToken(session, productToken)
            val incomingRestrictions = ProductGeoRestrictionKeyParser.parse(geoRestrictions)

            val dbExistingByKey = dbAllRestrictions.associateBy {
                RestrictionKey(it.country, it.stateOrProvince)
            }

            val diff = ProductGeoRestrictionDiffCalculator.calculate(
                existingActiveKeys = dbExistingByKey.filterValues { it.isActive }.keys,
                existingInactiveKeys = dbExistingByKey.filterValues { !it.isActive }.keys,
                incomingKeys = incomingRestrictions,
            )

            val dbRestrictionsToDeactivate = diff.keysToDeactivate.map { dbExistingByKey.getValue(it) }
            val dbRestrictionsToReactivate = diff.keysToReactivate.map { dbExistingByKey.getValue(it) }
            val dbRestrictionsToKeep = diff.keysToKeep.map { dbExistingByKey.getValue(it) }
            val restrictionsToCreate = diff.keysToCreate.toList()

            logger.info(
                message = "Updating product geo restrictions for $productToken",
                metadata = mapOf(
                    "productToken" to productToken,
                    "brandToken" to brandToken,
                    "existingCount" to dbAllRestrictions.size,
                    "incomingCount" to geoRestrictions.size,
                    "toKeep" to dbRestrictionsToKeep.size,
                    "toDeactivate" to dbRestrictionsToDeactivate.size,
                    "toReactivate" to dbRestrictionsToReactivate.size,
                    "toCreate" to restrictionsToCreate.size,
                ),
            )

            deactivateRestrictions(session, dbRestrictionsToDeactivate)
            reactivateRestrictions(session, dbRestrictionsToReactivate)

            val dbNewlyCreated = createRestrictions(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                restrictionsToCreate = restrictionsToCreate,
            )

            (dbRestrictionsToKeep + dbRestrictionsToReactivate + dbNewlyCreated).map { it.toGeoConstraint() }
        }
    }

    private fun deactivateRestrictions(
        session: WriteSession,
        restrictions: List<DbProductGeoRestriction>,
    ) {
        for (restriction in restrictions) {
            restriction.updateIsActive(false)
            session.update(restriction)
        }
    }

    private fun reactivateRestrictions(
        session: WriteSession,
        restrictions: List<DbProductGeoRestriction>,
    ) {
        for (restriction in restrictions) {
            restriction.updateIsActive(true)
            session.update(restriction)
        }
    }

    private fun createRestrictions(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        restrictionsToCreate: List<RestrictionKey>,
    ): List<DbProductGeoRestriction> {
        return restrictionsToCreate.map { key ->
            if (key.stateOrProvince != null) {
                factory.createForStateOrProvince(
                    session = session,
                    productToken = productToken,
                    brandToken = brandToken,
                    country = key.country,
                    stateOrProvince = key.stateOrProvince,
                    isActive = true,
                )
            } else {
                factory.createForCountry(
                    session = session,
                    productToken = productToken,
                    brandToken = brandToken,
                    country = key.country,
                    isActive = true,
                )
            }
        }
    }
}
