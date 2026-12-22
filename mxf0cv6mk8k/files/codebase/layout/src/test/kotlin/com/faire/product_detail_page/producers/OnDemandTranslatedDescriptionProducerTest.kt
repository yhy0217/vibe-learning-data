package com.faire.product_detail_page.producers

import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.product_detail_page.producers.BaseProductProducer.BaseProductData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.translations.OnDemandTranslatable
import com.faire.translations.OnDemandTranslator
import com.faire.translations.metrics.TranslationPurpose
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class OnDemandTranslatedDescriptionProducerTest {
    private val polish = LocaleKey.POLISH

    private val onDemandTranslator = mockk<OnDemandTranslator>()
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { get() } returns polish
    }

    private val producer = OnDemandTranslatedDescriptionProducer(
        onDemandTranslator = onDemandTranslator,
        localeKeyProvider = localeKeyProvider,
    )

    private val productToken = Token.generate<PRODUCT>()

    private val untranslated = OnDemandTranslatable.Untranslated(
        source = "English description",
        sourceLocaleKey = LocaleKey.ENGLISH,
        entityToken = productToken,
        field = LocalizableField.PRODUCTS__DESCRIPTION,
    )

    @Test
    fun `delegates resolution to the on-demand translator for the product details page`() {
        val resolved = UserTranslatedString(translated = "Polski opis")
        every {
            onDemandTranslator.translate(untranslated, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns resolved

        val result = producer.produces(baseProductData(untranslated)).description

        assertThat(result).isEqualTo(resolved)
    }

    @Test
    fun `passes through an already-translated description unchanged`() {
        val translated = OnDemandTranslatable.Translated(
            translation = UserTranslatedString(translated = "Une belle bougie"),
            field = LocalizableField.PRODUCTS__DESCRIPTION,
        )
        val resolved = UserTranslatedString(translated = "Une belle bougie")
        every {
            onDemandTranslator.translate(translated, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns resolved

        val result = producer.produces(baseProductData(translated)).description

        assertThat(result).isEqualTo(resolved)
    }

    @Test
    fun `caps the resolved translation to the product description display limit`() {
        every {
            onDemandTranslator.translate(untranslated, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns UserTranslatedString(translated = "a".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 1000))

        val result = producer.produces(baseProductData(untranslated)).description

        assertThat(result!!.translated).hasSize(MAX_PRODUCT_DESCRIPTION_LENGTH)
    }

    @Test
    fun `does not truncate a translation at exactly the display limit`() {
        val atLimit = "a".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH)
        every {
            onDemandTranslator.translate(untranslated, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns UserTranslatedString(translated = atLimit)

        val result = producer.produces(baseProductData(untranslated)).description

        assertThat(result!!.translated).isEqualTo(atLimit)
    }

    @Test
    fun `returns a null description when there is nothing to resolve`() {
        every {
            onDemandTranslator.translate(null, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns null

        assertThat(producer.produces(baseProductData(null)).description).isNull()
    }

    @Test
    fun `returns null when the resolver has no original text to fall back to`() {
        every {
            onDemandTranslator.translate(untranslated, polish, TranslationPurpose.PRODUCT_DETAILS_PAGE)
        } returns UserTranslatedString(translated = null)

        assertThat(producer.produces(baseProductData(untranslated)).description!!.translated).isNull()
    }

    private fun baseProductData(description: OnDemandTranslatable?): BaseProductData {
        return BaseProductData(
            product = LayoutProduct(token = productToken.id),
            userTranslatedProductName = UserTranslatedString(translated = "Product name"),
            productMadeIn = null,
            description = description,
        )
    }
}
