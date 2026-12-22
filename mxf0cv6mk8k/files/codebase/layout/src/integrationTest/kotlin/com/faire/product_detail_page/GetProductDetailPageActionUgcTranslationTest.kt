package com.faire.product_detail_page

import com.faire.address.Country
import com.faire.catalogs.products.createProductTranslation
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.http.InternalServicesUtils
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GetLayoutV3Action
import com.faire.layout.services.GetProductDetailPageRequest
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.misk.testers.BaseUserTester
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.languages.Language
import com.faire.settings.InternationalSetting
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BACKEND_CALLER_IDENTITY = "backend-web.backend.serviceaccount.identity.linkerd.cluster.local"
private const val SOURCE_NAME = "Scented Candle"
private const val FRENCH_NAME = "Bougie parfumee"
private const val SOURCE_DESCRIPTION = "Natural soy wax candle"
private const val FRENCH_DESCRIPTION = "Bougie en cire de soja naturelle"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class GetProductDetailPageActionUgcTranslationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var localizationDataWriter: LocalizationDataWriter
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var frenchRetailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        val locales = setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)

        val brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            name = SOURCE_NAME,
            description = SOURCE_DESCRIPTION,
        ).token

        val nameStringId = LocalizableStringIdentifier.generate()
        val descriptionStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.updateProduct(productToken) {
            it.copy(nameLocalizableStringId = nameStringId, descriptionLocalizableStringId = descriptionStringId)
        }
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = com.faire.localization.Translation(text = FRENCH_NAME, state = TRANSLATED),
            descriptionTranslation = com.faire.localization.Translation(text = FRENCH_DESCRIPTION, state = TRANSLATED),
        )
        seedTranslations(LocalizableField.PRODUCTS__NAME, nameStringId, SOURCE_NAME, FRENCH_NAME)
        seedTranslations(LocalizableField.PRODUCTS__DESCRIPTION, descriptionStringId, SOURCE_DESCRIPTION, FRENCH_DESCRIPTION)

        frenchRetailer = retailerUserTesterFactory.create(country = Country.FRA, language = Language.FRA)
    }

    @Test
    fun `keeps original name and description when UGC translations are enabled`() {
        settingsMutator.writeSingleValue(InternationalSetting.ENABLE_UGC_TRANSLATIONS, true)

        assertOriginalsPresent(frenchRetailer.getProductDetailPage(productToken))
        assertOriginalsPresent(getProductDetailPageRpc(frenchRetailer))
    }

    @Test
    fun `hides original name and description on both client and backend caller paths when UGC translations are off`() {
        settingsMutator.writeSingleValue(InternationalSetting.ENABLE_UGC_TRANSLATIONS, false)

        assertOriginalsHidden(frenchRetailer.getProductDetailPage(productToken))
        assertOriginalsHidden(getProductDetailPageRpc(frenchRetailer))
    }

    private fun assertOriginalsPresent(response: ProductPageResponse) {
        with(response.product!!) {
            assertThat(name).isEqualTo(
                UserTranslatedString(
                    translated = FRENCH_NAME,
                    original = SOURCE_NAME,
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
            assertThat(details!!.description).isEqualTo(
                UserTranslatedString(
                    translated = FRENCH_DESCRIPTION,
                    original = SOURCE_DESCRIPTION,
                    originalLocaleId = "en",
                    originalLocaleKey = LocaleKey.ENGLISH.toProto(),
                ),
            )
        }
    }

    private fun assertOriginalsHidden(response: ProductPageResponse) {
        with(response.product!!) {
            assertThat(name).isEqualTo(UserTranslatedString(translated = FRENCH_NAME))
            assertThat(details!!.description).isEqualTo(UserTranslatedString(translated = FRENCH_DESCRIPTION))
        }
    }

    private fun getProductDetailPageRpc(userTester: BaseUserTester): ProductPageResponse {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(InternalServicesUtils.SERVICE_HEADER to BACKEND_CALLER_IDENTITY),
        ) {
            userTester.action<GetLayoutV3Action>()
                .GetProductDetailPage(GetProductDetailPageRequest(productToken = productToken.id))
        }
    }

    private fun seedTranslations(
        field: LocalizableField,
        stringIdentifier: LocalizableStringIdentifier,
        sourceText: String,
        frenchText: String,
    ) {
        val stringId = LocalizableStringId(productToken.id, field, stringIdentifier.value)
        listOf(
            Triple(LocaleKey.ENGLISH, sourceText, TranslationSource.USER),
            Triple(LocaleKey.FRENCH, frenchText, TranslationSource.FAKE),
        ).forEach { (locale, text, source) ->
            localizationDataWriter.createOrUpdateTranslation(
                stringId = stringId,
                sourceText = sourceText,
                sourceLocale = LocaleKey.ENGLISH,
                translation = Translation(
                    text = text,
                    source = source,
                    locale = locale,
                    state = TRANSLATED,
                    createdAt = clock.currentInstant(),
                    updatedAt = clock.currentInstant(),
                ),
            )
        }
    }
}
