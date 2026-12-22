package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.product.pricing.CorePricingResolutionSettings.MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON
import com.faire.proto.data.product.pricing.RequiredMispricingFeedbackField
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MispricingEgregiousRejectFeedbackValidator @Inject constructor(
    private val settings: Settings,
) {
    /**
     * Throws a bad request when [reasons] is empty, when any reason does not map to a known
     * [CatalogMispricingResolutionReason], or when any submitted reason is missing a field the
     * setting marks required.
     */
    fun validateRequiredFields(
        reasons: List<MispricingFeedbackReason>,
        textReason: String?,
        productUrlByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, String>,
    ) {
        requireRequest(reasons.isNotEmpty()) { "at least one feedback reason is required" }

        val config = settings.get(MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON)
        val requiredFieldsByReason = config.reasonRequiredFields
            .filter { it.reason != null }
            .associate { it.reason to it.requiredFields.toSet() }

        val hasTextReason = !textReason.isNullOrBlank()
        val hasProductUrl = productUrlByToken.values.any { it.isNotBlank() }

        for (reason in reasons.distinct()) {
            requireRequest(CatalogMispricingResolutionReason.from(reason) != null) {
                "unknown feedback reason: $reason"
            }
            val required = requiredFieldsByReason[reason].orEmpty()
            if (RequiredMispricingFeedbackField.TEXT_REASON in required) {
                requireRequest(hasTextReason) { "a written reason is required for the selected feedback reason" }
            }
            if (RequiredMispricingFeedbackField.PRODUCT_URL in required) {
                requireRequest(hasProductUrl) { "a product URL is required for the selected feedback reason" }
            }
        }
    }
}
