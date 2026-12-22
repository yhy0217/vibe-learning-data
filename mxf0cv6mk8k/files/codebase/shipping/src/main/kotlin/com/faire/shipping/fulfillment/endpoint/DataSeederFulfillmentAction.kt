package com.faire.shipping.fulfillment.endpoint

import com.faire.api.DoNotMarkAsUnused
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.DataSeederAccess
import com.faire.persistence.SecretString
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shipping.fulfillment.service.DataSeederFulfillmentService
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.InsertFulfillmentCredentialsRequest
import com.faire.shipping.proto.InsertFulfillmentCredentialsResponse
import com.faire.shipping.proto.SeedFulfillmentProductVendorMatchesRequest
import com.faire.shipping.proto.SeedFulfillmentProductVendorMatchesResponse
import com.faire.shipping.proto.SeedProductVendorMatch
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * **DATA SEEDING ONLY - DO NOT USE FOR PRODUCTION FEATURES**
 *
 * Admin endpoints for the data-seeder service to insert fulfillment data into staging/prerelease environments.
 *
 * These endpoints are ONLY intended for seeding test data in non-production environments and should NEVER be used
 * for production features or general credential management. They are restricted to:
 * - Data-seeder service access only (via @DataSeederAccess)
 * - Staging and prerelease environments only (enforced at runtime)
 *
 * For production credential management, use the appropriate production-safe APIs and workflows.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DataSeederFulfillmentAction @Inject constructor(
    private val dataSeederFulfillmentService: DataSeederFulfillmentService,
    private val env: Env,
) : WebAction {

    /**
     * **DATA SEEDING ONLY - DO NOT USE FOR PRODUCTION FEATURES**
     *
     * Inserts fulfillment credentials for a brand/vendor pair in staging/prerelease environments.
     * This method is ONLY for the data-seeder service to populate test data and must NOT be used
     * for any production features or general credential management.
     */
    @Post("/api/v3/shipping/admin/fulfillment/credentials")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @DataSeederAccess
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @DoNotLogRequest
    fun insertCredentials(
        @RequestBody request: InsertFulfillmentCredentialsRequest,
    ): InsertFulfillmentCredentialsResponse {
        val brandTokenStr = requireRequestNotNull(request.brandToken) { "brandToken is required" }
        requireRequest(brandTokenStr.isValidTokenOf(BRAND)) { "brandToken must be a valid brand token" }
        val fulfillmentVendor = requireRequestNotNull(request.fulfillmentVendor) { "fulfillmentVendor is required" }
        val accessToken = requireRequestNotNull(request.accessToken) { "accessToken is required" }
        val accessTokenExpiresAt = requireRequestNotNull(request.accessTokenExpiresAt) { "accessTokenExpiresAt is required" }

        requireRequest(env.isStagingOrPrerelease) {
            "This endpoint is only available in prerelease or staging environments"
        }

        val brandToken = brandTokenStr.toToken<BRAND>()

        dataSeederFulfillmentService.createCredentialsForDataSeeding(
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            accessToken = SecretString(accessToken),
            refreshToken = request.refreshToken?.let { SecretString(it) },
            accessTokenExpiresAt = accessTokenExpiresAt.toDateTime(),
            refreshTokenExpiresAt = request.refreshTokenExpiresAt?.toDateTime(),
        )

        return InsertFulfillmentCredentialsResponse()
    }

    /**
     * **DATA SEEDING ONLY - DO NOT USE FOR PRODUCTION FEATURES**
     *
     * Creates or updates fulfillment product-vendor matches in staging/prerelease environments.
     * This method is ONLY for the data-seeder service to populate test data and must NOT be used
     * for any production features.
     */
    @Post("/api/v3/shipping/admin/fulfillment/vendor_matches")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @DataSeederAccess
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun seedProductVendorMatches(
        @RequestBody request: SeedFulfillmentProductVendorMatchesRequest,
    ): SeedFulfillmentProductVendorMatchesResponse {
        requireRequest(env.isStagingOrPrerelease) {
            "This endpoint is only available in prerelease or staging environments"
        }
        requireRequest(request.productMatches.isNotEmpty()) { "productMatches must not be empty" }

        for (productMatch in request.productMatches) {
            validateProductMatch(productMatch)
        }

        dataSeederFulfillmentService.seedProductVendorMatches(request.productMatches)

        return SeedFulfillmentProductVendorMatchesResponse()
    }

    private fun validateProductMatch(productMatch: SeedProductVendorMatch) {
        val productTokenStr = requireRequestNotNull(productMatch.productToken) { "productToken is required" }
        requireRequest(productTokenStr.isValidTokenOf(PRODUCT)) { "productToken must be a valid product token" }
        requireRequestNotNull(productMatch.vendorId) { "vendorId is required" }
        val fulfillmentVendor =
            requireRequestNotNull(productMatch.fulfillmentVendor) { "fulfillmentVendor is required" }
        requireRequest(
            fulfillmentVendor != FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
        ) { "fulfillmentVendor must not be UNKNOWN" }

        for (optionMatch in productMatch.productOptionMatches) {
            val optionTokenStr =
                requireRequestNotNull(optionMatch.productOptionToken) { "productOptionToken is required" }
            requireRequest(
                optionTokenStr.isValidTokenOf(PRODUCT_OPTION),
            ) { "productOptionToken must be a valid product option token" }
            requireRequestNotNull(optionMatch.vendorProductId) { "vendorProductId is required" }
            requireRequestNotNull(optionMatch.vendorInventoryId) { "vendorInventoryId is required" }
        }
    }
}
