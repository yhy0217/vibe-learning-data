package com.faire.core.event

import com.faire.api.isBadRequest
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class BackfillExcludedConsumerNamesParserTest {
    @Test
    fun `returns empty set for null or empty input`() {
        assertThat(BackfillExcludedConsumerNamesParser.parse(null)).isEmpty()
        assertThat(BackfillExcludedConsumerNamesParser.parse("")).isEmpty()
    }

    @Test
    fun `trims whitespace and deduplicates consumer names`() {
        val parsed = BackfillExcludedConsumerNamesParser.parse(
            " ConsumerA , com.faire.ConsumerB , ConsumerA ",
        )

        assertThat(parsed).containsExactly("ConsumerA", "com.faire.ConsumerB")
    }

    @Test
    fun `rejects blank entries`() {
        for (input in listOf("   ", ",", "ConsumerA,", ",ConsumerA", "ConsumerA, ,ConsumerB")) {
            assertThatThrownBy {
                BackfillExcludedConsumerNamesParser.parse(input)
            }.isBadRequest("excludedConsumerNames must not contain blank entries")
        }
    }

    @Test
    fun `enforces max count of 50 entries`() {
        val fifty = (1..50).joinToString(",") { "Consumer$it" }
        assertThat(BackfillExcludedConsumerNamesParser.parse(fifty)).hasSize(50)

        val fiftyOne = (1..51).joinToString(",") { "Consumer$it" }
        assertThatThrownBy {
            BackfillExcludedConsumerNamesParser.parse(fiftyOne)
        }.isBadRequest("excludedConsumerNames cannot exceed 50 entries")
    }

    @Test
    fun `parseForTarget rejects non-empty exclusions with ALL_SERVICES_UNSAFE`() {
        assertThat(BackfillExcludedConsumerNamesParser.parseForTarget(null, ALL_SERVICES_UNSAFE)).isEmpty()
        assertThat(BackfillExcludedConsumerNamesParser.parseForTarget("", ALL_SERVICES_UNSAFE)).isEmpty()
        assertThat(BackfillExcludedConsumerNamesParser.parseForTarget("ConsumerA", "crm"))
            .containsExactly("ConsumerA")

        assertThatThrownBy {
            BackfillExcludedConsumerNamesParser.parseForTarget("ConsumerA", ALL_SERVICES_UNSAFE)
        }.isBadRequest(
            "excludedConsumerNames cannot be used with ALL_SERVICES_UNSAFE. Specify a single targetServiceName.",
        )
    }
}
