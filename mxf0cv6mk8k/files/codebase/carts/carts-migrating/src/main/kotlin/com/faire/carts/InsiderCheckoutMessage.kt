package com.faire.carts

import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProtoInsiderCheckoutMessage

/**
 * Wraps the checkout Insider [InformationMessage] with which branch of the ladder in
 * `InsiderInformationService.buildCheckoutInformationMessage` produced it. The wire type
 * (`InformationMessage.Type`) is not granular enough to distinguish these on its own — several
 * kinds share `Type.INSIDER_UPSELL`. [kind] is stripped before the message is serialized to the
 * client; it exists only for backend-side arbitration against other checkout upsells.
 */
data class InsiderCheckoutMessage(
    val message: InformationMessage,
    val kind: InsiderMessageKind,
)

enum class InsiderMessageKind {
    /** Insider shipping is already selected; informational, not an upsell. Never contested. */
    SHIPPING_METHOD_SELECTED,

    /** One-time "you just saved $X" message shown right after enrolling via the modal. Never contested. */
    ENROLLMENT_SUCCESS,

    /** Insider free shipping already applied on this order. Not an upsell — a benefit confirmation. */
    FREE_SHIPPING_APPLIED,

    /** ELIGIBLE retailer with an active INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS offer. */
    WAIVED_THRESHOLD_OFFER,

    /** Ongoing enrollment nudge rendered as a checkbox instead of a banner. */
    ENROLLMENT_CHECKBOX,

    /** Never contested — checkout is already in a recovery/unpaid flow. */
    RECOVER_FROM_UNPAID,
    UNPAID_NOTICE,

    /** Universal upsell banner for ELIGIBLE/PAUSED/CHURNED retailers. */
    ENROLLMENT_UPSELL,

    /** Under the free-shipping threshold, for either ACTIVE or non-ACTIVE retailers. */
    UNDER_THRESHOLD,
}

fun InsiderCheckoutMessage.toProto(): ProtoInsiderCheckoutMessage {
    return ProtoInsiderCheckoutMessage(
        message = message,
        kind = ProtoInsiderCheckoutMessage.Kind.valueOf(kind.name),
    )
}

fun ProtoInsiderCheckoutMessage.toDomain(): InsiderCheckoutMessage {
    val message = requireNotNull(message) { "Insider checkout message has no message" }
    val kind = requireNotNull(kind?.takeUnless { it == ProtoInsiderCheckoutMessage.Kind.KIND_UNKNOWN }) {
        "Insider checkout message has no kind"
    }
    return InsiderCheckoutMessage(message = message, kind = InsiderMessageKind.valueOf(kind.name))
}
