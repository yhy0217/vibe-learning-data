package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.requireRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.ListMispricingIssuesService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.ListMispricingIssuesResponse
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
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
import kotlin.jvm.JvmSuppressWildcards

private const val DEFAULT_PAGE_SIZE = 20
private const val MAX_PAGE_SIZE = 50
private const val DEFAULT_PAGE_NUMBER = 1

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class ListMispricingIssuesAction @Inject constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val listMispricingIssuesService: ListMispricingIssuesService,
    private val sessionDataProvider: SessionDataProvider,
) : WebAction {

    @Get("/api/catalogs/products/price-issues")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PRODUCTS])
    fun listMispricingIssues(
        @QueryParam("page") pageNumber: Int?,
        @QueryParam("pageSize") pageSize: Int?,
        @QueryParam("status") statuses: List<@JvmSuppressWildcards MispricingIssueStatus>?,
        @QueryParam("egregiousFilter") egregiousFilter: EgregiousFilter?,
        // TODO: remove the defaulting when the frontend starts passing issueType.
        @QueryParam("issueType") issueType: IssueType = IssueType.OVERPRICED,
        @QueryParam("country") country: ISO3166Alpha3?,
        @QueryParam("countryGroup") countryGroup: CountryGroup?,
    ): ListMispricingIssuesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val brandToken = sessionData.brandOrEditAsBrandToken ?: throw forbidden()
        requireRequest(country == null || countryGroup == null) {
            "At most one of country or countryGroup may be provided."
        }

        val localeKey = sessionData.userLocaleKey
            ?: brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)

        val effectivePageNumber = if (pageNumber != null && pageNumber > 0) pageNumber else DEFAULT_PAGE_NUMBER
        val effectivePageSize =
            if (pageSize != null && pageSize > 0) pageSize.coerceAtMost(MAX_PAGE_SIZE) else DEFAULT_PAGE_SIZE

        return listMispricingIssuesService.listMispricingIssues(
            brandToken = brandToken,
            localeKey = localeKey,
            pageNumber = effectivePageNumber,
            pageSize = effectivePageSize,
            issueStatuses = statuses.orEmpty(),
            egregiousFilter = egregiousFilter,
            issueType = issueType,
            geoConstraint = if (country != null || countryGroup != null) {
                GeoConstraint(country = country, countryGroup = countryGroup)
            } else {
                null
            },
        )
    }
}
