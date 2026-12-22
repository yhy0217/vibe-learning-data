package com.faire.catalogs.pricing_parity.mispricing
import com.faire.api.ApiException
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingEgregiousRejectFeedbackValidator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.pricing.CorePricingResolutionSettings.MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON
import com.faire.proto.data.product.pricing.MispricingRejectReasonRequiredFields
import com.faire.proto.data.product.pricing.MispricingRejectRequiredFieldsConfig
import com.faire.proto.data.product.pricing.RequiredMispricingFeedbackField
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingEgregiousRejectFeedbackValidatorTest {

    private val settings = mockk<Settings>()
    private val validator = MispricingEgregiousRejectFeedbackValidator(settings)

    @Test
    fun `throws bad request when reasons list is empty`() {
        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(),
                textReason = "some text",
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("at least one feedback reason is required")
    }

    @Test
    fun `throws bad request when reason does not map to a known CatalogMispricingResolutionReason`() {
        givenConfig(MispricingRejectRequiredFieldsConfig())

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.MISPRICING_FEEDBACK_REASON_UNKNOWN),
                textReason = null,
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("unknown feedback reason")
    }

    @Test
    fun `passes when config is empty (no requirements configured)`() {
        givenConfig(MispricingRejectRequiredFieldsConfig())

        assertThatCode {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                textReason = null,
                productUrlByToken = mapOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `passes when reason is not in config`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.REFERENCE_PRICES_NOT_ACCURATE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                textReason = null,
                productUrlByToken = mapOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `throws bad request when TEXT_REASON is required but textReason is blank`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL,
                        requiredFields = listOf(RequiredMispricingFeedbackField.TEXT_REASON),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL),
                textReason = "",
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("a written reason is required for the selected feedback reason")
    }

    @Test
    fun `throws bad request when TEXT_REASON is required and textReason is null`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.DETECTED_PRICE_IS_WHOLESALE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.TEXT_REASON),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.DETECTED_PRICE_IS_WHOLESALE),
                textReason = null,
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("a written reason is required for the selected feedback reason")
    }

    @Test
    fun `passes when TEXT_REASON is required and textReason is provided`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL,
                        requiredFields = listOf(RequiredMispricingFeedbackField.TEXT_REASON),
                    ),
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL),
                textReason = "this is a promotional price",
                productUrlByToken = mapOf(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `throws bad request when PRODUCT_URL is required but productUrlByToken is empty`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                textReason = "some text",
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("a product URL is required for the selected feedback reason")
    }

    @Test
    fun `throws bad request when PRODUCT_URL is required but all URLs are blank`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                textReason = null,
                productUrlByToken = mapOf(Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to "  "),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("a product URL is required for the selected feedback reason")
    }

    @Test
    fun `passes when PRODUCT_URL is required and productUrlByToken is non-empty`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredFields(
                reasons = listOf(MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE),
                textReason = null,
                productUrlByToken = mapOf(Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to "https://example.com"),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `throws for first failing reason when multiple reasons are submitted`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL,
                        requiredFields = listOf(RequiredMispricingFeedbackField.TEXT_REASON),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            validator.validateRequiredFields(
                reasons = listOf(
                    MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                    MispricingFeedbackReason.DETECTED_PRICE_IS_PROMOTIONAL,
                ),
                textReason = "some text",
                productUrlByToken = mapOf(),
            )
        }.isInstanceOf(ApiException::class.java)
            .hasMessageContaining("a product URL is required for the selected feedback reason")
    }

    @Test
    fun `passes for duplicate reasons (deduplicates before checking)`() {
        givenConfig(
            MispricingRejectRequiredFieldsConfig(
                reasonRequiredFields = listOf(
                    MispricingRejectReasonRequiredFields(
                        reason = MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                        requiredFields = listOf(RequiredMispricingFeedbackField.PRODUCT_URL),
                    ),
                ),
            ),
        )

        assertThatCode {
            validator.validateRequiredFields(
                reasons = listOf(
                    MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                    MispricingFeedbackReason.WILL_CHANGE_ON_WEBSITE,
                ),
                textReason = null,
                productUrlByToken = mapOf(Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>() to "https://example.com"),
            )
        }.doesNotThrowAnyException()
    }

    private fun givenConfig(config: MispricingRejectRequiredFieldsConfig) {
        every { settings.get(MISPRICING_REJECT_REQUIRED_FIELDS_BY_REASON) } returns config
    }
}
