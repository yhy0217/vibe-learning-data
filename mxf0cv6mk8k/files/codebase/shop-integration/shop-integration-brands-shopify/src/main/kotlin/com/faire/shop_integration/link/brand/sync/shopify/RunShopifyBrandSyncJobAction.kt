package com.faire.shop_integration.link.brand.sync.shopify

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.RunSyncRequest
import com.faire.shop_integration.RunSyncResponse
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryByLocationDeleterJob
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerConfig
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullerJob
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerConfig
import com.faire.shop_integration.syncpos.shopify.location.ShopifyLocationPullerJob
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerConfig
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullerJob
import com.faire.shop_integration.syncpos.shopify.product.JobSource
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductDeleterJob
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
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
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class RunShopifyBrandSyncJobAction @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : WebAction {

    @Post("$BRAND_ADMIN_URL_ROOT/shopify/run")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.RETAILERS_POS_DEBUGGING])
    @LogRequest
    fun runSync(
        @RequestBody request: RunSyncRequest,
    ): RunSyncResponse {
        val brandToken = request.token ?: throw BadRequestException("token is required")
        val (brandLinkToken, posLinkToken) = transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken.toToken())
            brandLink?.token to brandLink?.pos_link?.token
        }
        if (brandLinkToken == null) {
            throw BadRequestException("invalid Brand Token")
        }
        if (posLinkToken == null) {
            throw BadRequestException("No linked integration for this brand")
        }

        val syncJobName = request.syncJobName ?: throw BadRequestException("syncJobName is required")
        val syncAll = request.syncAll ?: false

        val job = when (syncJobName) {
            // brand_link
            ShopifyBrandOrderPusherConfig.uniqueIdentifierName -> ShopifyBrandOrderPusherJob(
                identifierToken = brandLinkToken,
                syncAll = syncAll,
            )
            // Product
            ShopifyProductPullerConfig.uniqueIdentifierName -> ShopifyProductPullerJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
                source = JobSource.ADMIN,
            )
            ShopifyProductDeleterConfig.uniqueIdentifierName -> ShopifyProductDeleterJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
            )
            // Order
            ShopifyOrderPullerConfig.uniqueIdentifierName -> ShopifyOrderPullerJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
            )
            // Inventory/Location
            ShopifyLocationPullerConfig.uniqueIdentifierName -> ShopifyLocationPullerJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
            )
            ShopifyInventoryByLocationDeleterConfig.uniqueIdentifierName -> ShopifyInventoryByLocationDeleterJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
            )
            ShopifyInventoryLevelPullerConfig.uniqueIdentifierName -> ShopifyInventoryLevelPullerJob(
                identifierToken = posLinkToken,
                syncAll = syncAll,
            )
            else -> throw BadRequestException("Unknown syncJobName: $syncJobName")
        }

        jobPublisher.publish(job)

        return RunSyncResponse(success = true)
    }
}
