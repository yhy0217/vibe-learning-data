package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutProduct
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantLocalizedProductDataProducerTest {
    private val localizedProductDataProvider = mockk<LocalizedProductDataProvider>()

    private val producer = RetailerAssistantLocalizedProductDataProducer(
        localizedProductDataProvider = localizedProductDataProvider,
    )

    private val translatedToken = Token.generate<PRODUCT>()
    private val untranslatedToken = Token.generate<PRODUCT>()
    private val candidatesByToken = listOf(translatedToken, untranslatedToken)
        .associateWith { LayoutProduct(token = it.id) }

    @Test
    fun `returns the session locale's translations without falling back to English`() {
        val translations = mapOf(
            translatedToken to LocalizedData(name = "Taza de gres", description = "Una taza hecha a mano."),
        )
        every {
            localizedProductDataProvider.getLocalizedData(
                productTokens = listOf(translatedToken, untranslatedToken),
                localeKey = LocaleKey.SPANISH,
                fallbackToEnglish = false,
            )
        } returns translations

        assertThat(producer.produces(LocaleKey.SPANISH, candidatesByToken)).isEqualTo(translations)
    }

    @Test
    fun `reads no localized text for an English session`() {
        assertThat(producer.produces(LocaleKey.ENGLISH_GB, candidatesByToken)).isEmpty()

        verify(exactly = 0) { localizedProductDataProvider.getLocalizedData(any(), any(), any()) }
    }
}
