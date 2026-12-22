package com.faire.catalogs.pricing_parity
import com.faire.catalogs.pricing_parity.mispricing.endpoint.AppealAllMispricingIssuesAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.GetMispricingIssuesStatsWebAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.ListMispricingIssuesAction
import com.faire.catalogs.pricing_parity.mispricing.endpoint.RejectMispricingIssueAction
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesRequest
import com.faire.proto.data.product.pricing.AppealAllMispricingIssuesResponse
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.EgregiousFilter
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.ListMispricingIssuesResponse
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
import com.faire.proto.data.product.pricing.RejectMispricingIssueRequest
import com.faire.proto.data.product.pricing.RejectMispricingIssueResponse
import com.faire.proto.iso3166.ISO3166Alpha3

fun BrandUserTester.listMispricingIssues(
    pageNumber: Int? = null,
    pageSize: Int? = null,
    statuses: List<MispricingIssueStatus> = listOf(),
    egregiousFilter: EgregiousFilter? = null,
    issueType: IssueType = IssueType.OVERPRICED,
    country: ISO3166Alpha3? = null,
    countryGroup: CountryGroup? = null,
): ListMispricingIssuesResponse {
    return action<ListMispricingIssuesAction>().listMispricingIssues(
        pageNumber = pageNumber,
        pageSize = pageSize,
        statuses = statuses,
        egregiousFilter = egregiousFilter,
        issueType = issueType,
        country = country,
        countryGroup = countryGroup,
    )
}

fun BrandUserTester.getMispricingIssuesStats(
    country: ISO3166Alpha3? = null,
    countryGroup: CountryGroup? = null,
    issueType: IssueType = IssueType.OVERPRICED,
    isFoodAndBeverage: Boolean? = null,
): GetMispricingIssuesStatsResponse {
    return action<GetMispricingIssuesStatsWebAction>().getMispricingIssuesStats(
        country = country,
        countryGroup = countryGroup,
        issueType = issueType,
        isFoodAndBeverage = isFoodAndBeverage,
    )
}

fun BrandUserTester.rejectMispricingIssues(
    request: RejectMispricingIssueRequest,
): RejectMispricingIssueResponse {
    return action<RejectMispricingIssueAction>().rejectMispricingIssue(request)
}

fun BrandUserTester.appealAllMispricingIssues(
    request: AppealAllMispricingIssuesRequest,
): AppealAllMispricingIssuesResponse {
    return action<AppealAllMispricingIssuesAction>().appealAllMispricingIssues(request)
}
