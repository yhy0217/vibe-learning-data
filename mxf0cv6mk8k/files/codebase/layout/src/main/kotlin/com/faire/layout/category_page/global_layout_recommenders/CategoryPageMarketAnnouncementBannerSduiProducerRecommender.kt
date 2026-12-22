package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.common.DateTimes
import com.faire.common.getDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMarketAnnouncementBannerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Spacing
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val BUTTON_KEY = "layout.category_page.market_announcement_banner.button"
private const val FINAL_DAY_TAGLINE_KEY = "layout.category_page.market_announcement_banner.final_day_tagline"
private const val INSIDER_DAY_TAGLINE_KEY = "layout.category_page.market_announcement_banner.insider_day_tagline"
private const val MARKET_DISCLAIMER_KEY = "layout.category_page.market_announcement_banner.market_disclaimer"
private const val MARKET_MOBILE_TAGLINE_KEY = "layout.category_page.market_announcement_banner.market_mobile_tagline"
private const val MARKET_TAGLINE_KEY = "layout.category_page.market_announcement_banner.market_tagline"
private const val MARKET_TITLE_KEY = "layout.category_page.market_announcement_banner.market_title"
private const val PREMARKET_DISCLAIMER_KEY = "layout.category_page.market_announcement_banner.premarket_disclaimer"
private const val PREMARKET_INSIDER_TAGLINE_KEY = "layout.category_page.market_announcement_banner.premarket_insider_tagline"
private const val PREMARKET_TAGLINE_KEY = "layout.category_page.market_announcement_banner.premarket_tagline"
private const val PREMARKET_TITLE_KEY = "layout.category_page.market_announcement_banner.premarket_title"

private const val DESKTOP_TOP_IMAGE_URL =
    "https://cdn.faire.com/fastly/eaf2fe9b00586edee669285411b4f336e08c7c715929a6452d0e7301f65db141.png"
private const val PRIMARY_IMAGE_URL =
    "https://cdn.faire.com/fastly/ff556581bcdf50b3678b256a6dccd0b57e8d263495cc2d4b72156cd32a1f5d4c.png"

private data class MarketAnnouncementBannerCopy(
    val tagline: String,
    val mobileTagline: String,
    val showInsiderKeyIcon: Boolean,
    val title: String,
    val disclaimer: String,
    val button: String,
)

@Singleton
@TagProductArea(ProductArea.MARKETS)
internal class CategoryPageMarketAnnouncementBannerSduiProducerRecommender @Inject internal constructor(
    private val promotionalEventsService: PromotionalEventsService,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
    private val clock: Clock,
) : ComponentProducerRecommender<CategoryPageMarketAnnouncementBannerSduiData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.platform == LayoutElement.Platform.APP) return@produced null
            if (context.convertToLegacyLayoutElementComponents) return@produced null
            if (context.secondaryIdentifier?.substringBefore("|") != ALL_BRANDS) return@produced null
            val retailer = context.retailer ?: return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null

            val featuredPromotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(
                TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
            ) ?: return@produced null
            val promotionalEvent = featuredPromotionalEvent.promotionalEvent ?: return@produced null
            val promotionalEventKey = promotionalEvent.key ?: return@produced null
            val startTime = promotionalEvent.startTime?.getDateTime() ?: return@produced null
            val endTime = promotionalEvent.endTime?.getDateTime() ?: return@produced null

            val insiderMembershipState = insiderMembershipStateService.getInsiderMembershipState(
                retailerToken = retailerToken,
                latestMembershipState = retailer.latestMembershipState,
            )
            val variant = MarketAnnouncementBannerVariantResolver.resolve(
                phase = featuredPromotionalEvent.currentPhase,
                insiderMembershipState = insiderMembershipState,
                startTime = startTime,
                endTime = endTime,
                now = clock.currentDateTime(),
            ) ?: return@produced null

            CategoryPageMarketAnnouncementBannerSduiData(
                recommenderClassName = getRecommenderClassName(),
                onClickEventName = OnClickEventNames.CATEGORY_PAGE_MARKET_ANNOUNCEMENT_BANNER,
                variant = variant,
                promotionalEventKey = promotionalEventKey,
                startTime = startTime,
                endTime = endTime,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageMarketAnnouncementBannerSduiData,
        batch: TileBatch,
    ): List<Component> {
        val copy = buildCopy(data)
        return listOf(
            SDUIMarketAnnouncementBannerFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(
                        horizontalSpacing = Spacing.SPACING_NONE,
                    ),
                ),
                title = copy.title,
                mobileTagline = copy.mobileTagline,
                tabletTagline = copy.tagline,
                taglineIcon = if (copy.showInsiderKeyIcon) {
                    SDUIIconFactory.createSDUIIcon(faireIcon = FaireIcon(type = FaireIcon.Type.INSIDER_KEY))
                } else {
                    null
                },
                disclaimer = copy.disclaimer,
                cta = SDUIMarketAnnouncementBannerFactory.CtaSpec(
                    label = copy.button,
                    onClick = listOf(
                        Action(
                            navigate = NavigateAction(
                                link = "/markets/${data.promotionalEventKey}/all-specials/my-market-list",
                            ),
                        ),
                    ),
                ),
                logoImageUrl = DESKTOP_TOP_IMAGE_URL,
                illustrationImageUrl = PRIMARY_IMAGE_URL,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = OnClickEventNames.CATEGORY_PAGE_MARKET_ANNOUNCEMENT_BANNER,
                    componentInstanceIdentifier = null,
                    requiredForPageLoadAnalytics = false,
                    requestId = context.requestId,
                ),
            ),
        )
    }

    private fun buildCopy(data: CategoryPageMarketAnnouncementBannerSduiData): MarketAnnouncementBannerCopy {
        val button = stringTranslator.get(BUTTON_KEY)
        return when (val variant = data.variant) {
            is MarketAnnouncementBannerVariant.PreMarket -> {
                val tagline = stringTranslator.get(
                    if (variant.showInsiderTagline) PREMARKET_INSIDER_TAGLINE_KEY else PREMARKET_TAGLINE_KEY,
                    dateFormatter.format(data.startTime.toDateTime(DateTimes.EASTERN_TIMEZONE), FaireDateFormat.MONTH_ONLY),
                    dateFormatter.formatMarketsDayOfMonth(data.startTime),
                    dateFormatter.formatMarketsDayOfMonth(data.endTime),
                )
                MarketAnnouncementBannerCopy(
                    tagline = tagline,
                    mobileTagline = tagline,
                    showInsiderKeyIcon = variant.showInsiderTagline,
                    title = stringTranslator.get(PREMARKET_TITLE_KEY),
                    disclaimer = stringTranslator.get(PREMARKET_DISCLAIMER_KEY),
                    button = button,
                )
            }
            MarketAnnouncementBannerVariant.InsiderDay -> {
                val tagline = stringTranslator.get(INSIDER_DAY_TAGLINE_KEY)
                buildMarketCopy(tagline = tagline, mobileTagline = tagline, showInsiderKeyIcon = true, button = button)
            }
            is MarketAnnouncementBannerVariant.ShowtimeDay -> buildMarketCopy(
                tagline = stringTranslator.get(MARKET_TAGLINE_KEY, variant.dayNumber),
                mobileTagline = stringTranslator.get(MARKET_MOBILE_TAGLINE_KEY, variant.dayNumber),
                showInsiderKeyIcon = false,
                button = button,
            )
            MarketAnnouncementBannerVariant.FinalDay -> {
                val tagline = stringTranslator.get(FINAL_DAY_TAGLINE_KEY)
                buildMarketCopy(tagline = tagline, mobileTagline = tagline, showInsiderKeyIcon = false, button = button)
            }
        }
    }

    private fun buildMarketCopy(
        tagline: String,
        mobileTagline: String,
        showInsiderKeyIcon: Boolean,
        button: String,
    ): MarketAnnouncementBannerCopy = MarketAnnouncementBannerCopy(
        tagline = tagline,
        mobileTagline = mobileTagline,
        showInsiderKeyIcon = showInsiderKeyIcon,
        title = stringTranslator.get(MARKET_TITLE_KEY),
        disclaimer = stringTranslator.get(MARKET_DISCLAIMER_KEY),
        button = button,
    )
}

internal data class CategoryPageMarketAnnouncementBannerSduiData(
    override val recommenderClassName: String,
    override val onClickEventName: String?,
    val variant: MarketAnnouncementBannerVariant,
    val promotionalEventKey: String,
    val startTime: DateTime,
    val endTime: DateTime,
) : RecommenderData {
    override val identifier: String? = null
    override val type: ComponentType? = ComponentType.MARKET_ANNOUNCEMENT_BANNER
}
