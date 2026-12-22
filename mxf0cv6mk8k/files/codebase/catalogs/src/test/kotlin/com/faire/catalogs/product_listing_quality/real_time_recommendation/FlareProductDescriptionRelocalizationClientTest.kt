package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationClient
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationClient.Request
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flare.s2s.FakeFlareS2SServiceClient
import com.faire.flare.user.EntityToken
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class FlareProductDescriptionRelocalizationClientTest {
    private val flareS2SServiceClient = FakeFlareS2SServiceClient()
    private val brandToken = Token.generate<BRAND>()

    private val client = FlareProductDescriptionRelocalizationClient(flareS2SServiceClient)

    @Test
    fun `parses success and error responses from Flare`() {
        val successProductToken = "p_success"
        val localizedDescription = "Bougie en cire de soja."

        val errorProductToken = "p_error"
        val errorName = "RelocalizationFailed"
        val errorDetail = "missing context"

        val responseJson = """
            {
              "results": [
                {
                  "product_token": "$successProductToken",
                  "success": true,
                  "response": {
                    "localized_description": "$localizedDescription"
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

        val responses = relocalize()

        assertThat(responses).hasSize(2)
        assertThat(flareS2SServiceClient.lastCreateRequest?.user)
            .isEqualTo(EntityToken.BrandToken(brandToken).toProto())

        val success = responses[0] as FlareProductDescriptionRelocalizationClient.ProductResponse.Success

        assertThat(success.productToken).isEqualTo(successProductToken)
        assertThat(success).isInstanceOf(FlareProductDescriptionRelocalizationClient.ProductResponse.Success::class.java)
        with(success.response) {
            assertThat(this.localizedDescription).isEqualTo(localizedDescription)
        }

        val error = responses[1] as FlareProductDescriptionRelocalizationClient.ProductResponse.Error
        assertThat(error).isInstanceOf(FlareProductDescriptionRelocalizationClient.ProductResponse.Error::class.java)
        with(error) {
            assertThat(productToken).isEqualTo(errorProductToken)
            assertThat(this.error).isEqualTo(errorName)
            assertThat(detail).isEqualTo(errorDetail)
        }
    }

    @Test
    fun `throws when Flare returns no output content`() {
        flareS2SServiceClient.stubNoOutput()

        assertThatThrownBy { relocalize() }
            .isInstanceOf(FlareProductDescriptionRelocalizationException::class.java)
            .hasMessageContaining("no output content")
    }

    @Test
    fun `throws when Flare returns ErrorResponse`() {
        val badRequestJson = """
            {
              "message": "Invalid request: target_locale must not be empty",
              "success": false,
              "error": "Bad Request"
            }
        """.trimIndent()
        flareS2SServiceClient.stubResponseText(badRequestJson)

        assertThatThrownBy { relocalize() }
            .isInstanceOf(FlareProductDescriptionRelocalizationException::class.java)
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

        assertThatThrownBy { relocalize() }
            .isInstanceOf(FlareProductDescriptionRelocalizationException::class.java)
            .hasMessageContaining("Unexpected FLARE response format")
    }

    @Test
    fun `ProductEntry validation rejects fewer than 2 examples`() {
        assertThatIllegalArgumentException().isThrownBy {
            FlareProductDescriptionRelocalizationClient.Request.ProductEntry(
                productToken = "p_abc",
                targetLocale = "fr_FR",
                canonicalDescription = "A candle",
                originalProductName = "Candle",
                originalProductDescription = "A candle",
                examples = listOf(
                    FlareProductDescriptionRelocalizationClient.Request.ProductEntry.Example(),
                ),
            )
        }
    }

    private fun relocalize(): List<FlareProductDescriptionRelocalizationClient.ProductResponse> {
        return client.relocalize(
            brandToken = brandToken,
            brandName = "Acme",
            brandDescription = "An artisan candle maker",
            products = listOf(buildProductEntry()),
        )
    }

    private fun buildProductEntry(): Request.ProductEntry = FlareProductDescriptionRelocalizationClient.Request.ProductEntry(
        productToken = "p_abc",
        targetLocale = "fr_FR",
        canonicalDescription = "A candle",
        originalProductName = "Candle",
        originalProductDescription = "A candle",
        examples = listOf(
            FlareProductDescriptionRelocalizationClient.Request.ProductEntry.Example(
                canonical = "Hello",
                localized = "Bonjour",
            ),
            FlareProductDescriptionRelocalizationClient.Request.ProductEntry.Example(
                canonical = "Goodbye",
                localized = "Au revoir",
            ),
        ),
    )
}
