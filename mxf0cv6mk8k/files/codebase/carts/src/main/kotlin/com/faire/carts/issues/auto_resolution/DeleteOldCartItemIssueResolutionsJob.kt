package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM_ISSUE_RESOLUTION
import com.faire.core.jobqueue.MqJob

internal data class DeleteOldCartItemIssueResolutionsJob(
    val startAfterToken: Token<CART_ITEM_ISSUE_RESOLUTION>? = null,
) : MqJob
