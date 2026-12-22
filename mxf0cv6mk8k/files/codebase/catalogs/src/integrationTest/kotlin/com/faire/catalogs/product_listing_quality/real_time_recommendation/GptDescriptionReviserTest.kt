package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.GptDescriptionReviser
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class GptDescriptionReviserTest {
    private val gptClientFactory = TestDescriptionRecommendationGptClientFactory()
    private val gptDescriptionReviser = GptDescriptionReviser(
        descriptionRecommendationGptClient = gptClientFactory.gptClient,
        gson = GsonBuilder()
            .setFieldNamingPolicy(LOWER_CASE_WITH_UNDERSCORES)
            .create(),
    )

    @Test
    fun `we can parse the response from GPT`() {
        gptClientFactory.portkeyClient.nextLegacyChatContent = EXAMPLE_OUTPUT
        val revisedDescription = gptDescriptionReviser.reviseDescription(
            systemPrompt = "system_prompt",
            assistantPrompt = "assistant_prompt",
            userPrompt = "user_prompt",
        )
        assertThat(revisedDescription).isEqualTo(EXAMPLE_DESCRIPTION)
    }

    @Test
    fun `we can parse a GPT response with unescaped quotes in the description`() {
        gptClientFactory.portkeyClient.nextLegacyChatContent = MALFORMED_OUTPUT
        val revisedDescription = gptDescriptionReviser.reviseDescription(
            systemPrompt = "system_prompt",
            assistantPrompt = "assistant_prompt",
            userPrompt = "user_prompt",
        )
        assertThat(revisedDescription).isEqualTo(MALFORMED_DESCRIPTION)
    }
}

private const val EXAMPLE_DESCRIPTION = "Experience the perfect blend of style and comfort with the Domino Bucket Hat"
private const val EXAMPLE_OUTPUT = """
{
  "hallucination_removed": "Yes",
  "hallucination_words": "sporty twist, trendy, distinctive",
  "missing_options_identified": "No",
  "missing_options": "",
  "regenerated_ai_recommended_content": "$EXAMPLE_DESCRIPTION"
}
"""

// GPT sometimes returns JSON with unescaped " characters inside string values (e.g., 35.5" for inches).
// This raw string intentionally contains such unescaped quotes to test the fallback extraction path.
private const val MALFORMED_DESCRIPTION = """This 35.5" x 35.5", 1 oz kimono is made from 100% polyester."""
private const val MALFORMED_OUTPUT = """
{
  "hallucination_removed": "Yes",
  "hallucination_words": "bohemian, everyday, special occasion, sophistication",
  "missing_options_identified": "No",
  "missing_options": "",
  "regenerated_ai_recommended_content": "This 35.5" x 35.5", 1 oz kimono is made from 100% polyester."
}
"""
