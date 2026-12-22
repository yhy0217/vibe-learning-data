package com.faire.shop_integration.faire.brand.sync

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.RunSyncRequest
import com.faire.shop_integration.RunSyncResponse
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class RunFaireBrandSyncJobAction @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : WebAction {

    @Post("$BRAND_ADMIN_URL_ROOT/faire/run")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    @EndpointPriority(Priority.EXTRA_LOW)
    @LogRequest
    fun runSync(
        @RequestBody request: RunSyncRequest,
    ): RunSyncResponse {
        val faireBrandToken = requireRequestNotNull(request.token?.toToken<BRAND>()) { "token is required" }
        transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByBrandToken(session, faireBrandToken)
        } ?: throw BadRequestException("Not an actively integrated brand")

        val syncJobName = request.syncJobName ?: throw BadRequestException("syncJobName is required")
        val syncAll = request.syncAll ?: false

        val job =
            when (syncJobName) {
                FaireBrandOrderPullerConfig.uniqueIdentifierName -> FaireBrandOrderPullerJob(
                    identifierToken = faireBrandToken,
                    syncAll = syncAll,
                )
                FaireBrandInventoryPusherConfig.uniqueIdentifierName -> FaireBrandInventoryPusherJob(
                    identifierToken = faireBrandToken,
                    syncAll = syncAll,
                )
                FaireBrandFulfillmentPusherConfig.uniqueIdentifierName -> FaireBrandFulfillmentPusherJob(
                    identifierToken = faireBrandToken,
                    syncAll = syncAll,
                )
                else -> throw BadRequestException("Unknown syncJobName: $syncJobName")
            }

        jobPublisher.publish(job)

        return RunSyncResponse(success = true)
    }
}
