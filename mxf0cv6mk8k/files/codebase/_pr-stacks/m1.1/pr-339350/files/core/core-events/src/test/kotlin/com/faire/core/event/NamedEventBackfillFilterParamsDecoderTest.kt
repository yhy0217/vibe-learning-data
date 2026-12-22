package com.faire.core.event

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.owned_tokens.OwnedTokenHandlerService
import com.faire.validation.interceptor.RealValidationExecutor
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.models.ValidationError
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class NamedEventBackfillFilterParamsDecoderTest {
    private val realDecoder: NamedEventBackfillFilterParamsDecoder = Guice.createInjector(
        object : KAbstractModule() {
            override fun configure() {
                bind<OwnedTokenHandlerService>().toInstance(mockk())
                bind<ValidationExecutor>().to<RealValidationExecutor>()
            }
        },
    ).getInstance(NamedEventBackfillFilterParamsDecoder::class.java)

    @Test
    fun `decodes and validates valid Wire JSON`() {
        val json = """{"eventStreamName":"products","excludedConsumerNames":["ConsumerA","ConsumerB"]}"""

        val decoded = realDecoder.decodeAndValidate(PostEventsRequest::class, json)

        assertThat(decoded).isEqualTo(
            PostEventsRequest(
                eventStreamName = "products",
                excludedConsumerNames = listOf("ConsumerA", "ConsumerB"),
            ),
        )
    }

    @Test
    fun `rejects blank JSON with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, "   ")
        }.isBadRequest(
            message = "filterParamsJson must not be blank",
            field = "filterParamsJson",
        )
    }

    @Test
    fun `rejects malformed JSON with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, "{not valid json")
        }
            .isBadRequest()
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")
            .extracting("fieldName")
            .isEqualTo("filterParamsJson")
    }

    @Test
    fun `rejects null JSON literal with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, "null")
        }.isBadRequest(
            message = "filterParamsJson must not decode to null for PostEventsRequest",
            field = "filterParamsJson",
        )
    }

    @Test
    fun `rejects unknown JSON keys with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, """{"unknownField":"value"}""")
        }
            .isBadRequest()
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")
            .hasMessageContaining("unknownField")
            .extracting("fieldName")
            .isEqualTo("filterParamsJson")
    }

    @Test
    fun `rejects trailing JSON tokens with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, """{} trailing""")
        }
            .isBadRequest()
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")
            .extracting("fieldName")
            .isEqualTo("filterParamsJson")
    }

    @Test
    fun `rejects wrong field type JSON with BadRequestException`() {
        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, """{"excludedConsumerNames":"not-a-list"}""")
        }
            .isBadRequest()
            .hasMessageContaining("Invalid filterParamsJson for PostEventsRequest")
            .extracting("fieldName")
            .isEqualTo("filterParamsJson")
    }

    @Test
    fun `rejects proto validation violation from Faire ValidationExecutor with BadRequestException`() {
        val tooManyConsumers = (1..51).joinToString(",") { "\"Consumer$it\"" }
        val json = """{"excludedConsumerNames":[$tooManyConsumers]}"""

        assertThatThrownBy {
            realDecoder.decodeAndValidate(PostEventsRequest::class, json)
        }.isBadRequest(
            message = "Invalid filterParamsJson for PostEventsRequest: excludedConsumerNames: must be at most 50",
            field = "filterParamsJson",
        )
    }

    @Test
    fun `formats all validation errors returned by ValidationExecutor`() {
        val validationExecutor = mockk<ValidationExecutor>()
        every { validationExecutor.validate(any()) } returns listOf(
            ValidationError.RequiredFieldMissing("brandTokens"),
            ValidationError.TooShort("brandTokens", min = 1),
            ValidationError.InvalidFormat("brandTokens[0]", "BRAND"),
        )
        val decoder = NamedEventBackfillFilterParamsDecoder(validationExecutor)

        assertThatThrownBy {
            decoder.decodeAndValidate(PostEventsRequest::class, "{}")
        }.isBadRequest(
            message = "Invalid filterParamsJson for PostEventsRequest: " +
                "brandTokens: required, brandTokens: must be at least 1, brandTokens[0]: invalid format (BRAND)",
            field = "filterParamsJson",
        )
    }
}
