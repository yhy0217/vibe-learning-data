package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.flare.proto.client.FlarePollResult
import com.faire.flare.proto.shared.FlareAppIdentifier
import com.faire.flare.proto.shared.FlareAppIdentifier.PRODUCT_DESCRIPTION_GENERATION
import com.faire.flare.proto.shared.FlareAppIdentifier.PRODUCT_DESCRIPTION_RELOCALIZATION
import com.faire.flare.s2s.FakeFlareS2SServiceClient

private const val DEFAULT_HIGH_CONFIDENCE_SCORE = 0.95

fun FakeFlareS2SServiceClient.stubResponseText(text: String) {
    stubDefaultResponseText(text)
}

fun FakeFlareS2SServiceClient.stubGenerationSuccess(
    productToken: Token<PRODUCT>,
    generatedDescription: String,
    detectedLanguages: Map<String, Double> = mapOf("en" to DEFAULT_HIGH_CONFIDENCE_SCORE),
) {
    val detectedLanguagesJson = detectedLanguages.entries.joinToString(
        prefix = "{",
        postfix = "}",
    ) { (language, confidence) -> "\"$language\": $confidence" }
    stubSuccess(
        identifier = PRODUCT_DESCRIPTION_GENERATION,
        productToken = productToken,
        responseJson = """
            {
              "detected_languages": $detectedLanguagesJson,
              "generated_description": "$generatedDescription"
            }
        """.trimIndent(),
    )
}

fun FakeFlareS2SServiceClient.stubRelocalizationSuccess(
    productToken: Token<PRODUCT>,
    localizedDescription: String,
) {
    stubSuccess(
        identifier = PRODUCT_DESCRIPTION_RELOCALIZATION,
        productToken = productToken,
        responseJson = """
            {
              "localized_description": "$localizedDescription"
            }
        """.trimIndent(),
    )
}

fun FakeFlareS2SServiceClient.stubGenerationError(productToken: Token<PRODUCT>) {
    stubError(PRODUCT_DESCRIPTION_GENERATION, productToken)
}

fun FakeFlareS2SServiceClient.stubRelocalizationError(productToken: Token<PRODUCT>) {
    stubError(PRODUCT_DESCRIPTION_RELOCALIZATION, productToken)
}

private fun FakeFlareS2SServiceClient.stubSuccess(
    identifier: FlareAppIdentifier,
    productToken: Token<PRODUCT>,
    responseJson: String,
) {
    stubSingleResult(
        identifier,
        """
        {
          "product_token": "${productToken.id}",
          "success": true,
          "response": $responseJson
        }
        """.trimIndent(),
    )
}

private fun FakeFlareS2SServiceClient.stubError(identifier: FlareAppIdentifier, productToken: Token<PRODUCT>) {
    stubSingleResult(
        identifier,
        """
        {
          "product_token": "${productToken.id}",
          "success": false,
          "error": "GenerationFailed",
          "detail": "stubbed failure",
          "raw": "raw text"
        }
        """.trimIndent(),
    )
}

private fun FakeFlareS2SServiceClient.stubSingleResult(identifier: FlareAppIdentifier, resultJson: String) {
    stubPollResult(
        identifier = identifier,
        result = FlarePollResult(
            output = FakeFlareS2SServiceClient.textToOutput("""{ "results": [$resultJson] }"""),
        ),
    )
}
