package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionGenerationClient
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionGenerationClient.Request
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionGenerationException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flare.s2s.FakeFlareS2SServiceClient
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class FlareProductDescriptionGenerationClientTest {
    private val flareS2SServiceClient = FakeFlareS2SServiceClient()

    private val client = FlareProductDescriptionGenerationClient(flareS2SServiceClient)

    @Test
    fun `parses success and error responses from Flare`() {
        val successProductToken = "p_success"
        val detectedLanguages = mapOf("en" to 0.98, "fr" to 0.02)
        val generatedDescription = "Cozy soy candle."

        val errorProductToken = "p_error"
        val errorName = "GenerationFailed"
        val errorDetail = "model timed out"

        val responseJson = """
            {
              "results": [
                {
                  "product_token": "$successProductToken",
                  "success": true,
                  "response": {
                    "detected_languages": { "en": 0.98, "fr": 0.02 },
                    "generated_description": "$generatedDescription"
                  }
                },
                {
                  "product_token": "$errorProductToken",
                  "success": false,
                  "error": "$errorName",
                  "detail": "$errorDetail",
                  "raw": "raw text"
                }
              ]
            }
        """.trimIndent()
        flareS2SServiceClient.stubResponseText(responseJson)

        val responses = client.generate(
            brandToken = Token.generate<BRAND>(),
            brandName = "Acme",
            brandDescription = "An artisan candle maker",
            products = listOf(buildProductEntry()),
        )

        assertThat(responses).hasSize(2)

        val success = responses[0] as FlareProductDescriptionGenerationClient.ProductResponse.Success

        assertThat(success.productToken).isEqualTo(successProductToken)
        assertThat(success).isInstanceOf(FlareProductDescriptionGenerationClient.ProductResponse.Success::class.java)
        with(success.response) {
            assertThat(this.detectedLanguages).isEqualTo(detectedLanguages)
            assertThat(this.generatedDescription).isEqualTo(generatedDescription)
        }

        val error = responses[1] as FlareProductDescriptionGenerationClient.ProductResponse.Error
        assertThat(error).isInstanceOf(FlareProductDescriptionGenerationClient.ProductResponse.Error::class.java)
        with(error) {
            assertThat(productToken).isEqualTo(errorProductToken)
            assertThat(this.error).isEqualTo(errorName)
            assertThat(detail).isEqualTo(errorDetail)
        }
    }

    @Test
    fun `throws when Flare returns no output content`() {
        flareS2SServiceClient.stubNoOutput()

        assertThatThrownBy {
            client.generate(
                brandToken = Token.generate<BRAND>(),
                brandName = "Acme",
                brandDescription = "An artisan candle maker",
                products = listOf(buildProductEntry()),
            )
        }
            .isInstanceOf(FlareProductDescriptionGenerationException::class.java)
            .hasMessageContaining("no output content")
    }

    @Test
    fun `throws when Flare returns ErrorResponse`() {
        val badRequestJson = """
            {
              "message": "Invalid request: brand_name must not be empty",
              "success": false,
              "error": "Bad Request"
            }
        """.trimIndent()
        flareS2SServiceClient.stubResponseText(badRequestJson)

        assertThatThrownBy {
            client.generate(
                brandToken = Token.generate<BRAND>(),
                brandName = "Acme",
                brandDescription = "An artisan candle maker",
                products = listOf(buildProductEntry()),
            )
        }
            .isInstanceOf(FlareProductDescriptionGenerationException::class.java)
            .hasMessageContaining("error response")
    }

    @Test
    fun `throws for unexpected JSON format`() {
        val unexpectedJson = """
            {
              "unexpected": "format"
            }
        """.trimIndent()
        flareS2SServiceClient.stubResponseText(unexpectedJson)

        assertThatThrownBy {
            client.generate(
                brandToken = Token.generate<BRAND>(),
                brandName = "Acme",
                brandDescription = "An artisan candle maker",
                products = listOf(buildProductEntry()),
            )
        }
            .isInstanceOf(FlareProductDescriptionGenerationException::class.java)
            .hasMessageContaining("Unexpected FLARE response format")
    }

    @Test
    fun `sends the category path under the field name the Flare app reads`() {
        flareS2SServiceClient.stubResponseText("""{ "results": [] }""")

        client.generate(
            brandToken = Token.generate<BRAND>(),
            brandName = "Acme",
            brandDescription = "An artisan candle maker",
            products = listOf(buildProductEntry()),
        )

        val requestJson = flareS2SServiceClient.createRequests.single().message?.parts
            ?.firstNotNullOfOrNull { it.textPart?.text }
            .orEmpty()
        assertThat(requestJson).contains("\"c1_c2_c3_category_info\"")
        assertThat(requestJson).doesNotContain("displayCategoryPath")
        assertThat(requestJson).contains("Home > Decor > Candles")
    }

    @Test
    fun `Request validation rejects empty fields`() {
        assertThatIllegalArgumentException().isThrownBy {
            FlareProductDescriptionGenerationClient.Request(
                brandName = "Acme",
                brandDescription = "An artisan candle maker",
                products = listOf(),
            )
        }
    }

    private fun buildProductEntry(): Request.ProductEntry = FlareProductDescriptionGenerationClient.Request.ProductEntry(
        productToken = "p_abc",
        localeKey = "en_US",
        productName = "Soy Candle",
        productDescription = "A candle",
        taxonomyTypeName = "candle",
        displayCategoryPath = "Home > Decor > Candles",
        taxonomyPathIdentifiers = "1/2/3",
        attributes = listOf("scented"),
        englishExample = FlareProductDescriptionGenerationClient.Request.ProductEntry.EnglishExample(),
        translationExample = FlareProductDescriptionGenerationClient.Request.ProductEntry.TranslationExample(),
    )
}
