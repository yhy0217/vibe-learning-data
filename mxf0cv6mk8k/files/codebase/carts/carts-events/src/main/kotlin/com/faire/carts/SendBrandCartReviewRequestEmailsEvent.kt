package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_REVIEW_EVENT
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

@EventStreamName("send-brand-cart-review-request-emails")
@TagProductArea(ProductArea.CART_COLLABORATION)
/**
 * This event is created to send brand cart review request emails.
 */
data class SendBrandCartReviewRequestEmailsEvent(
    val retailerToken: Token<RETAILER>,
    val brandCartToken: Token<BRAND_CART>,
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
    val reviewEventToken: Token<BRAND_CART_REVIEW_EVENT>,
    val requesterFirstName: String,
    val collaboratorTokensToNotify: Set<Token<USER>>,
    val requestedReviewerTokens: Set<Token<USER>>,
    val brandCartEmailData: List<BrandCartCollaboratorEmailData>,
) : Event {
    override fun shardingKey(): String = reviewEventToken.id
}

// TODO(sumit): this class is not used anywhere so delete it.
/**
 * This is the data that is sent to the email service to send emails to the collaborators.
 */
data class BrandCartCollaboratorEmailData(
    val collaboratorUserToken: Token<USER>,
    val collaboratorFirstName: String,
    val createdAt: DateTime,
)
