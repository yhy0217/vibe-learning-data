package com.faire.catalogs.pricing_parity.mispricing.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.jobqueue.MqJob

data class RejectProductUniverseProductOptionPricesJob(
    val brandToken: Token<BRAND>,
    val productUniverseProductOptionPriceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    // The fields below link the issues in this chunk to a single feedback row created up front by the reject service
    // (one feedback row per reject request, shared across all chunks). They are nullable with defaults so that jobs
    // serialized before this change still deserialize during a rolling deploy. feedbackProductUrlByToken holds the
    // per-issue product URL for the issues in this chunk that had one in the request.
    val mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>? = null,
    val feedbackProductUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>? = null,
    // Tokens sampled by the reject service for agent review as part of an egregious-price appeal.
    val selectedForReviewTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>? = null,
) : MqJob
