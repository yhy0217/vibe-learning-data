package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.proto.LocaleKey
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection.ProductInformationSubSectionEntry
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.languages.Language
import com.faire.settings.InternationalSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private const val REQUEST_ID = "req-1"
private val ORIGINAL_LOCALE_KEY = LocaleKey(language = Language.ENG)
private val TRANSLATED_NAME = translatedString(translated = "Bougie parfumee", original = "Scented Candle")
private val TRANSLATED_DESCRIPTION = translatedString(translated = "Cire de soja naturelle", original = "Natural soy wax")
private val TRANSLATED_MADE_IN = translatedString(translated = "Etats-Unis", original = "United States")
private val MARKDOWN_DESCRIPTION = translatedString(translated = "**Cire de soja**", original = "**Soy wax**")
private val INFORMATION_SECTION_GROUPS = listOf(
    ProductInformationSectionGroup(
        sections = listOf(
            ProductInformationSubSection(
                entries = listOf(ProductInformationSubSectionEntry(text = TRANSLATED_DESCRIPTION)),
            ),
        ),
    ),
)
private val CATEGORY_SPECIFIC_INFO = CategorizedInformation(
    sections = listOf(
        CategoryInformationSection(
            subsections = listOf(
                CategoryInformationSubsection(
                    brandText = CategoryInformationSubsection.BrandProvidedText(
                        userTranslatedString = TRANSLATED_DESCRIPTION,
                    ),
                ),
            ),
        ),
    ),
)
private val RESPONSE_WITH_TRANSLATIONS = ProductPageResponse(
    requestId = REQUEST_ID,
    product = PdpProduct(
        name = TRANSLATED_NAME,
        details = PdpProduct.Details(
            description = TRANSLATED_DESCRIPTION,
            markdownDescription = MARKDOWN_DESCRIPTION,
            madeIn = TRANSLATED_MADE_IN,
            productInformationSectionGroups = INFORMATION_SECTION_GROUPS,
        ),
        categorySpecificInfo = CATEGORY_SPECIFIC_INFO,
    ),
)

private fun translatedString(translated: String, original: String): UserTranslatedString {
    return UserTranslatedString(
        translated = translated,
        original = original,
        originalLocaleId = "en",
        originalLocaleKey = ORIGINAL_LOCALE_KEY,
    )
}

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductUgcTranslationRedactorProducerTest {
    private val settings = mockk<Settings>()
    private val producer = ProductUgcTranslationRedactorProducer(settings)

    @Test
    fun `keeps original fields when UGC translations are enabled for the session`() {
        val sessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
        givenUgcTranslations(sessionData, enabled = true)

        assertThat(producer.produce(RESPONSE_WITH_TRANSLATIONS, sessionData)).isEqualTo(RESPONSE_WITH_TRANSLATIONS)
    }

    @ParameterizedTest
    @MethodSource("sessions")
    fun `nulls original fields on name description and madeIn when UGC translations are disabled`(
        sessionData: SessionData,
    ) {
        givenUgcTranslations(sessionData, enabled = false)

        val redacted = producer.produce(RESPONSE_WITH_TRANSLATIONS, sessionData)

        with(redacted) {
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(product!!.name).isEqualTo(UserTranslatedString(translated = TRANSLATED_NAME.translated))
            assertThat(product!!.details!!.description)
                .isEqualTo(UserTranslatedString(translated = TRANSLATED_DESCRIPTION.translated))
            assertThat(product!!.details!!.madeIn)
                .isEqualTo(UserTranslatedString(translated = TRANSLATED_MADE_IN.translated))
            assertThat(product!!.details!!.markdownDescription).isEqualTo(MARKDOWN_DESCRIPTION)
            assertThat(product!!.details!!.productInformationSectionGroups).isEqualTo(INFORMATION_SECTION_GROUPS)
            assertThat(product!!.categorySpecificInfo).isEqualTo(CATEGORY_SPECIFIC_INFO)
        }
    }

    @Test
    fun `returns a response without a product unchanged`() {
        val response = ProductPageResponse(requestId = REQUEST_ID)

        assertThat(producer.produce(response, FakeLoggedOutSessionData)).isEqualTo(response)
    }

    @Test
    fun `leaves null name and details unchanged when redacting`() {
        givenUgcTranslations(FakeLoggedOutSessionData, enabled = false)
        val response = ProductPageResponse(requestId = REQUEST_ID, product = PdpProduct())

        assertThat(producer.produce(response, FakeLoggedOutSessionData)).isEqualTo(response)
    }

    @Test
    fun `leaves null description and madeIn unchanged when redacting`() {
        givenUgcTranslations(FakeLoggedOutSessionData, enabled = false)
        val response = ProductPageResponse(
            requestId = REQUEST_ID,
            product = PdpProduct(
                name = TRANSLATED_NAME,
                details = PdpProduct.Details(),
            ),
        )

        val redacted = producer.produce(response, FakeLoggedOutSessionData)

        with(redacted.product!!) {
            assertThat(name).isEqualTo(UserTranslatedString(translated = TRANSLATED_NAME.translated))
            assertThat(details!!.description).isNull()
            assertThat(details!!.madeIn).isNull()
        }
    }

    private fun givenUgcTranslations(sessionData: SessionData, enabled: Boolean) {
        every {
            settings.get(
                RetailerOrBrandOrSessionToken.forSessionData(sessionData),
                InternationalSetting.ENABLE_UGC_TRANSLATIONS,
            )
        } returns enabled
    }

    companion object {
        @JvmStatic
        fun sessions(): List<SessionData> = listOf(
            FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>()),
            FakeBrandSessionData(brandToken = Token.generate<BRAND>()),
            FakeLoggedOutSessionData,
        )
    }
}
