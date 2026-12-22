package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueStatusMappings
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingSeedDistribution
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueValidator
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationSeedPath
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationSeedRequest
import com.faire.catalogs.pricing_parity.mispricing.service.SeedMsrpViolationsService
import com.faire.catalogs.pricing_parity.mispricing.service.toDbIssueType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.SeedMsrpViolationsRequest
import com.faire.proto.data.product.pricing.SeedMsrpViolationsResponse
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SeedMsrpViolationsAction @Inject constructor(
    private val env: Env,
    private val seedMsrpViolationsService: SeedMsrpViolationsService,
) : WebAction {

    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @Post("/api/catalogs/internal/seed-msrp-violations")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @LogRequest
    @EnableInputValidation
    fun seedMsrpViolations(
        @RequestBody request: SeedMsrpViolationsRequest,
    ): SeedMsrpViolationsResponse {
        if (!env.isStagingOnly) {
            throw notFound()
        }

        val brandToken = request.brandToken?.takeIf { it.isNotBlank() }?.toToken<BRAND>()
            ?: throw badRequest("brandToken is required")
        val path = resolvePath(request.path)
        if (request.openCycle == true && path != MsrpViolationSeedPath.BRAND_BATCH) {
            throw badRequest("openCycle applies only to the BRAND_BATCH path")
        }
        if (request.actionDeadlineOffsetMinutes != null && request.openCycle != true) {
            throw badRequest("actionDeadlineOffsetMinutes requires openCycle")
        }
        val count = request.count ?: MispricingSeedDistribution.MAX_OPTIONS
        val egregiousCount = request.egregiousCount ?: 0
        if (egregiousCount > count) {
            throw badRequest("egregiousCount must be less than or equal to count")
        }
        val status = MispricingIssueStatusMappings.toProductUniverseProductOptionPriceStatus(request.seedStatus)
        if (status !in MsrpMispricingIssueValidator.CREATION_STATUSES) {
            throw badRequest("seedStatus must be one of ${MsrpMispricingIssueValidator.CREATION_STATUSES}")
        }

        return seedMsrpViolationsService.seed(
            MsrpViolationSeedRequest(
                brandToken = brandToken,
                path = path,
                count = count,
                egregiousCount = egregiousCount,
                issueType = (request.issueType ?: IssueType.ISSUE_TYPE_UNKNOWN).toDbIssueType(),
                source = MispricingIssueSourceMappings.toProductUniverseProductOptionPriceSource(request.source),
                status = status,
                canonicalCrawlToken = request.canonicalCrawlToken?.takeIf { it.isNotBlank() },
                openCycle = request.openCycle == true,
                actionDeadlineOffsetMinutes = request.actionDeadlineOffsetMinutes,
                capturedDaysAgo = request.capturedDaysAgo ?: 0,
            ),
        )
    }

    private fun resolvePath(path: SeedMsrpViolationsRequest.Path?): MsrpViolationSeedPath = when (path) {
        SeedMsrpViolationsRequest.Path.STREAM -> MsrpViolationSeedPath.STREAM
        SeedMsrpViolationsRequest.Path.BRAND_BATCH -> MsrpViolationSeedPath.BRAND_BATCH
        null, SeedMsrpViolationsRequest.Path.PATH_UNKNOWN -> throw badRequest("path must be STREAM or BRAND_BATCH")
    }
}
