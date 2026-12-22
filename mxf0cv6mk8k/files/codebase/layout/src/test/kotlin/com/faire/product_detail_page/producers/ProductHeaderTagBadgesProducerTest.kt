package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.badges.BadgeStyle
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proto.layout.shared.HeaderTag
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductHeaderTagBadgesProducerTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()

    private val producer = ProductHeaderTagBadgesProducer(
        stringTranslator = stringTranslator,
        settings = settings,
    )

    private val testRetailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val product = LayoutProduct(token = Token.generate<PRODUCT>().id, brandToken = brandToken.id)

    @BeforeEach
    fun setUp() {
        stubRedesignEnabled(true)
        every { stringTranslator.get("pdp.header_tag.final_sale") } returns "Final sale"
        every { stringTranslator.get("pdp.header_tag.exclusivity_available") } returns "Exclusivity available"
    }

    @Test
    fun `returns empty when session has no retailer token`() {
        val sessionWithoutRetailer = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(produces(sessionData = sessionWithoutRetailer, product = productWithNonReturnableReason()))
            .isEmpty()
    }

    @Test
    fun `returns empty when PDP_INFO_HIERARCHY_REDESIGN_ATF_260810 is off`() {
        stubRedesignEnabled(false)

        val result = produces(
            product = productWithNonReturnableReason(),
            exclusivityState = State.AVAILABLE,
            badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller")),
            promoMessages = listOf(marketPromo("20% off")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `final sale - tag is returned when nonReturnableReason is non-null`() {
        val tag = produces(product = productWithNonReturnableReason()).single()

        assertThat(tag.icon).isNull()
        with(tag.label!!.segments.single()) {
            assertThat(content).isEqualTo("Final sale")
            assertThat(textColor!!.slateColor).isEqualTo(Color.MESSAGE_TEXT_SALE)
            assertThat(decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `final sale - no tag when nonReturnableReason is null`() {
        assertThat(produces(product = product.copy(nonReturnableReason = null))).isEmpty()
    }

    @Test
    fun `demand signals - no tag when badgeList is null or empty`() {
        assertThat(produces(badgeList = null)).isEmpty()
        assertThat(produces(badgeList = BadgeList())).isEmpty()
    }

    @Test
    fun `demand signals - no tag when all badges are non-displayable`() {
        val badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller", displayToUser = false))

        assertThat(produces(badgeList = badgeList)).isEmpty()
    }

    @Test
    fun `demand signals - no tag when only non-demand-signal badges are present`() {
        assertThat(produces(badgeList = badgesOf(badge(Badge.BadgeType.SHOWROOM, "Showroom")))).isEmpty()
    }

    @Test
    fun `demand signals - a single demand signal badge produces a tag from its message`() {
        val tag = produces(badgeList = badgesOf(badge(Badge.BadgeType.NEW_BADGE, "New"))).single()

        assertThat(tag.label!!.segments.single().content).isEqualTo("New")
        assertThat(tag.icon).isNull()
    }

    @Test
    fun `demand signals - TRENDING_V2 wins over NEW_BADGE and BRAND_BESTSELLER`() {
        val badgeList = badgesOf(
            badge(Badge.BadgeType.NEW_BADGE, "New"),
            badge(Badge.BadgeType.BRAND_BESTSELLER, "Bestseller"),
            badge(Badge.BadgeType.TRENDING_V2, "Trending"),
        )

        assertThat(contentsOf(produces(badgeList = badgeList))).containsExactly("Trending")
    }

    @Test
    fun `demand signals - FAIRE_BESTSELLER and SHOPIFY_BESTSELLER win over TRENDING_V2`() {
        listOf(Badge.BadgeType.FAIRE_BESTSELLER, Badge.BadgeType.SHOPIFY_BESTSELLER).forEach { type ->
            val badgeList = badgesOf(
                badge(Badge.BadgeType.TRENDING_V2, "Trending"),
                badge(type, "Bestseller"),
            )

            assertThat(contentsOf(produces(badgeList = badgeList))).containsExactly("Bestseller")
        }
    }

    @Test
    fun `demand signals - canonical type priorities are used instead of badge payload priorities`() {
        val badgeList = badgesOf(
            badge(Badge.BadgeType.NEW_BADGE, "New").copy(priority = 999),
            badge(Badge.BadgeType.TRENDING_V2, "Trending").copy(priority = 1),
        )

        assertThat(contentsOf(produces(badgeList = badgeList))).containsExactly("Trending")
    }

    @Test
    fun `demand signals - PRODUCT_SALES_INSIGHT wins over bestseller and new`() {
        val badgeList = badgesOf(
            badge(Badge.BadgeType.NEW_BADGE, "New"),
            badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller"),
            badge(Badge.BadgeType.PRODUCT_SALES_INSIGHT, "Top 5% in home decor"),
        )

        assertThat(contentsOf(produces(badgeList = badgeList))).containsExactly("Top 5% in home decor")
    }

    @Test
    fun `demand signals - PRODUCT_SALES_INSIGHT link is copied onto the tag without CTA text`() {
        val link = PromoDisplayText.CtaNavigationAction(
            openLinkAction = PromoDisplayText.OpenLinkAction(ctaLink = "/top-reordered/home-decor/bath-body"),
        )
        val salesInsight = badge(Badge.BadgeType.PRODUCT_SALES_INSIGHT, "Top 5% in bath & body")
            .copy(ctaNavigationAction = link)

        val tag = produces(badgeList = badgesOf(salesInsight)).single()

        assertThat(tag.ctaNavigationAction).isEqualTo(link)
        assertThat(tag.ctaText).isNull()
        assertThat(tag.analyticsIdentifier).isEqualTo("product_sales_insight")
    }

    @Test
    fun `demand signals - responsiveBadgeMessage takes precedence over deprecated badgeMessage`() {
        val salesInsight = Badge(
            type = Badge.BadgeType.PRODUCT_SALES_INSIGHT,
            displayToUser = true,
            style = BadgeStyle(
                badgeMessage = "fallback",
                responsiveBadgeMessage = ResponsiveBadgeText(mobileAndAbove = "Top 1% in tabletop"),
            ),
        )

        assertThat(contentsOf(produces(badgeList = badgesOf(salesInsight)))).containsExactly("Top 1% in tabletop")
    }

    @Test
    fun `demand signals - no tag when winning badge has no message`() {
        val salesInsight = Badge(
            type = Badge.BadgeType.PRODUCT_SALES_INSIGHT,
            displayToUser = true,
            style = BadgeStyle(),
        )

        assertThat(produces(badgeList = badgesOf(salesInsight))).isEmpty()
    }

    @Test
    fun `exclusivity - tag is returned when the brand's state is AVAILABLE`() {
        val tag = produces(exclusivityState = State.AVAILABLE).single()

        assertThat(tag.icon).isNull()
        assertThat(tag.label!!.segments.single().content).isEqualTo("Exclusivity available")
    }

    @Test
    fun `exclusivity - no tag when the brand's state is not AVAILABLE`() {
        listOf(State.PENDING, State.ACTIVE, State.BLOCKED, State.NOT_AVAILABLE).forEach { state ->
            assertThat(produces(exclusivityState = state)).isEmpty()
        }
    }

    @Test
    fun `exclusivity - no tag when the brand has no state`() {
        assertThat(produces(exclusivityState = null)).isEmpty()
    }

    @Test
    fun `exclusivity - another brand's AVAILABLE state does not produce a tag`() {
        val result = producer.produces(
            product = product,
            sessionData = sessionWithRetailer(),
            brandToken = brandToken,
            exclusivityStates = mapOf(Token.generate<BRAND>() to State.AVAILABLE),
            badgeSlots = ProductHeaderTagBadgeSlots.EMPTY,
            promoMessages = listOf(),
            faireDirectIncentiveLabel = null,
            insiderIncentiveLabel = null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `previously ordered - tag is returned when a displayable PREVIOUSLY_ORDERED badge is present`() {
        val tag = produces(previouslyOrderedBadgeList = badgesOf(previouslyOrderedBadge())).single()

        assertThat(tag.icon).isNull()
        assertThat(tag.label!!.segments.single().content).isEqualTo("Previously ordered")
    }

    @Test
    fun `previously ordered - no tag when the PREVIOUSLY_ORDERED badge is not displayable`() {
        val badgeList = badgesOf(badge(Badge.BadgeType.PREVIOUSLY_ORDERED, "Previously ordered", displayToUser = false))

        assertThat(produces(previouslyOrderedBadgeList = badgeList)).isEmpty()
    }

    @Test
    fun `previously ordered - no tag when the slot is empty`() {
        assertThat(produces(previouslyOrderedBadgeList = null)).isEmpty()
        assertThat(produces(previouslyOrderedBadgeList = BadgeList())).isEmpty()
    }

    @Test
    fun `previously ordered - no tag when the badge carries no message`() {
        val badgeList = badgesOf(badge(Badge.BadgeType.PREVIOUSLY_ORDERED, message = null))

        assertThat(produces(previouslyOrderedBadgeList = badgeList)).isEmpty()
    }

    @Test
    fun `previously ordered - coexists with a demand signal because each slot is fetched separately`() {
        val result = produces(
            badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller")),
            previouslyOrderedBadgeList = badgesOf(previouslyOrderedBadge()),
        )

        assertThat(contentsOf(result)).containsExactly("Bestseller", "Previously ordered")
    }

    @Test
    fun `previously ordered - a demand signal in the previously ordered slot is ignored`() {
        val badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller"))

        assertThat(produces(previouslyOrderedBadgeList = badgeList)).isEmpty()
    }

    @Test
    fun `promo - Faire Direct incentive label is used verbatim with sale color`() {
        val tag = produces(faireDirectIncentiveLabel = "50% off (up to $100)").single()

        assertThat(tag.icon).isNull()
        with(tag.label!!.segments.single()) {
            assertThat(content).isEqualTo("50% off (up to $100)")
            assertThat(textColor!!.slateColor).isEqualTo(Color.MESSAGE_TEXT_SALE)
            assertThat(decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `promo - market promo text is used verbatim with sale color`() {
        val tag = produces(promoMessages = listOf(marketPromo("20% off your order"))).single()

        assertThat(tag.icon).isNull()
        with(tag.label!!.segments.single()) {
            assertThat(content).isEqualTo("20% off your order")
            assertThat(textColor!!.slateColor).isEqualTo(Color.MESSAGE_TEXT_SALE)
            assertThat(decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `promo - market promo wins over a brand promo`() {
        val result = produces(promoMessages = listOf(brandPromo("15% off your order"), marketPromo("Market: 20% off")))

        assertThat(contentsOf(result)).containsExactly("Market: 20% off")
    }

    @Test
    fun `promo - falls back to the brand promo when there is no market promo`() {
        val tag = produces(promoMessages = listOf(brandPromo("15% off your order"))).single()

        with(tag.label!!.segments.single()) {
            assertThat(content).isEqualTo("15% off your order")
            assertThat(textColor!!.slateColor).isEqualTo(Color.MESSAGE_TEXT_SALE)
        }
    }

    @Test
    fun `promo - volume pricing banner carries the volume discount icon and no sale color`() {
        val volumePricing = InformationMessage(
            type = InformationMessage.Type.VOLUME_PRICING,
            style = InformationMessage.Style.PROMO,
            text = "Save more by buying more",
        )

        val tag = produces(promoMessages = listOf(volumePricing)).single()

        assertThat(tag.icon!!.type).isEqualTo(FaireIcon.Type.VOLUME_BASED_DISCOUNT)
        with(tag.label!!.segments.single()) {
            assertThat(textColor).isNull()
            assertThat(decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `promo - messages whose type is not allowlisted are ignored`() {
        val result = produces(
            promoMessages = listOf(
                InformationMessage(style = InformationMessage.Style.PROMO, text = "Free international shipping"),
                InformationMessage(
                    type = InformationMessage.Type.INSIDER_UPSELL,
                    style = InformationMessage.Style.PROMO,
                    text = "Become an Insider",
                ),
                InformationMessage(style = InformationMessage.Style.REGULAR, text = "Regular banner"),
            ),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `promo - no tag when the selected promo has blank text`() {
        assertThat(produces(promoMessages = listOf(marketPromo("")))).isEmpty()
    }

    @Test
    fun `promo - Insider incentive carries the Insider key icon and Insider color`() {
        val tag = produces(insiderIncentiveLabel = "5% off").single()

        assertThat(tag.icon!!.type).isEqualTo(FaireIcon.Type.INSIDER_KEY)
        assertThat(tag.icon!!.colorToken).isEqualTo(ColorTokenKey.DECORATIVE_ICON_60)
        with(tag.label!!.segments.single()) {
            assertThat(content).isEqualTo("5% off")
            assertThat(textColor!!.slateColor).isEqualTo(Color.PROGRAM_TEXT_INSIDER)
            assertThat(decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `promo - Faire Direct incentive, market promo, and the Insider incentive all appear together`() {
        val result = produces(
            faireDirectIncentiveLabel = "50% off (up to $100)",
            promoMessages = listOf(marketPromo("Market: 20% off")),
            insiderIncentiveLabel = "5% off",
        )

        assertThat(contentsOf(result)).containsExactly("50% off (up to $100)", "Market: 20% off", "5% off")
    }

    @Test
    fun `all five tags are returned in the expected order when each signal fires`() {
        val result = produces(
            product = productWithNonReturnableReason(),
            exclusivityState = State.AVAILABLE,
            badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller")),
            previouslyOrderedBadgeList = badgesOf(previouslyOrderedBadge()),
            promoMessages = listOf(marketPromo("20% off")),
        )

        assertThat(contentsOf(result)).containsExactly(
            "20% off",
            "Final sale",
            "Bestseller",
            "Previously ordered",
            "Exclusivity available",
        )
        assertThat(result.flatMap { it.label!!.segments }).allSatisfy { segment ->
            assertThat(segment.decorators).containsExactly(RichTextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `non-firing signals are skipped while preserving the order of the rest`() {
        val result = produces(
            exclusivityState = State.AVAILABLE,
            badgeList = badgesOf(badge(Badge.BadgeType.FAIRE_BESTSELLER, "Bestseller")),
            promoMessages = listOf(marketPromo("20% off")),
        )

        assertThat(contentsOf(result)).containsExactly("20% off", "Bestseller", "Exclusivity available")
    }

    private fun produces(
        product: LayoutProduct = this.product,
        sessionData: SessionData = sessionWithRetailer(),
        exclusivityState: State? = null,
        badgeList: BadgeList? = null,
        previouslyOrderedBadgeList: BadgeList? = null,
        promoMessages: List<InformationMessage> = listOf(),
        faireDirectIncentiveLabel: String? = null,
        insiderIncentiveLabel: String? = null,
    ): List<HeaderTag> {
        return producer.produces(
            product = product,
            sessionData = sessionData,
            brandToken = brandToken,
            exclusivityStates = exclusivityState?.let { mapOf(brandToken to it) } ?: mapOf(),
            badgeSlots = ProductHeaderTagBadgeSlots(
                demandSignals = badgeList,
                previouslyOrdered = previouslyOrderedBadgeList,
            ),
            promoMessages = promoMessages,
            faireDirectIncentiveLabel = faireDirectIncentiveLabel,
            insiderIncentiveLabel = insiderIncentiveLabel,
        )
    }

    private fun contentsOf(tags: List<HeaderTag>): List<String?> = tags.map { it.label!!.segments.single().content }

    private fun stubRedesignEnabled(enabled: Boolean) {
        every { settings.get(any<RetailerSessionData>(), PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns enabled
    }

    private fun sessionWithRetailer(): SessionData = mockk<SessionData> {
        every { retailerToken } returns testRetailerToken
    }

    private fun productWithNonReturnableReason(): LayoutProduct =
        product.copy(nonReturnableReason = Product.NonReturnableReason.FOOD)

    private fun badgesOf(vararg badges: Badge): BadgeList = BadgeList(badges = badges.toList())

    private fun badge(type: Badge.BadgeType, message: String?, displayToUser: Boolean = true): Badge {
        return Badge(
            type = type,
            displayToUser = displayToUser,
            style = message?.let { BadgeStyle(badgeMessage = it) },
        )
    }

    private fun previouslyOrderedBadge(): Badge = badge(Badge.BadgeType.PREVIOUSLY_ORDERED, "Previously ordered")

    private fun marketPromo(text: String): InformationMessage = InformationMessage(
        type = InformationMessage.Type.MARKET_PROMO,
        style = InformationMessage.Style.PROMO,
        text = text,
    )

    private fun brandPromo(text: String): InformationMessage = InformationMessage(
        type = InformationMessage.Type.BRAND_PROMO,
        style = InformationMessage.Style.PROMO,
        text = text,
    )
}
