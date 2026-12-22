package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedBrandDataProvider
import com.faire.localization.LocaleKey
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantLocalizedBrandDescriptionsProducerTest {
    private val localizedBrandDataProvider = mockk<LocalizedBrandDataProvider>()
    private val producer = RetailerAssistantLocalizedBrandDescriptionsProducer(localizedBrandDataProvider)

    @Test
    fun `skips provider when returnedBrandsByToken is empty`() {
        val result = producer.produces(
            localeKey = LocaleKey.ENGLISH,
            returnedBrandsByToken = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `delegates to provider when returnedBrandsByToken is non-empty`() {
        val expected = mapOf(BRAND_TOKEN to "Handcrafted goods.")
        every {
            localizedBrandDataProvider.getLocalizedDescriptions(setOf(BRAND_TOKEN), LocaleKey.ENGLISH)
        } returns expected

        val result = producer.produces(
            localeKey = LocaleKey.ENGLISH,
            returnedBrandsByToken = mapOf(BRAND_TOKEN to LayoutBrand(token = BRAND_TOKEN.id, active = true)),
        )

        assertThat(result).isEqualTo(expected)
    }
}
