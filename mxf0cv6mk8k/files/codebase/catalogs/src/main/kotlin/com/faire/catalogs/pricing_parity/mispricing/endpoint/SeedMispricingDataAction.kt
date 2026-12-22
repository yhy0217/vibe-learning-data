package com.faire.catalogs.pricing_parity.mispricing.endpoint
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueSourceMappings
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueStatusMappings
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingSeedDistribution
import com.faire.catalogs.pricing_parity.mispricing.service.SeedMispricingDataService
import com.faire.catalogs.pricing_parity.mispricing.service.toDbIssueType
import com.faire.common.TokenType.BRAND
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
import com.faire.proto.data.product.pricing.SeedMispricingDataRequest
import com.faire.proto.data.product.pricing.SeedMispricingDataResponse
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

private const val DEPRECATED_MESSAGE = "seed_mispricing_data_deprecated"

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Deprecated("Use SeedMsrpViolationsAction (POST /api/catalogs/internal/seed-msrp-violations) instead.")
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
@OpenForTesting
internal class SeedMispricingDataAction(
    private val env: Env,
    private val seedMispricingDataService: SeedMispricingDataService,
    private val sessionDataProvider: SessionDataProvider,
    private val slowLogger: SlowLogger,
) : WebAction {
    @Inject
    constructor(
        env: Env,
        seedMispricingDataService: SeedMispricingDataService,
        sessionDataProvider: SessionDataProvider,
    ) : this(
        env = env,
        seedMispricingDataService = seedMispricingDataService,
        sessionDataProvider = sessionDataProvider,
        slowLogger = SlowLogger(logger),
    )

    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_PRODUCTS])
    @Post("/api/catalogs/internal/seed-mispricing-data")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @LogRequest
    @EnableInputValidation
    fun seedMispricingData(
        @RequestBody request: SeedMispricingDataRequest,
    ): SeedMispricingDataResponse {
        slowLogger.warn(
            key = DEPRECATED_MESSAGE,
            messageSupplier = { DEPRECATED_MESSAGE },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    "callerUserToken" to sessionDataProvider.get()?.userToken?.id.orEmpty(),
                    "brandToken" to request.brandToken.orEmpty(),
                )
            },
        )
        if (!env.isStagingOnly) {
            throw notFound()
        }

        val brandTokenString = request.brandToken?.takeIf { it.isNotBlank() }
            ?: throw badRequest("brand_token is required")
        val brandToken = brandTokenString.toToken<BRAND>()
        val status = resolveSeedStatus(request.seedStatus)
        val count = resolveSeedCount(request.count)
        val egregiousCount = resolveEgregiousCount(
            egregiousCount = request.egregiousCount,
            count = count,
        )
        val skipOptionsWithExistingIssues = request.skipOptionsWithExistingIssues ?: true
        val existingIssueStatusCriteria = if (skipOptionsWithExistingIssues) {
            MispricingIssueStatusMappings.toProductUniverseProductOptionPriceStatuses(
                request.existingIssueStatusCriteria,
            )
        } else {
            setOf()
        }
        return seedMispricingDataService.buildSeedPreview(
            brandToken = brandToken,
            status = status,
            count = count,
            egregiousCount = egregiousCount,
            readyForActionsAt = request.readyForActionsAt?.toDateTime(),
            issueType = (request.issueType ?: IssueType.ISSUE_TYPE_UNKNOWN).toDbIssueType(),
            skipOptionsWithExistingIssues = skipOptionsWithExistingIssues,
            existingIssueStatusCriteria = existingIssueStatusCriteria,
            source = MispricingIssueSourceMappings.toProductUniverseProductOptionPriceSource(request.source),
        )
    }

    private fun resolveSeedStatus(
        proto: MispricingIssueStatus?,
    ): ProductUniverseProductOptionPriceStatus =
        MispricingIssueStatusMappings.toProductUniverseProductOptionPriceStatus(proto)

    private fun resolveSeedCount(count: Int?): Int {
        if (count == null) return MispricingSeedDistribution.MAX_OPTIONS
        if (count <= 0) {
            throw badRequest("count must be greater than 0")
        }

        return count
    }

    private fun resolveEgregiousCount(egregiousCount: Int?, count: Int): Int {
        if (egregiousCount == null) return 0
        if (egregiousCount < 0) {
            throw badRequest("egregious_count must be greater than or equal to 0")
        }
        if (egregiousCount > count) {
            throw badRequest("egregious_count must be less than or equal to count")
        }

        return egregiousCount
    }
}
