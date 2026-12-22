package com.faire.catalogs.admin_restock.endpoint

import com.faire.api.ApiException
import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.common.toValidatedToken
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.admin_restock.service.AdminRestockSubscriptionService
import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.catalogs.admin_restock.SubscribeAdminRestockNotificationRequest
import com.faire.proto.catalogs.admin_restock.SubscribeAdminRestockNotificationResponse
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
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

private const val FEATURE_DISABLED_MESSAGE = "Admin restock notifications are disabled"
private const val EXACTLY_ONE_TOKEN_MESSAGE = "Provide exactly one of a product token or a product option token"

@Singleton
@TagProductArea(ProductArea.UPMARKET_PLUS)
@OpenForTesting
internal class SubscribeAdminRestockNotificationAction @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val adminRestockSubscriptionService: AdminRestockSubscriptionService,
) : WebAction {
    @Post("/api/catalogs/admin/restock-notifications/subscriptions")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.DEFAULT_EMPLOYEE])
    @EnableInputValidation
    @LogRequest
    fun subscribe(
        @RequestBody request: SubscribeAdminRestockNotificationRequest,
    ): SubscribeAdminRestockNotificationResponse {
        if (!settings.get(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202)) {
            throw ApiException.forbidden(FEATURE_DISABLED_MESSAGE)
        }
        val adminUserToken = sessionDataProvider.getOrThrow().userToken ?: throw ApiException.unauthorized()
        val retailerToken = request.retailerToken.toValidatedRequiredToken<RETAILER>()
        val productOptionTokenId = request.productOptionToken?.takeIf { it.isNotBlank() }
        val productTokenId = request.productToken?.takeIf { it.isNotBlank() }
        val subscribedOptionToken = when {
            productOptionTokenId != null && productTokenId == null -> {
                val productOptionToken = productOptionTokenId.toValidatedToken<PRODUCT_OPTION>()
                adminRestockSubscriptionService.subscribe(
                    adminUserToken = adminUserToken,
                    retailerToken = retailerToken,
                    productOptionToken = productOptionToken,
                )
                productOptionToken
            }
            productTokenId != null && productOptionTokenId == null -> {
                adminRestockSubscriptionService.subscribeToOnlyOption(
                    adminUserToken = adminUserToken,
                    retailerToken = retailerToken,
                    productToken = productTokenId.toValidatedToken<PRODUCT>(),
                )
            }
            else -> throw ApiException.badRequest(EXACTLY_ONE_TOKEN_MESSAGE)
        }
        return SubscribeAdminRestockNotificationResponse(productOptionToken = subscribedOptionToken.id)
    }
}
