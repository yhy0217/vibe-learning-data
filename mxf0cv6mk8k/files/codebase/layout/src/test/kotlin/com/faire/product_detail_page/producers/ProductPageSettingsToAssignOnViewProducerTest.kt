package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.AssignOnViewSettingValidator
import com.faire.enrichment.products.producers.AutoSwatchAssignmentSettingProducer.AutoSwatchAssignmentSetting
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.PdpSetting.VERIFIED_PRICE_BADGE_XP_260601
import com.faire.pdp.ProductPageSetting.VERIFIED_PRICE_BADGE_REDESIGN_XP_261013
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput
import com.faire.pricing_parity.VerifiedExternalPrice
import com.faire.pricing_parity.VerifiedExternalPriceBadgeType
import com.faire.pricing_parity.VerifiedExternalPriceSource
import com.faire.product_detail_page.producers.ListingQualitySettingsToAssignProducer.ListingQualitySettingsToAssign
import com.faire.proto.badges.BadgeList
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902
import com.faire.settings.CoreProductListingQualitySettings.SMART_AUTOMATED_SWATCHES_XP_251031
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val MSRP_VERIFICATION = VerifiedExternalPrice(
    source = VerifiedExternalPriceSource.PRODUCT_UNIVERSE,
    externalObservedAt = DateTime(0L),
    badgeType = VerifiedExternalPriceBadgeType.VERIFIED_PRICE,
)
private val WSP_VERIFICATION = VerifiedExternalPrice(
    source = VerifiedExternalPriceSource.SHOPIFY_INTEGRATED,
    externalObservedAt = DateTime(0L),
    badgeType = VerifiedExternalPriceBadgeType.VERIFIED_WSP_PRICE,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageSettingsToAssignOnViewProducerTest {
    private val assignOnViewSettingValidator = mockk<AssignOnViewSettingValidator>()

    private val producer = ProductPageSettingsToAssignOnViewProducer(
        assignOnViewSettingValidator = assignOnViewSettingValidator,
    )

    private val productToken: Token<PRODUCT> = Token.generate()

    @BeforeEach
    fun setUp() {
        every { assignOnViewSettingValidator.getValidatedSettingNames(any(), any()) } returns listOf()
    }

    // Stubbing the validator on the exact collection the producer should hand it means a producer that
    // collected a different set of settings leaves the call unstubbed and fails.
    @Test
    fun `collects the swatch setting for validation`() {
        every {
            assignOnViewSettingValidator.getValidatedSettingNames(
                productToken,
                listOf(
                    SMART_AUTOMATED_SWATCHES_XP_251031,
                ),
            )
        } returns listOf(
            SMART_AUTOMATED_SWATCHES_XP_251031.name,
        )

        val result = getSettingsToAssign(
            autoSwatchAssignmentSetting = mapOf(
                productToken to AutoSwatchAssignmentSetting(SMART_AUTOMATED_SWATCHES_XP_251031),
            ),
        )

        assertThat(result).containsExactlyInAnyOrder(
            SMART_AUTOMATED_SWATCHES_XP_251031.name,
        )
    }

    @Test
    fun `passes the content suggestion experiments through to validation`() {
        every {
            assignOnViewSettingValidator.getValidatedSettingNames(
                productToken,
                listOf(ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902),
            )
        } returns listOf(ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902.name)

        val result = getSettingsToAssign(
            listingQualitySettingsToAssign = ListingQualitySettingsToAssign(
                listOf(ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902),
            ),
        )

        assertThat(result).containsExactly(ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902.name)
    }

    @Test
    fun `passes the suggested orders experiment through to validation when the section would show`() {
        every {
            assignOnViewSettingValidator.getValidatedSettingNames(
                productToken,
                listOf(PDP_VARIANT_ON_PDP_UPSELLS_261020),
            )
        } returns listOf(PDP_VARIANT_ON_PDP_UPSELLS_261020.name)

        val result = getSettingsToAssign(
            suggestedOrdersSectionOutput = SuggestedOrdersSectionOutput(
                section = null,
                settingToAssign = PDP_VARIANT_ON_PDP_UPSELLS_261020,
            ),
        )

        assertThat(result).containsExactly(PDP_VARIANT_ON_PDP_UPSELLS_261020.name)
    }

    @Test
    fun `does not record a suggested orders experiment when the section would not show`() {
        every {
            assignOnViewSettingValidator.getValidatedSettingNames(
                productToken,
                listOf(PDP_VARIANT_ON_PDP_UPSELLS_261020),
            )
        } returns listOf(PDP_VARIANT_ON_PDP_UPSELLS_261020.name)

        val result = getSettingsToAssign(suggestedOrdersSectionOutput = SuggestedOrdersSectionOutput.NONE)

        assertThat(result).isEmpty()
    }

    // BadgeLimiter stops accumulating xpSettings once a badge fills the slot, so an experiment on a badge
    // that only a restricted slot fetch surfaces is absent from the shared list.
    @Test
    fun `records badge exposures that only the header tag slots surface`() {
        val result = getSettingsToAssign(
            badgeList = BadgeList(badgeXpSettings = listOf("SHARED_LIST_XP")),
            badgeSlots = ProductHeaderTagBadgeSlots(
                demandSignals = BadgeList(badgeXpSettings = listOf("DEMAND_SIGNAL_XP")),
                previouslyOrdered = BadgeList(badgeXpSettings = listOf("PREVIOUSLY_ORDERED_XP")),
            ),
        )

        assertThat(result).contains("SHARED_LIST_XP", "DEMAND_SIGNAL_XP", "PREVIOUSLY_ORDERED_XP")
    }

    @Test
    fun `records no slot badge exposures when the header tag slots are empty`() {
        val result = getSettingsToAssign(
            badgeList = BadgeList(badgeXpSettings = listOf("SHARED_LIST_XP")),
            badgeSlots = ProductHeaderTagBadgeSlots.EMPTY,
        )

        assertThat(result).containsExactly("SHARED_LIST_XP")
    }

    @Test
    fun `records both badge exposures for an option with an MSRP verification`() {
        val result = getSettingsToAssign(verifiedExternalPrices = verifiedPricesFor(MSRP_VERIFICATION))

        assertThat(result).contains(VERIFIED_PRICE_BADGE_XP_260601.name, VERIFIED_PRICE_BADGE_REDESIGN_XP_261013.name)
    }

    @Test
    fun `records only the redesign badge exposure for an option with a WSP verification`() {
        val result = getSettingsToAssign(verifiedExternalPrices = verifiedPricesFor(WSP_VERIFICATION))

        assertThat(result).contains(VERIFIED_PRICE_BADGE_REDESIGN_XP_261013.name)
        assertThat(result).doesNotContain(VERIFIED_PRICE_BADGE_XP_260601.name)
    }

    @Test
    fun `records both badge exposures for an option verified on both prices`() {
        val result = getSettingsToAssign(
            verifiedExternalPrices = verifiedPricesFor(MSRP_VERIFICATION, WSP_VERIFICATION),
        )

        assertThat(result).contains(VERIFIED_PRICE_BADGE_XP_260601.name, VERIFIED_PRICE_BADGE_REDESIGN_XP_261013.name)
    }

    @Test
    fun `records no verified price badge exposure when no verification is on file`() {
        val result = getSettingsToAssign(
            verifiedExternalPrices = VerifiedExternalPricesByOptionToken(mapOf()),
        )

        assertThat(result).doesNotContain(
            VERIFIED_PRICE_BADGE_XP_260601.name,
            VERIFIED_PRICE_BADGE_REDESIGN_XP_261013.name,
        )
    }

    private fun verifiedPricesFor(
        vararg verifications: VerifiedExternalPrice,
    ): VerifiedExternalPricesByOptionToken {
        return VerifiedExternalPricesByOptionToken(
            mapOf(Token.generate<PRODUCT_OPTION>() to verifications.toList()),
        )
    }

    private fun getSettingsToAssign(
        badgeList: BadgeList? = null,
        badgeSlots: ProductHeaderTagBadgeSlots = ProductHeaderTagBadgeSlots.EMPTY,
        autoSwatchAssignmentSetting: Map<Token<PRODUCT>, AutoSwatchAssignmentSetting> = mapOf(),
        verifiedExternalPrices: VerifiedExternalPricesByOptionToken = VerifiedExternalPricesByOptionToken(mapOf()),
        suggestedOrdersSectionOutput: SuggestedOrdersSectionOutput = SuggestedOrdersSectionOutput.NONE,
        listingQualitySettingsToAssign: ListingQualitySettingsToAssign = ListingQualitySettingsToAssign(listOf()),
    ): Set<String> {
        return producer.produces(
            productToken = productToken,
            badgeList = badgeList,
            badgeSlots = badgeSlots,
            autoSwatchAssignmentSetting = autoSwatchAssignmentSetting,
            verifiedExternalPrices = verifiedExternalPrices,
            suggestedOrdersSectionOutput = suggestedOrdersSectionOutput,
            listingQualitySettingsToAssign = listingQualitySettingsToAssign,
        ).settingNames
    }
}
