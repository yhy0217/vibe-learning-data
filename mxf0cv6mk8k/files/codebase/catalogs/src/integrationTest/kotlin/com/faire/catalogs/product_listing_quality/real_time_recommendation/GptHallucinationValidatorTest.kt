package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.GptHallucinationValidator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerHallucinationValidationPromptGenerator.HallucinationPrompts
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.text.ParseException

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class GptHallucinationValidatorTest {
    private val gptClientFactory = TestDescriptionRecommendationGptClientFactory()
    private val gptHallucinationValidator = GptHallucinationValidator(gptClientFactory.gptClient)

    @BeforeEach
    fun setup() {
        gptClientFactory.reset()
        gptClientFactory.portkeyClient.nextLegacyChatContentGenerator = { messages ->
            val userPrompt = messages.getOrNull(1)?.content ?: ""
            answerForPrompt(userPrompt)
        }
    }

    @Test
    fun `a single keyword that is a not valid hallucination`() {
        val keywords = gptHallucinationValidator.validateHallucinations(
            listOf(
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return yes",
                    keyword = "keyword",
                ),
            ),
        )
        assertThat(keywords).isEmpty()
    }

    @Test
    fun `a single keyword that is a valid hallucination`() {
        val keywords = gptHallucinationValidator.validateHallucinations(
            listOf(
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return no",
                    keyword = "keyword",
                ),
            ),
        )
        assertThat(keywords).containsExactly("keyword")
    }

    @Test
    fun `multiple keywords, some of which are valid hallucination`() {
        val keywords = gptHallucinationValidator.validateHallucinations(
            listOf(
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return no",
                    keyword = "hallucination_1",
                ),
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return yes",
                    keyword = "supported_1",
                ),
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return no",
                    keyword = "hallucination_2",
                ),
                HallucinationPrompts(
                    systemPrompt = "Does the product info support the keyword?",
                    userPrompt = "return yes",
                    keyword = "supported_2",
                ),
            ),
        )
        assertThat(keywords).containsExactlyInAnyOrder("hallucination_1", "hallucination_2")
    }

    @Test
    fun `throws on unexpected GPT response`() {
        assertThatThrownBy {
            gptHallucinationValidator.validateHallucinations(
                listOf(
                    HallucinationPrompts(
                        systemPrompt = "Does the product info support the keyword?",
                        userPrompt = "return maybe",
                        keyword = "keyword",
                    ),
                ),
            )
        }.isInstanceOf(ParseException::class.java)
    }

    private fun answerForPrompt(userPrompt: String): String {
        return when (userPrompt) {
            "return yes" -> "Yes."
            "return no" -> "No."
            else -> "Maybe."
        }
    }
}
