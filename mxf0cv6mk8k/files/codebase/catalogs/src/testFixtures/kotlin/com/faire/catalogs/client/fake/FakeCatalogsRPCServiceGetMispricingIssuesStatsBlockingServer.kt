package com.faire.catalogs.client.fake

import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceGetMispricingIssuesStatsBlockingServer
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import javax.annotation.concurrent.ThreadSafe

/**
 * Fake implementation of [CatalogsRPCServiceGetMispricingIssuesStatsBlockingServer] for use in
 * component and integration tests outside of catalogs.
 *
 * By default, returns zero counts. Tests can register per-brand stats via [setStats], optionally
 * scoped to an issue type; a request whose issue-type filter does not match the registered type
 * gets zero counts, mirroring the real filtered stats.
 */
@ThreadSafe
@Singleton
class FakeCatalogsRPCServiceGetMispricingIssuesStatsBlockingServer @Inject internal constructor(
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : CatalogsRPCServiceGetMispricingIssuesStatsBlockingServer {
    private val statsByBrand: MutableMap<Token<BRAND>, MispricingIssuesStats> = mutableMapOf()

    @Synchronized
    fun setStats(
        brandToken: Token<BRAND>,
        pendingIssuesCount: Long,
        reviewRequiredIssuesCount: Long,
        appealUnderReviewIssuesCount: Long = 0L,
        egregiousIssuesCount: Long = 0L,
        egregiousProductCount: Long = 0L,
        egregiousResolutionDueAt: Long? = null,
        allEgregiousIssuesPastDeadline: Boolean = false,
        egregiousPostDeadlineNudgeActive: Boolean? = null,
        issueType: IssueType? = null,
    ) {
        statsByBrand[brandToken] = MispricingIssuesStats(
            pendingIssuesCount = pendingIssuesCount,
            reviewRequiredIssuesCount = reviewRequiredIssuesCount,
            appealUnderReviewIssuesCount = appealUnderReviewIssuesCount,
            egregiousIssuesCount = egregiousIssuesCount,
            egregiousProductCount = egregiousProductCount,
            egregiousResolutionDueAt = egregiousResolutionDueAt,
            allEgregiousIssuesPastDeadline = allEgregiousIssuesPastDeadline,
            egregiousPostDeadlineNudgeActive = egregiousPostDeadlineNudgeActive,
            issueType = issueType,
        )
    }

    @Synchronized
    override fun GetMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
    ): GetMispricingIssuesStatsResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            CatalogsRPCServiceClient::GetMispricingIssuesStats,
            request,
        )

        val brandToken = request.brandToken?.toToken<BRAND>()
            ?: throw IllegalArgumentException("brandToken is required")

        val stats = statsByBrand[brandToken]
            ?.takeIf { it.issueType == null || request.issueType == null || request.issueType == it.issueType }
            ?: MispricingIssuesStats(
                pendingIssuesCount = 0L,
                reviewRequiredIssuesCount = 0L,
                appealUnderReviewIssuesCount = 0L,
                egregiousIssuesCount = 0L,
                egregiousProductCount = 0L,
                egregiousResolutionDueAt = null,
                allEgregiousIssuesPastDeadline = false,
            )
        return GetMispricingIssuesStatsResponse(
            pendingIssuesCount = stats.pendingIssuesCount,
            reviewRequiredIssuesCount = stats.reviewRequiredIssuesCount,
            appealUnderReviewIssuesCount = stats.appealUnderReviewIssuesCount,
            egregiousIssuesCount = stats.egregiousIssuesCount,
            egregiousProductCount = stats.egregiousProductCount,
            egregiousResolutionDueAt = stats.egregiousResolutionDueAt,
            allEgregiousIssuesPastDeadline = stats.allEgregiousIssuesPastDeadline,
            egregiousPostDeadlineNudgeActive = stats.egregiousPostDeadlineNudgeActive,
        )
    }

    private data class MispricingIssuesStats(
        val pendingIssuesCount: Long,
        val reviewRequiredIssuesCount: Long,
        val appealUnderReviewIssuesCount: Long,
        val egregiousIssuesCount: Long,
        val egregiousProductCount: Long,
        val egregiousResolutionDueAt: Long?,
        val allEgregiousIssuesPastDeadline: Boolean,
        val egregiousPostDeadlineNudgeActive: Boolean? = null,
        val issueType: IssueType? = null,
    )
}
