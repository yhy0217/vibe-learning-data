package com.faire.shop_integration.shopify_sales_channel.oauth

import misk.exceptions.BadRequestException

/** Stable codes for [ShopifySalesChannelOAuthBadRequestException] (avoid coupling callers to message text). */
internal enum class ShopifySalesChannelOAuthErrorCode {
    /** OAuth `state` / CSRF validation failed (invalid, expired, or persistence error). */
    SHOPIFY_OAUTH_CSRF_VALIDATION_FAILED,
}

internal class ShopifySalesChannelOAuthBadRequestException(
    val errorCode: ShopifySalesChannelOAuthErrorCode,
    message: String,
    cause: Throwable? = null,
) : BadRequestException(message, cause)
