package com.faire.catalogs.client.fake

import com.faire.address.Country
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.catalogs.products.getOwningBrands
import com.faire.catalogs.products.getProductGeoRestrictions
import com.faire.catalogs.products.updateProductGeoRestriction
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceSetProductGeoRestrictionsBlockingServer
import com.faire.catalogs.proto.SetProductGeoRestrictionsRequest
import com.faire.catalogs.proto.SetProductGeoRestrictionsResponse
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Replays the replace semantics of the real action against the event fixture: incoming restrictions are
 * created or reactivated, and anything active that is not in the incoming list is deactivated rather than
 * deleted, matching the soft delete the real table uses.
 */
@Singleton
internal class FakeCatalogsRPCServiceSetProductGeoRestrictionsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceSetProductGeoRestrictionsBlockingServer {
    override fun SetProductGeoRestrictions(
        request: SetProductGeoRestrictionsRequest,
    ): SetProductGeoRestrictionsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::SetProductGeoRestrictions,
            request,
        )

        val brandToken = requireRequestNotNull(request.brandToken?.toValidatedToken<BRAND>()) {
            "brandToken"
        }
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }

        val owningBrand = serviceEventFixture.getOwningBrands(setOf(productToken))[productToken]
            ?: throw notFound(productToken)
        if (owningBrand != brandToken) {
            throw notFound(productToken)
        }

        val incoming = request.geoRestrictions.mapToSet { it.toKey() }
        val existingByKey = serviceEventFixture.getProductGeoRestrictions(productToken)
            .associateBy { RestrictionKey(it.country, it.stateOrProvince) }

        for ((key, event) in existingByKey) {
            if (event.isActive && key !in incoming) {
                serviceEventFixture.updateProductGeoRestriction(
                    productToken = productToken,
                    country = key.country,
                    stateOrProvince = key.stateOrProvince,
                ) { it.copy(isActive = false) }
            }
        }

        for (key in incoming) {
            if (key in existingByKey) {
                serviceEventFixture.updateProductGeoRestriction(
                    productToken = productToken,
                    country = key.country,
                    stateOrProvince = key.stateOrProvince,
                ) { it.copy(isActive = true) }
            } else {
                serviceEventFixture.createProductGeoRestriction(
                    productToken = productToken,
                    brandToken = brandToken,
                    country = key.country,
                    stateOrProvince = key.stateOrProvince,
                )
            }
        }

        val stored = serviceEventFixture.getProductGeoRestrictions(productToken)
            .filter { it.isActive }
            .map { GeoConstraint(country = it.country.iso3166alpha3, stateOrProvince = it.stateOrProvince) }
        return SetProductGeoRestrictionsResponse(geoRestrictions = stored)
    }

    private fun GeoConstraint.toKey(): RestrictionKey {
        val countryCode = requireRequestNotNull(country) { "country" }
        val country = requireRequestNotNull(Country.fromIsoCode(countryCode)) {
            "Invalid country code: ${countryCode.name}"
        }
        return RestrictionKey(
            country = country,
            stateOrProvince = stateOrProvince?.takeIf { it != StateOrProvince.STATE_OR_PROVINCE_UNKNOWN },
        )
    }

    private data class RestrictionKey(
        val country: Country,
        val stateOrProvince: StateOrProvince?,
    )
}
