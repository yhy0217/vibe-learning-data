package com.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.localization.StringTranslator
import com.faire.proto.data.Address
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageFreeShippingDataFetcherIconTest {
    private val settings = mockk<Settings>(relaxed = true)
    private val retailer = Retailer(token = "r_test")
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider> {
        every { get() } returns retailerSessionData
    }
    private val stringTranslator = mockk<StringTranslator> {
        every { get("brand_view.guaranteed_free_shipping_threshold.short_title", "$200") } returns "Free shipping $200+"
    }
    private val fetcher = BrandPageFreeShippingDataFetcher(
        sessionDataProvider = sessionDataProvider,
        settings = settings,
        faireDirectBenefitsFetcher = mockk(relaxed = true),
        shippingAddressResolver = mockk(relaxed = true),
        brandShippingZoneFetcher = mockk(relaxed = true),
        brandPromoCollectionFetcher = mockk(relaxed = true),
        lowestTierFreeShippingPromoFetcher = mockk(relaxed = true),
        moneyChanger = mockk(relaxed = true),
        userSessionCurrencyProvider = mockk(relaxed = true),
        moneyFormatter = mockk(relaxed = true),
        stringTranslator = stringTranslator,
        insiderMembershipStateService = mockk(relaxed = true),
    )

    private val freeShippingInfo = BrandPageFreeShippingInfo(
        freeShippingThreshold = "$200",
        shippingAddress = Address(),
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(EXCLUDE_GFS_FROM_FREE_SHIPPING_DEDUP_261020) } returns true
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns false
    }

    @Test
    fun `emits PROGRAM_SURFACE_PROMOTION_SECONDARY circle background in treatment`() {
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns true

        val card = fetcher.getGuaranteedFreeShippingPromoCard(
            retailer = retailer,
            freeShippingInfo = freeShippingInfo,
            insiderBrandBenefit = null,
        )

        assertThat(card?.hasPaletteSwapPromoCardIcon).isTrue()
        assertThat(card?.toPromoDisplayText()?.icon).isEqualTo(
            FaireIcon(
                type = FaireIcon.Type.BOOKMARK_TAG,
                colorToken = ColorTokenKey.CORE_ICON_PRIMARY,
                backgroundColorToken = ColorTokenKey.PROGRAM_SURFACE_PROMOTION_SECONDARY,
            ),
        )
    }

    @Test
    fun `keeps DECORATIVE_TINT_30 circle background in control`() {
        val card = fetcher.getGuaranteedFreeShippingPromoCard(
            retailer = retailer,
            freeShippingInfo = freeShippingInfo,
            insiderBrandBenefit = null,
        )

        assertThat(card?.hasPaletteSwapPromoCardIcon).isTrue()
        assertThat(card?.toPromoDisplayText()?.icon).isEqualTo(
            FaireIcon(
                type = FaireIcon.Type.BOOKMARK_TAG,
                colorToken = ColorTokenKey.DECORATIVE_ICON_30,
                backgroundColorToken = ColorTokenKey.DECORATIVE_TINT_30,
            ),
        )
    }
}
