package com.faire.carts.v2

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.retailers.insider.InsiderCoreSetting
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderSettingV2
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers the add-to-cart NUX toast decision tree in
 * [InsiderNuxToastMessageGenerator.buildNuxToastMessages]. The `StringTranslator` is mocked with an
 * `answers` block that returns `"<key>[<args>]"`; assertions then check that the right translation
 * key + args were selected for each input combination.
 */
@TagProductArea(ProductArea.INSIDER)
internal class InsiderNuxToastMessageGeneratorComponentTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val moneyChanger = mockk<MoneyChanger>()

    private val generator = InsiderNuxToastMessageGenerator(
        settings = settings,
        stringTranslator = stringTranslator,
        moneyFormatter = moneyFormatter,
        moneyChanger = moneyChanger,
    )

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.get(any<String>(), any<Map<String, Any>>()) } answers {
            val key = firstArg<String>()
            val namedArgs = secondArg<Map<String, Any>>()
            if (namedArgs.isEmpty()) key else "$key[${namedArgs.values.joinToString(",")}]"
        }

        every { moneyFormatter.format(any<FaireMoney>(), any(), any()) } answers {
            "$${firstArg<FaireMoney>().amountCents!! / 100}"
        }

        every { moneyChanger.convert(any<FaireMoney>(), any()) } answers { firstArg() }

        every { settings.get(InsiderCoreSetting.INSIDER_KEY_ICON_URL) } returns "icon-url"
        every { settings.get(InsiderSettingV2.INSIDER_SURFACE_COLOR) } returns "F2F5F5"
    }

    @Test
    fun `nux toast - evergreen, brand min not reached, shows advertise with threshold`() {
        val message = buildNuxToastMessage(
            experienceState = InsiderExperienceState.EVERGREEN,
            benefits = thresholdBenefits(),
            brandTotal = moneyOf(50_00L, USD),
            aboveBrandMinimum = false,
        )

        assertThat(message.title).isEqualTo("cart.insider_nux_toast.evergreen.advertise[$200]")
        assertThat(message.type).isEqualTo(INSIDER_UPSELL)
        assertThat(message.iconUrl).isEqualTo("icon-url")
        assertThat(message.backgroundColor).isEqualTo("F2F5F5")
    }

    @Test
    fun `nux toast - evergreen, min reached, threshold not met, shows add amount`() {
        val message = buildNuxToastMessage(
            experienceState = InsiderExperienceState.EVERGREEN,
            benefits = thresholdBenefits(),
            brandTotal = moneyOf(150_00L, USD),
            aboveBrandMinimum = true,
        )

        assertThat(message.title).isEqualTo("cart.insider_nux_toast.evergreen.add[$50]")
        assertThat(message.type).isEqualTo(INSIDER_UNDER_THRESHOLD)
    }

    @Test
    fun `nux toast - evergreen, min reached, threshold met, shows unlocked`() {
        val message = buildNuxToastMessage(
            experienceState = InsiderExperienceState.EVERGREEN,
            benefits = thresholdBenefits(),
            brandTotal = moneyOf(250_00L, USD),
            aboveBrandMinimum = true,
        )

        assertThat(message.title).isEqualTo("cart.insider_nux_toast.evergreen.unlocked")
        assertThat(message.type).isEqualTo(INSIDER_UPSELL)
    }

    @Test
    fun `nux toast - trial appends with Insider`() {
        val message = buildNuxToastMessage(
            experienceState = InsiderExperienceState.TRIAL,
            benefits = thresholdBenefits(),
            brandTotal = moneyOf(50_00L, USD),
            aboveBrandMinimum = false,
        )

        assertThat(message.title).isEqualTo("cart.insider_nux_toast.trial.advertise[$200]")
    }

    @Test
    fun `nux toast - T0 unconditional shows unlocked even below brand minimum`() {
        val message = buildNuxToastMessage(
            experienceState = InsiderExperienceState.EVERGREEN,
            benefits = unconditionalBenefits(),
            brandTotal = moneyOf(1_00L, USD),
            aboveBrandMinimum = false,
        )

        assertThat(message.title).isEqualTo("cart.insider_nux_toast.evergreen.unlocked")
    }

    @Test
    fun `nux toast - unenrolled returns empty`() {
        val messages = generator.buildNuxToastMessages(
            experienceState = InsiderExperienceState.UNENROLLED,
            applicableInsiderBenefits = mapOf(brandToken to thresholdBenefits()),
            brandToItemTotal = mapOf(brandToken to moneyOf(50_00L, USD)),
            brandsOverBrandMinimum = mapOf(brandToken to false),
            currencyUnit = USD,
        )

        assertThat(messages).isEmpty()
    }

    @Test
    fun `nux toast - brand without insider free shipping returns no entry`() {
        val messages = generator.buildNuxToastMessages(
            experienceState = InsiderExperienceState.EVERGREEN,
            applicableInsiderBenefits = mapOf(brandToken to ApplicableMembershipBenefitsFixture.create(benefits = listOf())),
            brandToItemTotal = mapOf(brandToken to moneyOf(50_00L, USD)),
            brandsOverBrandMinimum = mapOf(brandToken to false),
            currencyUnit = USD,
        )

        assertThat(messages).isEmpty()
    }

    private fun buildNuxToastMessage(
        experienceState: InsiderExperienceState,
        benefits: ApplicableMembershipBenefits,
        brandTotal: FaireMoney,
        aboveBrandMinimum: Boolean,
    ): InformationMessage {
        val messages = generator.buildNuxToastMessages(
            experienceState = experienceState,
            applicableInsiderBenefits = mapOf(brandToken to benefits),
            brandToItemTotal = mapOf(brandToken to brandTotal),
            brandsOverBrandMinimum = mapOf(brandToken to aboveBrandMinimum),
            currencyUnit = USD,
        )
        return messages.getValue(brandToken)
    }

    private fun thresholdBenefits(threshold: Long = 200_00L): ApplicableMembershipBenefits =
        ApplicableMembershipBenefitsFixture.create(
            benefits = listOf(INSIDER_FREE_SHIPPING_WITH_THRESHOLD),
            minimumOrderAmount = moneyOf(threshold, "USD"),
        )

    private fun unconditionalBenefits(): ApplicableMembershipBenefits =
        ApplicableMembershipBenefitsFixture.create(benefits = listOf(INSIDER_FREE_SHIPPING))
}
