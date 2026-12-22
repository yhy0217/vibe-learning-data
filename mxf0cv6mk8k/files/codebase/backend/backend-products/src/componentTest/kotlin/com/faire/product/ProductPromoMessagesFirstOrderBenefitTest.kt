package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.ProductPromoMessagesServiceFixture.requestInformationProvider
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.FIRST_ORDER_PROMO
import com.faire.proto.data.InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FreeShippingRule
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

private const val FREE_SHIPPING_TEXT_KEY = "pdp_page.first_order_free_shipping_banner.description"
private const val FREE_RETURNS_TEXT_KEY = "pdp.shipping_and_policies.free_returns"

private val FIRST_ORDER_TYPES = setOf(FIRST_ORDER_PROMO, FREE_RETURNS_ON_FIRST_ORDER)

private fun echoingStringTranslator(): StringTranslator {
    val stringTranslator = mockk<StringTranslator>(relaxed = true)
    every { stringTranslator.get(any<String>()) } answers { firstArg() }
    return stringTranslator
}

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPromoMessagesFirstOrderBenefitTest {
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

    private val stringTranslator = echoingStringTranslator()
    private val wireCache = mockk<WireCache>()

    private val firstOrderFreeShippingRule = object : FreeShippingRule {
        override fun validate(retailer: PromoCodeRetailer): FreeShippingStatus =
            FreeShippingStatus(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)
    }

    @Before
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915, false)
        givenProduct(nonReturnableReason = null)
    }

    private fun givenProduct(
        nonReturnableReason: NonReturnableReason?,
        customizations: List<ProductCustomization> = listOf(),
    ) {
        every { wireCache.getProduct(productToken) } returns Product(
            token = productToken.id,
            brandToken = brandToken.id,
            nonReturnableReason = nonReturnableReason,
            customizations = customizations,
        )
    }

    private fun firstOrderMessage(
        promoRetailer: Retailer? = retailer,
        promoBrand: Brand = brand,
        isMobileApp: Boolean = false,
        freeShippingRules: List<FreeShippingRule> = listOf(),
    ): InformationMessage? = ProductPromoMessagesServiceFixture.buildService(
        settings = settings,
        freeShippingRules = freeShippingRules,
        requestInformationProvider = requestInformationProvider(isMobileApp),
        stringTranslator = stringTranslator,
        wireCache = wireCache,
    ).getProductInfoTextMessages(
        retailer = promoRetailer,
        productToken = productToken,
        brand = promoBrand,
    ).singleOrNull { it.type in FIRST_ORDER_TYPES }

    @Test
    fun `free returns message carries the free returns copy and styling`() {
        val message = ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            requestInformationProvider = requestInformationProvider(isMobileApp = false),
            stringTranslator = FakeEnglishStringTranslator(),
            wireCache = wireCache,
        ).getProductInfoTextMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
        ).single { it.type in FIRST_ORDER_TYPES }

        assertThat(message).isEqualTo(
            InformationMessage(
                type = FREE_RETURNS_ON_FIRST_ORDER,
                style = InformationMessage.Style.REGULAR,
                text = "Eligible for <b>free returns</b>",
                textColor = "333333",
                iconUrl =
                "https://cdn.faire.com/fastly/79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png",
                position = InformationMessage.Position.BOTTOM,
            ),
        )
    }

    @Test
    fun `free returns is offered to a retailer that has not ordered yet`() {
        val message = firstOrderMessage()

        assertThat(message?.type).isEqualTo(FREE_RETURNS_ON_FIRST_ORDER)
        assertThat(message?.text).isEqualTo(FREE_RETURNS_TEXT_KEY)
    }

    @Test
    fun `first order free shipping is offered when free returns does not apply`() {
        givenProduct(nonReturnableReason = NonReturnableReason.HOLIDAY)

        val message = firstOrderMessage(freeShippingRules = listOf(firstOrderFreeShippingRule))

        assertThat(message?.type).isEqualTo(FIRST_ORDER_PROMO)
        assertThat(message?.text).isEqualTo(FREE_SHIPPING_TEXT_KEY)
    }

    @Test
    fun `first order free shipping takes precedence over free returns`() {
        val message = firstOrderMessage(freeShippingRules = listOf(firstOrderFreeShippingRule))

        assertThat(message?.type).isEqualTo(FIRST_ORDER_PROMO)
    }

    @Test
    fun `first order free shipping is not offered on the mobile app`() {
        givenProduct(nonReturnableReason = NonReturnableReason.HOLIDAY)

        assertThat(
            firstOrderMessage(isMobileApp = true, freeShippingRules = listOf(firstOrderFreeShippingRule)),
        ).isNull()
    }

    @Test
    fun `first order free shipping is not offered for a logged out session`() {
        givenProduct(nonReturnableReason = NonReturnableReason.HOLIDAY)

        assertThat(
            firstOrderMessage(promoRetailer = null, freeShippingRules = listOf(firstOrderFreeShippingRule)),
        ).isNull()
    }

    @Test
    fun `no first order benefit is offered once the retailer has placed an order`() {
        assertThat(firstOrderMessage(promoRetailer = retailer.copy(firstOrderAt = 123L))).isNull()
    }

    @Test
    fun `free returns is not offered on the mobile app`() {
        assertThat(firstOrderMessage(isMobileApp = true)).isNull()
    }

    @Test
    fun `free returns is not offered for a non returnable product`() {
        givenProduct(nonReturnableReason = NonReturnableReason.HOLIDAY)

        assertThat(firstOrderMessage()).isNull()
    }

    @Test
    fun `free returns is not offered for a product with an active required customization`() {
        givenProduct(
            nonReturnableReason = null,
            customizations = listOf(ProductCustomization(active = true, required = true)),
        )

        assertThat(firstOrderMessage()).isNull()
    }

    @Test
    fun `free returns is still offered when the product's active customization is optional`() {
        givenProduct(
            nonReturnableReason = null,
            customizations = listOf(ProductCustomization(active = true, required = false)),
        )

        assertThat(firstOrderMessage()?.type).isEqualTo(FREE_RETURNS_ON_FIRST_ORDER)
    }

    @Test
    fun `free returns is still offered when the product's required customization is inactive`() {
        givenProduct(
            nonReturnableReason = null,
            customizations = listOf(ProductCustomization(active = false, required = true)),
        )

        assertThat(firstOrderMessage()?.type).isEqualTo(FREE_RETURNS_ON_FIRST_ORDER)
    }

    @Test
    fun `free returns is not offered when the brand has no name`() {
        assertThat(firstOrderMessage(promoBrand = brand.copy(name = null))).isNull()
    }

    @Test
    fun `no first order benefit is offered for a logged out session`() {
        assertThat(firstOrderMessage(promoRetailer = null)).isNull()
    }

    private fun universalTermsPromoMessage(isMobileApp: Boolean, isEligible: Boolean): InformationMessage? {
        val translator = FakeEnglishStringTranslator()
        return ProductPromoMessagesServiceFixture.buildService(
            settings = settings,
            requestInformationProvider = requestInformationProvider(isMobileApp),
            stringTranslator = translator,
            wireCache = wireCache,
            universalTermsPromoMessageResolver = ProductPromoMessagesServiceFixture.universalTermsPromoMessageResolver(
                isEligible = isEligible,
                stringTranslator = translator,
            ),
        ).getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = null,
            suppressBannersUnderAboveTheFoldRedesign = false,
            hasExclusivityPromoMessage = false,
        ).messages.singleOrNull { it.type == TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER }
    }

    @Test
    fun `universal terms row is in the mobile promo messages for an eligible retailer`() {
        val message = universalTermsPromoMessage(isMobileApp = true, isEligible = true)

        assertThat(message?.text).isEqualTo("90 days to pay and free returns on first order")
        assertThat(message?.style).isEqualTo(InformationMessage.Style.REGULAR)
    }

    @Test
    fun `universal terms row is not in the web promo messages`() {
        assertThat(universalTermsPromoMessage(isMobileApp = false, isEligible = true)).isNull()
    }

    @Test
    fun `universal terms row is not in the mobile promo messages for an ineligible retailer`() {
        assertThat(universalTermsPromoMessage(isMobileApp = true, isEligible = false)).isNull()
    }
}
