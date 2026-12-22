package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/**
 * Job to dismiss any active back-in-stock hub notifications for a product once it goes out of
 * stock again (i.e. the product or one of its options transitions from FOR_SALE to SALES_PAUSED).
 *
 * [productOptionToken] is null when the transition was detected at the product level (meaning
 * every option is now unsellable, so any active notification for the product should be
 * dismissed); when non-null, only a notification recorded against that specific option should be
 * dismissed, since a different option on the same product may still be for sale.
 */
internal data class DismissBackInStockNotificationJob(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>? = null,
) : MqJob
