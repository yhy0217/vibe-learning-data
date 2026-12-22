package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.requireRequest
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_COMMENT
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.EDIT_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewSubmissionValidator.hasAnyOpsReviewField
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem

internal enum class MsrpReviewOpsEditType(val isDeEscalation: Boolean) {
    DE_ESCALATE_WITH_REVIEW(isDeEscalation = true),
    DE_ESCALATE_WITH_COMMENT(isDeEscalation = true),
    EDIT_REVIEW(isDeEscalation = false),
}

internal object MsrpReviewOpsEditTypeResolver {
    fun resolve(
        submittedItem: MsrpReviewItem,
        isCurrentlyEscalated: Boolean,
    ): MsrpReviewOpsEditType {
        val hasOpsReviewField = hasAnyOpsReviewField(submittedItem)
        if (isCurrentlyEscalated) {
            return if (hasOpsReviewField) DE_ESCALATE_WITH_REVIEW else DE_ESCALATE_WITH_COMMENT
        }
        requireRequest(hasOpsReviewField) {
            "MSRP review item ${submittedItem.token} cannot be edited: " +
                "a non-escalated item must include a complete review decision."
        }
        return EDIT_REVIEW
    }
}
