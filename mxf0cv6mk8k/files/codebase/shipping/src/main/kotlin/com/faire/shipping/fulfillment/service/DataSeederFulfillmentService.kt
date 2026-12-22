package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException.Companion.conflict
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCredentialsQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.SeedProductVendorMatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * **DATA SEEDING ONLY - DO NOT USE FOR PRODUCTION FEATURES**
 *
 * Service for the data-seeder to insert fulfillment data in staging/prerelease environments.
 *
 * This service is ONLY intended for seeding test data in non-production environments and should NEVER be used
 * for production features or general credential management. All methods in this service are restricted to
 * data seeding workflows.
 *
 * For production credential management, use the appropriate production-safe services and workflows.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DataSeederFulfillmentService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory,
    private val dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory,
    private val clock: Clock,
) {

    /**
     * Creates fulfillment credentials for a brand/vendor pair.
     *
     * @throws ApiException with 409 Conflict if credentials already exist for this brand/vendor pair
     */
    fun createCredentialsForDataSeeding(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        accessToken: SecretString,
        accessTokenExpiresAt: DateTime,
        refreshToken: SecretString?,
        refreshTokenExpiresAt: DateTime?,
    ) {
        transactor.callPrimary { session ->
            val existing = FulfillmentCredentialsQueries.singleOrNullByBrandToken(session, brandToken, fulfillmentVendor)
            if (existing != null) {
                throw conflict("Fulfillment credentials already exist for this brand and vendor")
            }
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = fulfillmentVendor,
                accessToken = accessToken,
                refreshToken = refreshToken,
                accessTokenExpiresAt = accessTokenExpiresAt,
                refreshTokenExpiresAt = refreshTokenExpiresAt,
                vendorChannelId = null,
            )
        }
    }

    fun seedProductVendorMatches(productMatches: List<SeedProductVendorMatch>) {
        val now = clock.currentDateTime()

        transactor.callPrimary { session ->
            // Re-seeding can map the same vendor inventory IDs onto freshly-generated product tokens. Clear any stale
            // matches for those inventory IDs first, otherwise inventory sync (which associates matches by vendor
            // inventory ID) would silently keep only one of the duplicates.
            deleteStaleMatchesByVendorInventoryId(session, productMatches)
            session.flush() // Apply soft-deletes before the re-inserts below to avoid unique-key conflicts.

            for (productMatch in productMatches) {
                val productToken = productMatch.productToken!!.toToken<PRODUCT>()
                val fulfillmentVendor = productMatch.fulfillmentVendor!!

                dbFulfillmentProductVendorMatchesFactory.createOrUpdate(
                    session = session,
                    fulfillmentVendor = fulfillmentVendor,
                    productToken = productToken,
                    productOptionToken = null,
                    vendorProductId = productMatch.vendorId!!,
                    vendorInventoryId = productMatch.vendorId!!,
                    syncedAt = now,
                )

                for (optionMatch in productMatch.productOptionMatches) {
                    dbFulfillmentProductVendorMatchesFactory.createOrUpdate(
                        session = session,
                        fulfillmentVendor = fulfillmentVendor,
                        productToken = productToken,
                        productOptionToken = optionMatch.productOptionToken!!.toToken<PRODUCT_OPTION>(),
                        vendorProductId = optionMatch.vendorProductId!!,
                        vendorInventoryId = optionMatch.vendorInventoryId!!,
                        syncedAt = now,
                    )
                }
            }
        }
    }

    private fun deleteStaleMatchesByVendorInventoryId(
        session: WriteSession,
        productMatches: List<SeedProductVendorMatch>,
    ) {
        productMatches
            .groupBy { it.fulfillmentVendor!! }
            .forEach { (fulfillmentVendor, matchesForVendor) ->
                val vendorInventoryIds = mutableSetOf<String>()
                for (productMatch in matchesForVendor) {
                    // The base (product-level) row is seeded with vendorInventoryId == vendorId.
                    vendorInventoryIds.add(productMatch.vendorId!!)
                    // Each option row is seeded with its own vendorInventoryId.
                    productMatch.productOptionMatches.forEach { vendorInventoryIds.add(it.vendorInventoryId!!) }
                }
                FulfillmentProductVendorMatchesQueries.findEntitiesByVendorInventoryIds(
                    session = session,
                    vendorInventoryIds = vendorInventoryIds,
                    fulfillmentVendor = fulfillmentVendor,
                ).forEach { dbFulfillmentProductVendorMatchesFactory.delete(session, it) }
            }
    }
}
