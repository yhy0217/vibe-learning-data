package com.faire.catalogs.pricing_parity
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SubmitMispricingFeedbackAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackResponse

internal fun BrandUserTester.submitMispricingFeedback(
    request: SubmitMispricingFeedbackRequest,
): SubmitMispricingFeedbackResponse {
    return action<SubmitMispricingFeedbackAction>().submitMispricingFeedback(request)
}
