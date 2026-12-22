package com.faire.pdp.margin_flag

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.events.EventRecorder
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.data.RecordClientEventRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GOOD_MARGIN_FLAG_ELIGIBLE_EVENT_KEY = "product_page-margin_flag_eligible-action_category_other"

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

/**
 * Records a server-side PETE event each time an option qualifies for the good margin flag, in both arms of
 * GOOD_MARGIN_FLAG_XP_261130, at the point its assignment is recorded. It is the record of the margin and median a
 * retailer was evaluated against, since control never receives the flag, and its count per market is the flagged-share
 * numerator for monitoring. Parameters, in order: product token, option token, pricing market, option margin pct,
 * category median margin pct, margin gap pts, peer level, English peer category name, and whether the flag was
 * returned. A failure is logged and never affects the response.
 *
 * The last parameter is the value Settings served, not the retailer's experiment bucket: an unassigned retailer, or
 * one recorded as a prospective treatment during pretest, also gets false. Readouts take the bucket from the
 * GOOD_MARGIN_FLAG_XP_261130 assignment records, joined on retailer and time, and use this event only for the margin
 * values and the per-market count.
 */
@Singleton
internal class GoodMarginFlagQualifiedRecorder @Inject constructor(
    private val eventRecorder: EventRecorder,
) {
    fun record(
        sessionData: SessionData,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        market: GoodMarginFlagMarket,
        flag: PdpMarginFlag,
        flagReturned: Boolean,
    ) {
        try {
            eventRecorder.recordPeteEvent(
                sessionData = sessionData,
                request = RecordClientEventRequest(
                    eventKey = GOOD_MARGIN_FLAG_ELIGIBLE_EVENT_KEY,
                    parameterTokens = listOf(
                        productToken.id,
                        optionToken.id,
                        market.name,
                        flag.optionMarginPct?.toString().orEmpty(),
                        flag.categoryMedianMarginPct?.toString().orEmpty(),
                        flag.marginGapPts?.toString().orEmpty(),
                        flag.peerLevel?.name.orEmpty(),
                        flag.categoryName.orEmpty(),
                        flagReturned.toString(),
                    ),
                ),
                clientInitiated = false,
            )
        } catch (e: Exception) {
            logger.warn(e, "Could not record the good margin flag qualified event")
        }
    }
}
