package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssuesStatsService
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class GetMispricingIssuesStatsWebAction @Inject constructor(
    private val mispricingIssuesStatsService: MispricingIssuesStatsService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Get("/api/catalogs/products/price-issues/stats")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    fun getMispricingIssuesStats(
        @QueryParam("country") country: ISO3166Alpha3?,
        @QueryParam("countryGroup") countryGroup: CountryGroup?,
        @QueryParam("issueType") issueType: IssueType = IssueType.OVERPRICED,
        @QueryParam("isFoodAndBeverage") isFoodAndBeverage: Boolean?,
    ): GetMispricingIssuesStatsResponse {
        val brandToken = sessionDataProvider.getOrThrow().brandOrEditAsBrandToken ?: throw forbidden()
        requireRequest((country == null) != (countryGroup == null)) {
            "Exactly one of country or countryGroup is required."
        }

        return mispricingIssuesStatsService.getMispricingIssuesStats(
            GetMispricingIssuesStatsRequest(
                brandToken = brandToken.id,
                issueType = issueType,
                geoConstraint = GeoConstraint(country = country, countryGroup = countryGroup),
                isFoodAndBeverage = isFoodAndBeverage,
            ),
        )
    }
}
