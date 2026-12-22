package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.exclusivity_promo.ExclusivityPromoLabelBuilder
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.product.ProductPromoMessagesServiceFixture.requestInformationProvider
import com.faire.proto.data.Brand
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.EXCLUSIVITY_PROMO_BANNER
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.settings.BackendTestSettingsModule
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val EXCLUSIVITY_TEXT = "Exclusivity available with Test Brand"

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesExclusivityTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BackendTestSettingsModule())
        .build()

    @Inject private lateinit var settings: Settings
    @Inject private lateinit var settingsMutator: SettingsMutator

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    private val brand = Brand(
        token = brandToken.id,
        name = "Test Brand",
        fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED,
    )
    private val retailer = Retailer(token = retailerToken.id, createdAt = 1L, country = "USA")

    private val exclusivityPromoLabelBuilder = mockk<ExclusivityPromoLabelBuilder>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val wireCache = mockk<WireCache>()

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, true)
        every { sessionDataProvider.get() } returns FakeRetailerSessionData(retailerToken = retailerToken)
        every { exclusivityPromoLabelBuilder.buildExclusivityInfoText(any(), any(), any()) } returns
            InformationMessage(type = EXCLUSIVITY_PROMO_BANNER, text = EXCLUSIVITY_TEXT)
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
        )
    }

    private fun service(isMobileApp: Boolean): RealProductPromoMessagesService =
        ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            exclusivityPromoLabelBuilder = exclusivityPromoLabelBuilder,
            requestInformationProvider = requestInformationProvider(isMobileApp),
            sessionDataProvider = sessionDataProvider,
            wireCache = wireCache,
        )

    private fun promoMessageTexts(isMobileApp: Boolean): List<String?> {
        val service = service(isMobileApp)
        val exclusivityPromoMessage = service.getExclusivityPromoMessage(retailer, brand)
        return ExclusivityMessageMerger.merge(
            assembly = service.getProductPromoMessages(
                retailer = retailer,
                productToken = productToken,
                brand = brand,
                brandMinimum = null,
                suppressBannersUnderAboveTheFoldRedesign = false,
                hasExclusivityPromoMessage = exclusivityPromoMessage != null,
            ),
            exclusivityPromoMessage = exclusivityPromoMessage,
        ).map { it.text }
    }

    private fun infoTextMessageTexts(isMobileApp: Boolean): List<String?> =
        service(isMobileApp).getProductInfoTextMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
        ).map { it.text }

    @Test
    fun `exclusivity promo message is served in promo messages on mobile app when exclusivity shipping row is off`() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        assertThat(promoMessageTexts(isMobileApp = true)).contains(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is not served in promo messages on mobile app when exclusivity shipping row is on`() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_ATF_260810, false)
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, true)
        assertThat(promoMessageTexts(isMobileApp = true)).doesNotContain(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is not served in promo messages on web`() {
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        assertThat(promoMessageTexts(isMobileApp = false)).doesNotContain(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is served in info texts on web`() {
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, true)
        assertThat(infoTextMessageTexts(isMobileApp = false)).contains(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is not served in info texts on mobile app`() {
        settingsMutator.writeSingleValue(PDP_EXCLUSIVITY_SHIPPING_ROW_261022, false)
        assertThat(infoTextMessageTexts(isMobileApp = true)).doesNotContain(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is not generated when exclusivity agreements are disabled for the retailer`() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)

        assertThat(service(isMobileApp = false).getExclusivityPromoMessage(retailer, brand)).isNull()
        assertThat(promoMessageTexts(isMobileApp = true)).doesNotContain(EXCLUSIVITY_TEXT)
    }

    @Test
    fun `exclusivity promo message is not generated for a logged out session`() {
        assertThat(service(isMobileApp = false).getExclusivityPromoMessage(retailer = null, brand = brand)).isNull()
    }
}
