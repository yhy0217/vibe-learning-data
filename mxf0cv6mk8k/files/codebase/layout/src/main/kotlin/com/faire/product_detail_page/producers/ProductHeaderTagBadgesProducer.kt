package com.faire.product_detail_page.producers

import com.faire.badges.ProductBadgeConstants.DEFAULT_BADGE_PRIORITIES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.localization.StringTranslator
import com.faire.pdp.producers.ProductHeaderTagBadgeSections.DEMAND_SIGNAL_BADGE_TYPES
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.FaireDirectIncentiveBadgeLabel
import com.faire.product_detail_page.producers.qualifiers.InsiderIncentiveBadgeLabel
import com.faire.product_detail_page.producers.qualifiers.ProductPromoMessages
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.ServerColor
import com.faire.proto.data.TextStyleType
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proto.layout.shared.HeaderTag
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.proto.layout.shared.RichTextSegment
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Promo types eligible to render as the header-tag promo badge. Brand discount promos are
// typed MARKET_PROMO (market event) or BRAND_PROMO (otherwise) by ProductPromoMessagesService;
// VOLUME_PRICING is the volume-discount promo.
private val PROMO_BADGE_TYPES = setOf(
    InformationMessage.Type.MARKET_PROMO,
    InformationMessage.Type.BRAND_PROMO,
    InformationMessage.Type.VOLUME_PRICING,
)

private val DEMAND_SIGNAL_BADGE_PRIORITIES = DEFAULT_BADGE_PRIORITIES
    .filterKeys { it in DEMAND_SIGNAL_BADGE_TYPES }

/**
 * Builds the PDP above-the-fold header tag badge row, ported from the monolith's producer of the same name.
 *
 * Two inputs are typed differently from the monolith, and neither changes what is read:
 *
 * - `product` is Layout's [LayoutProduct] rather than the monolith `Product`, because Layout's `WireCache`
 *   serves the replicated product as a [LayoutProduct]. The only field read is `nonReturnableReason`, which
 *   [LayoutProduct] carries unchanged.
 * - The monolith takes the single brand's `RetailerBrandExclusivityInformation`, which Layout does not have, and
 *   reads nothing from it but `state`. That `state` is `states[brandToken]` from the same state cascade that
 *   [ExclusivityAgreementStateProducerGraph] ports, so this looks the state up by `brandToken` instead, as
 *   [ProductExclusivityMessageProducer] does. When exclusivity computations are skipped, both graphs return an
 *   empty map, so the monolith's null information and the missing state here both mean "no tag".
 */
@Singleton
internal class ProductHeaderTagBadgesProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        product: LayoutProduct,
        sessionData: SessionData,
        brandToken: Token<BRAND>,
        exclusivityStates: Map<Token<BRAND>, State>,
        badgeSlots: ProductHeaderTagBadgeSlots,
        @ProductPromoMessages promoMessages: List<InformationMessage>,
        @FaireDirectIncentiveBadgeLabel faireDirectIncentiveLabel: String?,
        @InsiderIncentiveBadgeLabel insiderIncentiveLabel: String?,
    ): List<HeaderTag> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return listOf()
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return listOf()

        // The promo badges are special: Faire Direct incentive, brand/market/volume promo, and the
        // Insider discount all combine additively in the order-pricing engine (see
        // OrderBrandDiscountGenerator), so every one that applies gets its own badge -- see
        // promoBadges(). Every other category below returns at most one badge, in the stack rank order
        // set by the badge spec.
        // 1. Promos                    — see promoBadges()
        // 2. Final sale                — sourced from product.nonReturnableReason
        // 3. Demand signals            — one of: Top 5% in X, Bestseller, New
        // 4. Personalization           — previously ordered sourced from the PREVIOUSLY_ORDERED badge
        // 5. Competitive/local signals — exclusivity sourced from exclusivity service
        // Faire Source is deliberately absent: the Faire Source banner survives the redesign's banner
        // suppression (see RealProductPromoMessagesService), so a tag here double-attributes it.
        // Free returns is deliberately absent for the same reason: ProductInfoTextsProducer keeps sending
        // the free-returns message in the shipping and policies info texts under the redesign.

        return promoBadges(faireDirectIncentiveLabel, insiderIncentiveLabel, promoMessages) + listOfNotNull(
            finalSaleBadge(product),
            demandSignals(badgeSlots.demandSignals),
            previouslyOrdered(badgeSlots.previouslyOrdered),
            competitiveAndLocalSignals(exclusivityStates[brandToken]),
        )
    }

    /**
     * Every promo badge that applies. The Faire Direct first-order incentive, the selected brand/market
     * promo message (see [selectPromoMessage]), and an active member's Insider percentage discount all
     * combine additively at checkout, so each one that's present is rendered as its own badge rather
     * than picking a single "winner". The promo message text is already localized by
     * [com.faire.product_promo_messages.ProductPromoMessagesService], so it's used verbatim.
     */
    private fun promoBadges(
        faireDirectIncentiveLabel: String?,
        insiderIncentiveLabel: String?,
        promoMessages: List<InformationMessage>,
    ): List<HeaderTag> = listOfNotNull(
        faireDirectIncentiveLabel?.let { headerTagFromContent(it, textColor = Color.MESSAGE_TEXT_SALE) },
        selectPromoMessage(promoMessages)?.let { message ->
            // selectPromoMessage already filters out blank text, so text is guaranteed non-blank here.
            val content = message.text!!
            if (message.type == InformationMessage.Type.VOLUME_PRICING) {
                headerTagFromContent(content, icon = FaireIcon(type = FaireIcon.Type.VOLUME_BASED_DISCOUNT))
            } else {
                headerTagFromContent(content, textColor = Color.MESSAGE_TEXT_SALE)
            }
        },
        insiderIncentiveLabel?.let { label ->
            headerTagFromContent(
                label,
                textColor = Color.PROGRAM_TEXT_INSIDER,
                icon = FaireIcon(
                    type = FaireIcon.Type.INSIDER_KEY,
                    colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                ),
            )
        },
    )

    private fun selectPromoMessage(promoMessages: List<InformationMessage>): InformationMessage? {
        // Only an explicit allowlist of promo types becomes a header-tag badge. The market promo wins
        // when present (it replaces the inline promo line on the frontend); otherwise we take the first
        // allowlisted promo in service order. Everything else getProductPromoMessages can return --
        // insider upsells, Faire Source, and the international free-shipping / free-duties promos -- is
        // excluded here.
        // ProductPromoMessagesProducer requests these messages with hideBrandPromoFreeShipping=true,
        // so the allowlisted brand/market promos arrive with free shipping already stripped from their
        // text and cannot reintroduce a duplicate free-shipping badge.
        val marketPromo = promoMessages.firstOrNull {
            it.type == InformationMessage.Type.MARKET_PROMO && !it.text.isNullOrBlank()
        }
        if (marketPromo != null) return marketPromo

        return promoMessages.firstOrNull { message ->
            message.type in PROMO_BADGE_TYPES && !message.text.isNullOrBlank()
        }
    }

    private fun finalSaleBadge(product: LayoutProduct): HeaderTag? {
        if (product.nonReturnableReason == null) return null
        return headerTag(stringKey = "pdp.header_tag.final_sale", textColor = Color.MESSAGE_TEXT_SALE)
    }

    private fun demandSignals(badgeList: BadgeList?): HeaderTag? {
        if (badgeList == null) return null

        // Pick the highest-priority demand-signal badge that's displayable.
        // BadgesService has already filled in the localized message (including the
        // dynamic "Top X% in [category]" copy for PRODUCT_SALES_INSIGHT), so we
        // just reuse it as the header tag label.
        // Filtering on displayToUser no longer risks dropping a valid badge to a higher-priority badge
        // from another section, because ProductHeaderTagBadgeSlotsProducer fetches this slot with only
        // the demand-signal types. What remains suppressed is a badge whose experiment put this retailer
        // in the control group, which must stay hidden.
        val topBadge = badgeList.badges
            .filter { it.displayToUser ?: false }
            .filter { it.type in DEMAND_SIGNAL_BADGE_TYPES }
            .maxByOrNull { badge ->
                badge.type?.let { type -> DEMAND_SIGNAL_BADGE_PRIORITIES[type] } ?: Long.MIN_VALUE
            }
            ?: return null

        return headerTagFromBadge(topBadge)
    }

    /**
     * The retailer has previously ordered this product, sourced from the PREVIOUSLY_ORDERED badge
     * fetched for this slot by [ProductHeaderTagBadgeSlotsProducer]. Its label is the badge's own
     * localized message, so this row and the product tile badge share one copy.
     */
    private fun previouslyOrdered(badgeList: BadgeList?): HeaderTag? {
        if (badgeList == null) return null

        val badge = badgeList.badges.firstOrNull { badge ->
            badge.type == Badge.BadgeType.PREVIOUSLY_ORDERED && badge.displayToUser == true
        } ?: return null

        return headerTagFromBadge(badge)
    }

    private fun competitiveAndLocalSignals(exclusivityState: State?): HeaderTag? {
        if (exclusivityState != State.AVAILABLE) return null
        return headerTag(stringKey = "pdp.header_tag.exclusivity_available")
    }

    /**
     * A tag labelled with [badge]'s own message, which BadgesService has already localized -- including
     * the dynamic "Top X% in [category]" copy for PRODUCT_SALES_INSIGHT. Null when the badge carries no
     * message, since there would be nothing to render.
     */
    private fun headerTagFromBadge(badge: Badge): HeaderTag? {
        val message = badge.style?.responsiveBadgeMessage?.mobileAndAbove
            ?: badge.style?.badgeMessage
            ?: return null

        return headerTagFromContent(message, ctaNavigationAction = badge.ctaNavigationAction)
            .copy(analyticsIdentifier = badge.type?.name?.lowercase())
    }

    private fun headerTag(
        stringKey: String,
        textColor: Color? = null,
    ): HeaderTag = headerTagFromContent(stringTranslator.get(stringKey), textColor)

    private fun headerTagFromContent(
        content: String,
        textColor: Color? = null,
        icon: FaireIcon? = null,
        ctaNavigationAction: PromoDisplayText.CtaNavigationAction? = null,
    ): HeaderTag {
        val segment = RichTextSegment(
            content = content,
            type = TextStyleType.LABEL,
            decorators = listOf(RichTextDecorator.EMPHASIS),
            textColor = textColor?.let { ServerColor(slateColor = it) },
        )
        return HeaderTag(
            label = RichText(segments = listOf(segment)),
            icon = icon,
            ctaNavigationAction = ctaNavigationAction,
        )
    }
}
