package com.faire.brand.banner

import com.faire.brand.BrandPageCondensedPromoBundle
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.CondensedNoActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.BRAND_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.FAIRE_FUNDED_PROMOTION
import com.faire.proto.data.PromoDisplayText.PromoType.INSIDER_UPSELL_LABEL
import com.faire.proto.data.Retailer
import com.faire.proto.data.Retailer.InsiderMembershipState.ACTIVE
import com.faire.proto.data.Retailer.InsiderMembershipState.ELIGIBLE
import com.faire.proto.data.Retailer.InsiderMembershipState.NOT_ELIGIBLE
import com.faire.proto.data.Retailer.InsiderMembershipState.UNPAID
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerBrandPromoProducerTest {
    private val insiderMembershipStateService: CoreInsiderMembershipStateService = mockk()
    private val settings: Settings = mockk()

    private val producer = BrandViewBannerBrandPromoProducer(
        settings = settings,
        insiderMembershipStateService = insiderMembershipStateService,
    )

    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())

    private val insiderUpsellInfo: PromoDisplayInfo = CondensedNoActionDisplayInfo(
        title = "Become an Insider",
        type = INSIDER_UPSELL_LABEL,
        icon = FaireIcon(type = FaireIcon.Type.TYPE_UNKNOWN),
    )
    private val brandPromotionInfo: PromoDisplayInfo = CondensedNoActionDisplayInfo(
        title = "20% off your first order",
        type = BRAND_PROMOTION,
        icon = FaireIcon(type = FaireIcon.Type.TYPE_UNKNOWN),
    )
    private val faireFundedInfo: PromoDisplayInfo = CondensedNoActionDisplayInfo(
        title = "Free shipping on opening order",
        type = FAIRE_FUNDED_PROMOTION,
        icon = FaireIcon(type = FaireIcon.Type.TYPE_UNKNOWN),
    )

    private val promoBundle = BrandPageCondensedPromoBundle(
        condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
            promoDisplayInfos = listOf(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo),
            evergreenFreeShippingDisplayInfo = null,
        ),
        guaranteedFreeShippingBanner = null,
    )

    @Test
    fun `drops INSIDER_UPSELL_LABEL infos when retailer is in an eligible upsell membership state`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns ELIGIBLE

        val result = producer.produce(
            sessionData = FakeRetailerSessionData(Token.generate()),
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(brandPromotionInfo, faireFundedInfo)
        assertThat(result).doesNotContain(insiderUpsellInfo)
    }

    @Test
    fun `drops INSIDER_UPSELL_LABEL infos when retailer is unpaid with revamp experiment enabled`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns UNPAID
        every { settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) } returns true

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(brandPromotionInfo, faireFundedInfo)
        assertThat(result).doesNotContain(insiderUpsellInfo)
    }

    @Test
    fun `keeps all infos when retailer is in a non-eligible state and not unpaid with revamp`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns ACTIVE

        val result = producer.produce(
            sessionData = FakeRetailerSessionData(Token.generate()),
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo)
    }

    @Test
    fun `keeps all infos when retailer is unpaid but revamp experiment is disabled`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns UNPAID
        every { settings.get(retailerSessionData, INSIDER_UNPAID_EXPERIENCE_REVAMP_XP_260310) } returns false

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo)
    }

    @Test
    fun `keeps all infos when retailer is unpaid but session is not a retailer session`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns UNPAID

        val result = producer.produce(
            sessionData = FakeLoggedOutSessionData,
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo)
    }

    @Test
    fun `keeps all infos when retailer is null so membership state is unknown`() {
        val result = producer.produce(
            sessionData = FakeLoggedOutSessionData,
            retailer = null,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo)
    }

    @Test
    fun `drops insider-typed infos when the free-shipping dedup suppresses the insider card`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns ACTIVE

        val result = producer.produce(
            sessionData = FakeRetailerSessionData(Token.generate()),
            retailer = retailer,
            promoBundle = promoBundle.copy(suppressInsiderCard = true),
        )

        assertThat(result).containsExactly(brandPromotionInfo, faireFundedInfo)
        assertThat(result).doesNotContain(insiderUpsellInfo)
    }

    @Test
    fun `keeps insider-typed infos when the free-shipping dedup does not suppress the insider card`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns ACTIVE

        val result = producer.produce(
            sessionData = FakeRetailerSessionData(Token.generate()),
            retailer = retailer,
            promoBundle = promoBundle,
        )

        assertThat(result).containsExactly(insiderUpsellInfo, brandPromotionInfo, faireFundedInfo)
    }

    @Test
    fun `records palette swap assignment once per request when treatment promo cards are returned for holdout retailer`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        var assignmentCount = 0
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns NOT_ELIGIBLE
        every { settings.getAndRecordAssignment(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } answers {
            assignmentCount++
            true
        }
        val treatmentIcon = FaireIcon(
            type = FaireIcon.Type.BOOKMARK_TAG,
            colorToken = ColorTokenKey.CORE_ICON_PRIMARY,
            backgroundColorToken = ColorTokenKey.PROGRAM_SURFACE_PROMOTION_SECONDARY,
        )
        val treatmentBundle = BrandPageCondensedPromoBundle(
            condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
                promoDisplayInfos = listOf(
                    CondensedNoActionDisplayInfo(
                        title = "Promo 1",
                        type = BRAND_PROMOTION,
                        icon = treatmentIcon,
                        hasPaletteSwapPromoCardIcon = true,
                    ),
                    CondensedNoActionDisplayInfo(
                        title = "Promo 2",
                        type = FAIRE_FUNDED_PROMOTION,
                        icon = treatmentIcon,
                        hasPaletteSwapPromoCardIcon = true,
                    ),
                ),
                evergreenFreeShippingDisplayInfo = null,
            ),
            guaranteedFreeShippingBanner = null,
        )

        producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = treatmentBundle,
        )

        assertThat(assignmentCount).isEqualTo(1)
    }

    @Test
    fun `records palette swap assignment once per request when control promo cards are returned`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        var assignmentCount = 0
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns NOT_ELIGIBLE
        every { settings.getAndRecordAssignment(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } answers {
            assignmentCount++
            false
        }
        val controlIcon = FaireIcon(
            type = FaireIcon.Type.BOOKMARK_TAG,
            colorToken = ColorTokenKey.DECORATIVE_ICON_30,
            backgroundColorToken = ColorTokenKey.DECORATIVE_TINT_30,
        )
        val controlBundle = BrandPageCondensedPromoBundle(
            condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
                promoDisplayInfos = listOf(
                    CondensedNoActionDisplayInfo(
                        title = "Promo 1",
                        type = BRAND_PROMOTION,
                        icon = controlIcon,
                        hasPaletteSwapPromoCardIcon = true,
                    ),
                    CondensedNoActionDisplayInfo(
                        title = "Promo 2",
                        type = FAIRE_FUNDED_PROMOTION,
                        icon = controlIcon,
                        hasPaletteSwapPromoCardIcon = true,
                    ),
                ),
                evergreenFreeShippingDisplayInfo = null,
            ),
            guaranteedFreeShippingBanner = null,
        )

        producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = controlBundle,
        )

        assertThat(assignmentCount).isEqualTo(1)
    }

    @Test
    fun `does not record palette swap assignment for mobile market event fallback using DECORATIVE_TINT_30`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns NOT_ELIGIBLE
        val marketFallbackIcon = FaireIcon(
            type = FaireIcon.Type.FAIRE_SUMMER_MARKET,
            colorToken = ColorTokenKey.CORE_BADGE_ICON_MARKET,
            backgroundColorToken = ColorTokenKey.DECORATIVE_TINT_30,
        )
        val marketFallbackBundle = BrandPageCondensedPromoBundle(
            condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
                promoDisplayInfos = listOf(
                    CondensedNoActionDisplayInfo(
                        title = "Faire Market",
                        type = BRAND_PROMOTION,
                        icon = marketFallbackIcon,
                        hasPaletteSwapPromoCardIcon = false,
                    ),
                ),
                evergreenFreeShippingDisplayInfo = null,
            ),
            guaranteedFreeShippingBanner = null,
        )

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = marketFallbackBundle,
        )

        assertThat(result).hasSize(1)
    }

    @Test
    fun `does not record palette swap assignment when no promo cards are returned`() {
        val retailer = Retailer(token = Token.generate<RETAILER>().id)
        every { insiderMembershipStateService.getInsiderMembershipStateForRetailer(retailer) } returns NOT_ELIGIBLE
        val emptyBundle = BrandPageCondensedPromoBundle(
            condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
                promoDisplayInfos = listOf(),
                evergreenFreeShippingDisplayInfo = null,
            ),
            guaranteedFreeShippingBanner = null,
        )

        val result = producer.produce(
            sessionData = retailerSessionData,
            retailer = retailer,
            promoBundle = emptyBundle,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `does not record palette swap assignment for logged-out session`() {
        val treatmentIcon = FaireIcon(
            type = FaireIcon.Type.BOOKMARK_TAG,
            colorToken = ColorTokenKey.CORE_ICON_PRIMARY,
            backgroundColorToken = ColorTokenKey.PROGRAM_SURFACE_PROMOTION_SECONDARY,
        )
        val treatmentBundle = BrandPageCondensedPromoBundle(
            condensedResults = BrandPromoStringCalculator.BrandPromoDisplayResults(
                promoDisplayInfos = listOf(
                    CondensedNoActionDisplayInfo(
                        title = "Promo 1",
                        type = BRAND_PROMOTION,
                        icon = treatmentIcon,
                        hasPaletteSwapPromoCardIcon = true,
                    ),
                ),
                evergreenFreeShippingDisplayInfo = null,
            ),
            guaranteedFreeShippingBanner = null,
        )

        val result = producer.produce(
            sessionData = FakeLoggedOutSessionData,
            retailer = null,
            promoBundle = treatmentBundle,
        )

        assertThat(result).hasSize(1)
    }
}
