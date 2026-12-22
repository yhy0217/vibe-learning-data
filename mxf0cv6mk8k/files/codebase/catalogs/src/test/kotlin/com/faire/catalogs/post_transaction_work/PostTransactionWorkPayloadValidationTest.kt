package com.faire.catalogs.post_transaction_work

import com.faire.api.isIllegalArgumentException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TestRequest
import faire.validation.TestCircularNodeA
import faire.validation.TestMessageWithNestedOwnedTokenValidationAnnotation
import faire.validation.TestMessageWithOwnedTokenValidationAnnotation
import faire.validation.TestMessageWithTokenFormatValidation
import faire.validation.TestNestedMessageWithValidation
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkPayloadValidationTest {
    private val validation = TestPostTransactionWorkPayloadValidation.create()

    @Test
    fun `accepts a payload that satisfies its rules`() {
        val payload = TestMessageWithTokenFormatValidation(
            brandToken = Token.generate<BRAND>().id,
            orderTokens = listOf(Token.generate<ORDER>().id),
        )

        assertThatCode { validation.requireValid(payload) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects a malformed token`() {
        val payload = TestMessageWithTokenFormatValidation(brandToken = Token.generate<BRAND>().id, productToken = "p_1")

        assertThatThrownBy { validation.requireValid(payload) }.isIllegalArgumentException(
            "TestMessageWithTokenFormatValidation failed validation: [InvalidFormat(field=productToken, " +
                "format=validation.token.invalid_format, formatArgs=[PRODUCT])]",
        )
    }

    @Test
    fun `rejects a missing required field`() {
        assertThatThrownBy { validation.requireValid(TestMessageWithTokenFormatValidation()) }
            .isIllegalArgumentException(
                "TestMessageWithTokenFormatValidation failed validation: [RequiredFieldMissing(field=brandToken)]",
            )
    }

    @Test
    fun `prepares a payload with nested messages`() {
        assertThatCode { validation.prepare(TestNestedMessageWithValidation::class) }.doesNotThrowAnyException()
    }

    @Test
    fun `prepares a payload without rules`() {
        assertThatCode { validation.prepare(TestRequest::class) }.doesNotThrowAnyException()
    }

    @Test
    fun `prepares a payload with circular nested messages`() {
        assertThatCode { validation.prepare(TestCircularNodeA::class) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects an ownedToken rule in a nested message when preparing a payload`() {
        assertThatThrownBy { validation.prepare(TestMessageWithNestedOwnedTokenValidationAnnotation::class) }
            .isIllegalArgumentException(
                "TestMessageWithOwnedTokenValidationAnnotation.productToken has an ownedToken rule, which needs a " +
                    "request session; post-transaction work payloads must carry plain tokens",
            )
    }

    @Test
    fun `rejects an ownedToken rule when preparing a payload`() {
        assertThatThrownBy { validation.prepare(TestMessageWithOwnedTokenValidationAnnotation::class) }
            .isIllegalArgumentException(
                "TestMessageWithOwnedTokenValidationAnnotation.productToken has an ownedToken rule, which needs a " +
                    "request session; post-transaction work payloads must carry plain tokens",
            )
    }
}
