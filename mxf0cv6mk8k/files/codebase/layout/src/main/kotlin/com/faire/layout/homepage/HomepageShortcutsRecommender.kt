package com.faire.layout.homepage

import com.faire.api.ApiException
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_261028
import com.faire.category.navigation.NavigationTreeSetting.CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.editDistanceLte
import com.faire.common.getDateTime
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.ImpressionsRecorder
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUISingleComponentCustomConvertibleRecommender
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RetailerLayoutRecommender
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.layout_enrichment.ShortcutImageFanTilePopulator.Companion.HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS
import com.faire.layout_compiler.layout_enrichment.ShortcutImageFanTilePopulator.Companion.INSIGHT_COUNT
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_BRAND_SALE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_NEW
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_PAGE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_PRODUCT_SALE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.COMPLETE_THE_CART
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.CUSTOM_CATEGORY
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.INSIDER_HUB
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.LOCAL_CATEGORY
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.SEARCH
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.TRENDS
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.ImageOrIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Membership
import com.faire.proto.data.QueryTransformationResult
import com.faire.proto.data.Sizing
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.category.EmbeddingRankedCategoryFetcher
import com.faire.recommendations.recommenders.category.PreScrapedCategoryFetcher
import com.faire.recommendations.recommenders.category.PreSignupCategoryFetcher
import com.faire.recommendations.recommenders.category.RecentlyEngagedCategoryFetcher
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_START_DATE
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderExperienceState.EVERGREEN
import com.faire.retailers.insider.InsiderExperienceState.TRIAL
import com.faire.retailers.insider.InsiderExperienceState.UNENROLLED
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.search.ProductsCatNavClient
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.SearchSource
import com.faire.seo.SeoAllowedKeywordValidator
import com.faire.settings.HomePageSetting.REMOVE_HP_WELCOME_MESSAGE_260309
import com.faire.settings.Settings
import com.squareup.wire.Message
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Days
import kotlin.reflect.KClass

private const val MAX_SHORTCUTS = 8
private const val MAX_SEARCHES = 2
private const val MAX_EDIT_DISTANCE = 5
private const val MAX_INSIGHTS = 3
private const val INSIDER_TITLE_ICON_TOKEN = "insider_title_icon:"

// while we only need 3 results, we could fetch duplicates.
private const val MAX_BRAND_INSIGHTS_PRE_RANKED_TO_FETCH = 5
private const val MAX_IMAGES_PER_SUGGESTION = 2

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)

private data class BrandInsightInfo(
    val token: String,
    val brandToken: Token<BRAND>,
    val insightType: InsightType,
)

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class HomepageShortcutsRecommender @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    @Named("category") private val genericCategoryRecommenderFactory: GenericRecommender.Factory<String>,
    private val multiUserTeamUtils: MultiUserTeamUtils,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val recentlyEngagedCategoryFetcherFactory: RecentlyEngagedCategoryFetcher.Factory,
    private val embeddingRankedCategoryFetcherFactory: EmbeddingRankedCategoryFetcher.Factory,
    private val preSignupCategoryFetcherFactory: PreSignupCategoryFetcher.Factory,
    private val preScrapedCategoryFetcherFactory: PreScrapedCategoryFetcher.Factory,
    private val clock: Clock,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val topSearchesForRetailer: TopSearchesForRetailer,
    private val searchProductsClient: SearchProductsClient,
    private val searchQueryProcessingClient: SearchQueryProcessingClient,
    private val productsCatNavClient: ProductsCatNavClient,
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
    private val streamingFeatureStore: StreamingFeatureStore,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val userFirstNameFetcher: UserFirstNameFetcher,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val seoAllowedKeywordValidator: SeoAllowedKeywordValidator,
) : RetailerLayoutRecommender(), SDUISingleComponentCustomConvertibleRecommender {

    override val config = RecommenderConfig(
        shuffleTokens = false,
    )

    @Trace
    override fun recommend(context: LayoutCalculatorContext, retailerToken: Token<RETAILER>): List<LayoutElement> {
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(context.retailer)
        return listOf(
            LayoutElement(
                tokens = getShortcutTokens(context, recommenderRetailer),
                retailerIdentifier = retailerToken.id,
                onClickEventName = HOMEPAGE_SHORTCUTS,
                type = LayoutElement.Type.TWO_ROW_IMAGE_FAN_TILE_CAROUSEL,
                styles = mapOf(),
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
                layoutElementDataAssignSettingsOnClientView = listOf(),
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val sessionData = sessionDataProvider.get()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) {
            return null
        }

        val rawInsiderState = context.retailer?.insiderExperienceState() ?: UNENROLLED
        val insiderState = if (rawInsiderState != UNENROLLED && !context.retailer.enrolledOnOrAfterNuxLaunch()) {
            UNENROLLED
        } else {
            rawInsiderState
        }

        val mainText = if (settings.getAndRecordAssignment(retailerSessionData, REMOVE_HP_WELCOME_MESSAGE_260309)) {
            null
        } else {
            getMainText(context.retailer!!, retailerSessionData, insiderState)
        }

        val showNewToFaireSource = shouldShowNewToFaireSource(retailerSessionData.retailerToken)

        return layoutElement
            .onlyShowEligibleSetOfBrandInsights()
            .maybeFilterNewToFaireSource(showNewToFaireSource)
            .applyCustomShortcutExperiment(context, retailerSessionData.retailerToken)
            .removeTrendsShortcut()
            .maybeAdjustCategories(retailerSessionData)
            .maybeAdjustForInsiderHub(retailerSessionData, insiderState)
            .copy(mainText = mainText)
    }

    override fun getConvertedSDUIComponentClass(layoutElement: LayoutElement): KClass<out Message<*, Nothing>> {
        return CarouselComponent::class
    }

    override fun finalizeSDUIComponent(
        conversionInput: LayoutElementConversionInput,
        baseComponent: Component,
    ): Component {
        val layoutElement = conversionInput.layoutElement
        val firstToken = layoutElement.tokens.firstOrNull()
        val shouldShowInsiderTitleIcon =
            firstToken?.startsWith(INSIDER_HUB.prefix) == true || firstToken == INSIDER_TITLE_ICON_TOKEN
        if (!shouldShowInsiderTitleIcon) return baseComponent

        val carouselComponent = baseComponent.carouselComponent ?: return baseComponent
        val title = carouselComponent.title ?: return baseComponent

        return baseComponent.copy(
            carouselComponent = SDUICarouselComponentFactory.updateTitleAndStyle(
                carouselComponent = carouselComponent,
                title = title.copy(
                    prefixElement = ImageOrIcon(
                        icon = FaireIcon(
                            type = FaireIcon.Type.INSIDER_KEY,
                            iconSize = Sizing.SIZING_S,
                            colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                        ),
                        imageOrIconSize = Sizing.SIZING_S,
                    ),
                ),
            ),
        )
    }

    private fun getShortcutTokens(
        context: LayoutCalculatorContext,
        recommenderRetailer: RecommenderRetailer,
    ): List<String> {
        val brandInsights = getBrandInsights(recommenderRetailer)
        val customProducts = getCustom(recommenderRetailer)
        val localBrands = getLocal(recommenderRetailer)
        val cartToken = COMPLETE_THE_CART.prefix
        val searchTokens = getSearchTerms(context)

        val results = brandInsights + listOfNotNull(customProducts, localBrands, cartToken) + searchTokens
        val numOfCategories = MAX_SHORTCUTS * 2 - results.size
        val categoryTokens = getCategoryTokens(recommenderRetailer, context, numOfCategories)

        // need extra since we're generating for both control + treatment
        return (results + categoryTokens).take(MAX_SHORTCUTS * 2)
    }

    private fun LayoutElement.removeTrendsShortcut(): LayoutElement {
        return this.copy(tokens = tokens.filterNot { it.startsWith(TRENDS.prefix) })
    }

    private fun LayoutElement.maybeAdjustCategories(
        retailerSessionData: RetailerSessionData,
    ): LayoutElement {
        // Extract brand tokens from brand insights to avoid duplicate brands in cart insights
        val brandInsightBrandTokens = tokens.mapNotNullToSet { token ->
            when {
                token.startsWith(BRAND_INSIGHTS_BRAND_SALE.prefix) ->
                    extractBrandTokenFromToken(token, BRAND_INSIGHTS_BRAND_SALE)
                token.startsWith(BRAND_INSIGHTS_PRODUCT_SALE.prefix) ->
                    extractBrandTokenFromToken(token, BRAND_INSIGHTS_PRODUCT_SALE)
                token.startsWith(BRAND_INSIGHTS_NEW.prefix) ->
                    extractBrandTokenFromToken(token, BRAND_INSIGHTS_NEW)
                token.startsWith(BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE.prefix) ->
                    extractBrandTokenFromToken(token, BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE)
                else -> null
            }
        }

        val maybeCompleteYourCart = maybeAddStreamingCompleteYourCart(retailerSessionData, brandInsightBrandTokens)
        val maybeWithUpdates = tokens.mapNotNull { item ->
            if (item.startsWith(COMPLETE_THE_CART.prefix)) {
                maybeCompleteYourCart
            } else {
                item
            }
        }.take(MAX_SHORTCUTS)

        return this.copy(tokens = maybeWithUpdates)
    }

    private fun LayoutElement.onlyShowEligibleSetOfBrandInsights(): LayoutElement {
        val retailerToken = this.retailerIdentifier?.toToken<RETAILER>() ?: return this
        val now = clock.currentDateTime()

        // Extract brand tokens and their insight types from all brand insight tokens
        val brandInsightInfoByToken = tokens.mapNotNull { token ->
            when {
                token.startsWith(BRAND_INSIGHTS_BRAND_SALE.prefix) -> {
                    val brandToken = extractBrandTokenFromToken(token, BRAND_INSIGHTS_BRAND_SALE)
                    token to BrandInsightInfo(token, brandToken, InsightType.NEW_PROMOTION)
                }
                token.startsWith(BRAND_INSIGHTS_PRODUCT_SALE.prefix) -> {
                    val brandToken = extractBrandTokenFromToken(token, BRAND_INSIGHTS_PRODUCT_SALE)
                    token to BrandInsightInfo(token, brandToken, InsightType.NEW_PROMOTION)
                }
                token.startsWith(BRAND_INSIGHTS_NEW.prefix) -> {
                    val brandToken = extractBrandTokenFromToken(token, BRAND_INSIGHTS_NEW)
                    token to BrandInsightInfo(token, brandToken, InsightType.NEW_PRODUCTS)
                }
                token.startsWith(BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE.prefix) -> {
                    val brandToken = extractBrandTokenFromToken(token, BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE)
                    token to BrandInsightInfo(token, brandToken, InsightType.NEW_TO_FAIRE_SOURCE)
                }
                else -> null
            }
        }.toMap()

        // Batch query all brands at once, grouped by insight type
        val activeInsightsMap = getInsightActiveStatus(retailerToken, brandInsightInfoByToken.values.toList(), now)

        val filteredTokens = tokens.filter { token ->
            if (brandInsightInfoByToken.containsKey(token)) {
                val brandInsight = brandInsightInfoByToken.getValue(token)
                activeInsightsMap[brandInsight.brandToken to brandInsight.insightType] == true
            } else {
                true
            }
        }

        return this.copy(tokens = filteredTokens)
    }

    private fun LayoutElement.applyCustomShortcutExperiment(
        context: LayoutCompilerContext,
        retailerToken: Token<RETAILER>,
    ): LayoutElement {
        if (tokens.none { it.startsWith(CUSTOM_CATEGORY.prefix) }) return this
        val withoutCustomShortcut = this.copy(tokens = tokens.filterNot { it.startsWith(CUSTOM_CATEGORY.prefix) })
        if (!settings.get(retailerToken, CUSTOM_HUB_ENTRYPOINTS_ENABLED_261123)) return withoutCustomShortcut

        val assignedElement = this.copy(
            layoutElementDataAssignSettingsOnClientView =
            layoutElementDataAssignSettingsOnClientView + CUSTOM_HUB_261028.name,
        )
        val showCustomShortcut = settings.get(retailerToken, CUSTOM_HUB_261028) &&
            context.navigationTree.findCategoryByPathIdentifier(CUSTOM_PRODUCTS) != null
        if (showCustomShortcut) return assignedElement
        return assignedElement.copy(tokens = withoutCustomShortcut.tokens)
    }

    private fun LayoutElement.maybeFilterNewToFaireSource(showNewToFaireSource: Boolean): LayoutElement {
        if (showNewToFaireSource) return this
        return this.copy(
            tokens = tokens.filterNot { it.startsWith(BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE.prefix) },
        )
    }

    private fun shouldShowNewToFaireSource(
        retailerToken: Token<RETAILER>,
    ): Boolean {
        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
    }

    private fun extractBrandTokenFromToken(
        token: String,
        tokenType: ShortcutTokenType,
    ): Token<BRAND> {
        val brandTokenAndProductTokens = token.split(tokenType.prefix).last()
        val brandToken = brandTokenAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).first()
        return brandToken.toToken()
    }

    private fun getInsightActiveStatus(
        retailerToken: Token<RETAILER>,
        brandInsightInfo: List<BrandInsightInfo>,
        now: DateTime,
    ): Map<Pair<Token<BRAND>, InsightType>, Boolean> {
        if (brandInsightInfo.isEmpty()) {
            return mapOf()
        }

        // Group by insight type to batch query efficiently
        val brandsByInsightType = brandInsightInfo.groupBy { it.insightType }
        val resultMap = mutableMapOf<Pair<Token<BRAND>, InsightType>, Boolean>()

        // Query each insight type separately with all brands for that type
        for ((insightType, brandInsights) in brandsByInsightType) {
            val brandTokens = brandInsights.mapToSet { it.brandToken }
            val activeBrands = retailerBrandInsightsFetcher.getActiveInsightsForRetailerAndBrands(
                retailerToken = retailerToken,
                brandTokens = brandTokens,
                insightType = insightType,
                now = now,
            )

            // Mark all brands as active or inactive
            for (brandToken in brandTokens) {
                resultMap[brandToken to insightType] = brandToken in activeBrands
            }
        }

        return resultMap
    }

    private fun getMainText(
        retailer: LayoutRetailer,
        retailerSessionData: RetailerSessionData,
        insiderState: InsiderExperienceState,
    ): String? {
        val retailerToken: Token<RETAILER> = retailer.token!!.toToken()
        val createdLessThanOneDay = (
            Days.daysBetween(
                retailer.createdAtMillis?.toDateTime(),
                clock.currentDateTime(),
            ).days < 1
            )
        val firstName = sessionDataProvider.get()?.userToken?.let { userSessionToken ->
            userFirstNameFetcher.getFirstName(userSessionToken)
        }
        val shouldShowTeamInformation = multiUserTeamUtils.shouldShowTeamInformation(retailerToken)

        // Multi-user team copy wins over Insider trial copy (preserves existing precedence).
        if (shouldShowTeamInformation && retailer.name != null) {
            return layoutElementTranslator.get(
                "layout.categories_for_you_banner_return_retailer.description",
                retailer.name!!,
            )
        }

        val isInsiderNuxTreatmentEnabled = settings.get(retailerSessionData, INSIDER_NUX_XP_260508)
        if (isInsiderNuxTreatmentEnabled && insiderState == TRIAL) {
            return if (firstName != null) {
                layoutElementTranslator.get("layout.homepage.insider.welcome.trial", firstName)
            } else {
                layoutElementTranslator.get("layout.homepage.insider.welcome.trial.without_name")
            }
        }
        if (isInsiderNuxTreatmentEnabled && insiderState == EVERGREEN && retailer.name != null) {
            return layoutElementTranslator.get(
                "layout.categories_for_you_banner_return_retailer.description",
                retailer.name!!,
            )
        }

        return when {
            firstName != null && createdLessThanOneDay -> {
                layoutElementTranslator.get("layout.categories_for_you_banner_new_retailer.description", firstName)
            }
            firstName != null && !createdLessThanOneDay -> {
                layoutElementTranslator.get("layout.categories_for_you_banner_return_retailer.description", firstName)
            }
            createdLessThanOneDay -> {
                layoutElementTranslator.get("layout.categories_for_you_banner_new_retailer_no_name.description")
            }
            else -> {
                layoutElementTranslator.get("layout.categories_for_you_banner_return_retailer_no_name.description")
            }
        }
    }

    private fun LayoutRetailer.insiderExperienceState(): InsiderExperienceState {
        return when (latestMembershipState) {
            Membership.State.TRIALING -> TRIAL
            Membership.State.ACTIVE -> EVERGREEN
            Membership.State.STATE_UNKNOWN,
            Membership.State.UNPAID,
            Membership.State.CANCELED,
            Membership.State.PAUSED,
            Membership.State.AUTO_ENROLLED_TRIAL,
            null,
            -> UNENROLLED
        }
    }

    private fun LayoutRetailer?.enrolledOnOrAfterNuxLaunch(): Boolean {
        val createdAtMillis = this?.latestMembershipCreatedAtMillis ?: return false
        return createdAtMillis >= settings.get(INSIDER_NUX_XP_START_DATE)
    }

    private fun LayoutElement.maybeAdjustForInsiderHub(
        retailerSessionData: RetailerSessionData,
        insiderState: InsiderExperienceState,
    ): LayoutElement {
        if (!settings.get(retailerSessionData, INSIDER_NUX_XP_260508)) return this
        return when (insiderState) {
            TRIAL -> copy(tokens = listOf(getInsiderHubToken(retailerSessionData)) + tokens)
            EVERGREEN -> copy(tokens = listOf(INSIDER_TITLE_ICON_TOKEN) + tokens)
            UNENROLLED -> this
        }
    }

    private fun getInsiderHubToken(retailerSessionData: RetailerSessionData): String {
        val productTokens = productsCatNavClient.search(
            categoryPathIdentifier = INSIDER_FREE_SHIPPING,
            retailerToken = retailerSessionData.retailerToken,
            paginationData = RequestPaginationData(pageNumber = 1, pageSize = MAX_IMAGES_PER_SUGGESTION.toLong()),
        ).productTokens

        return if (productTokens.isNotEmpty()) {
            INSIDER_HUB.prefix + HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS + productTokens.joinToString(",") { it.id }
        } else {
            INSIDER_HUB.prefix
        }
    }

    private fun getLocal(recommenderRetailer: RecommenderRetailer): String? {
        if (recommenderRetailer.bestAddress?.country == null) {
            logger.info(
                "No best address was found for ${recommenderRetailer.token}",
                metadata = mapOf(
                    "orderedBefore" to (recommenderRetailer.lastOrderAt != null),
                    "country" to recommenderRetailer.country,
                ),
            )
            return null
        }

        val productTokens = try {
            productsCatNavClient.search(
                categoryPathIdentifier = LOCAL_PRODUCTS,
                retailerToken = recommenderRetailer.token,
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = MAX_IMAGES_PER_SUGGESTION.toLong(),
                ),
            ).productTokens
        } catch (e: ApiException) {
            logger.warn(e, "Failed to search local products for ${recommenderRetailer.token}")
            return null
        }

        if (productTokens.isEmpty()) {
            logger.info("No local products were found for ${recommenderRetailer.token}")
            return null
        }

        return LOCAL_CATEGORY.prefix +
            HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS +
            productTokens.joinToString(separator = ",") { it.id }
    }

    private fun getCustom(recommenderRetailer: RecommenderRetailer): String {
        if (!settings.get(recommenderRetailer.token, CUSTOM_HUB_261028)) return CUSTOM_CATEGORY.prefix

        val productTokens = try {
            productsCatNavClient.search(
                categoryPathIdentifier = CUSTOM_PRODUCTS,
                retailerToken = recommenderRetailer.token,
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = MAX_IMAGES_PER_SUGGESTION.toLong(),
                ),
            ).productTokens
        } catch (e: ApiException) {
            logger.info("Custom products are unavailable for homepage shortcuts: ${e.message}")
            listOf()
        }

        if (productTokens.isEmpty()) return CUSTOM_CATEGORY.prefix

        return CUSTOM_CATEGORY.prefix +
            HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS +
            productTokens.joinToString(separator = ",") { it.id }
    }

    private fun getBrandInsights(recommenderRetailer: RecommenderRetailer): List<String> {
        val requestId = ImpressionsRecorder.generateRequestId()
        val showNewToFaireSource = shouldShowNewToFaireSource(recommenderRetailer.token)
        val insightTypes = buildSet {
            add(InsightType.NEW_PRODUCTS)
            add(InsightType.NEW_PROMOTION)
            if (showNewToFaireSource) add(InsightType.NEW_TO_FAIRE_SOURCE)
        }

        // products + brands are already ranked
        val insightCards = retailerBrandInsightsFetcher.getInsightsByCursor(
            retailerToken = recommenderRetailer.token,
            insightTypes = insightTypes,
            pageSize = MAX_BRAND_INSIGHTS_PRE_RANKED_TO_FETCH,
            cursor = null,
            requestId = requestId,
            // Only the product token is used below (to build a downstream shortcut identifier that gets
            // re-enriched elsewhere), and this runs from a background job with no live user session, which
            // full enrichment requires.
            enrichProductTiles = false,
            useSessionIgnoreCache = false,
        ).first.distinctBy { it.brandToken }

        val unseenUpdatesCount = retailerBrandInsightsFetcher.getUnseenUpdatesCount(
            retailerToken = recommenderRetailer.token,
            insightTypes = insightTypes,
        )

        val shortcutTypeAndTokens = insightCards.mapNotNull { insightCard ->
            val productTokensJoined = insightCard.productTiles
                .take(MAX_IMAGES_PER_SUGGESTION).joinToString(separator = ",") { it.product!!.token!! }
            val insightType = InsightType.valueOf(insightCard.insightTypeString!!)

            val shortcutType = when {
                insightType == InsightType.NEW_PRODUCTS -> BRAND_INSIGHTS_NEW
                insightType == InsightType.NEW_PROMOTION &&
                    insightCard.cardInformation?.cta?.contains("Sale") ?: false -> BRAND_INSIGHTS_PRODUCT_SALE
                insightType == InsightType.NEW_PROMOTION -> BRAND_INSIGHTS_BRAND_SALE
                insightType == InsightType.NEW_TO_FAIRE_SOURCE -> BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE
                else -> null
            }

            if (shortcutType == null) {
                null
            } else {
                Pair(shortcutType, "${insightCard.brandToken}${HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS}$productTokensJoined")
            }
        }.take(MAX_INSIGHTS)

        val lastInsightToken = shortcutTypeAndTokens.takeLast(1).singleOrNull() ?: return listOf()
        // we want to have a link to the updates page as well as the specific links to brands
        val linkToInsightPage = BRAND_INSIGHTS_PAGE.prefix +
            INSIGHT_COUNT +
            unseenUpdatesCount +
            "|" +
            lastInsightToken.second
        val brandInsightShortcuts = shortcutTypeAndTokens.dropLast(1).map { it.first.prefix + it.second }
        return listOf(linkToInsightPage) + brandInsightShortcuts
    }

    private fun getSearchTerms(
        context: LayoutCalculatorContext,
    ): List<String> {
        val recentAndFrequentQueries = topSearchesForRetailer.getFrequentAndRecentSearches(context.retailerToken!!)
            .filterNot { containsProfanity(it) }
        val requestId = ImpressionsRecorder.generateRequestId()

        val selectedQueries = mutableListOf<String>()
        val autoCorrectQueries = mutableListOf<String>()
        for (query in recentAndFrequentQueries) {
            if (autoCorrectQueries.size == MAX_SEARCHES) break
            if (selectedQueries.any { query.editDistanceLte(it, MAX_EDIT_DISTANCE) }) continue

            val autoCorrectQuery = spellCorrect(query, requestId)
            if (autoCorrectQuery.isBlank() || containsProfanity(autoCorrectQuery)) continue

            selectedQueries.add(query)
            autoCorrectQueries.add(autoCorrectQuery)
        }

        return autoCorrectQueries.map { autoCorrectQuery ->
            val productTokens = searchProductsClient.fetchProducts(
                query = autoCorrectQuery,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 2),
                searchSource = SearchSource.QUERY_PRODUCTS_WITH_LEAN_TILES,
                retailerToken = context.retailerToken,
            ).productTokens.joinToString(separator = ",") { it.id }

            "${SEARCH.prefix}$autoCorrectQuery$HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS$productTokens"
        }
    }

    private fun spellCorrect(query: String, requestId: String): String {
        return searchQueryProcessingClient.processQueryText(
            requestId = requestId,
            query = query,
            doQuerySpellCheck = true,
            referrerType = null,
            inputType = null,
        ).queryTransformationResults
            .firstOrNull { it.queryTransformationType == QueryTransformationResult.QueryTransformationType.SPELL_CHECK }
            ?.queryText
            ?: query
    }

    private fun containsProfanity(query: String): Boolean =
        seoAllowedKeywordValidator.containsProfanityOrIllegalTerm(query)

    private fun getCategoryTokens(
        recommenderRetailer: RecommenderRetailer,
        context: LayoutCalculatorContext,
        numOfCategories: Int,
    ): List<String> {
        if (numOfCategories == 0) return listOf()

        /**
         * CFY comprises of:
         * 1. Recently engaged C3 categories based on product interactions
         * 2. Pre sign-up categories for F30D retailers
         * 3. Top C3 categories ranked by embeddings
         */
        return genericCategoryRecommenderFactory
            .create(
                retailer = recommenderRetailer,
                sourceName = javaClass.simpleName,
            )
            .getFromDataSources(
                listOf(
                    recentlyEngagedCategoryFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = RecentlyEngagedCategoryFetcher.RecentlyEngagedCategoryFetcherData(),
                    ),
                    preSignupCategoryFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = PreSignupCategoryFetcher.PreSignupCategoryFetcherData(
                            retailerPreSignUpActivity = context.retailerPreSignUpActivity,
                        ),
                    ),
                    preScrapedCategoryFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = PreScrapedCategoryFetcher.PreScrapedCategoryFetcherData(),
                    ),
                    embeddingRankedCategoryFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = EmbeddingRankedCategoryFetcher.EmbeddingRankedCategoryFetcherData(
                            categoryLevel = 3,
                        ),
                    ),
                ),
            )
            .takeResults(maxResult = numOfCategories)
            ?.map { "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$it" }
            ?: listOf()
    }

    private fun maybeAddStreamingCompleteYourCart(
        retailerSessionData: RetailerSessionData,
        excludedBrandTokens: Set<Token<BRAND>>,
    ): String? {
        val retailerCartedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerSessionData.retailerToken.id,
        )?.cartedProducts?.sortedByDescending { it.timestamp?.getDateTime() } ?: listOf()

        // we do this to prevent the case where the most recently carted product was then checked out
        val checkedOutProducts = retailerCartedProducts.filter { it.product.isCheckedOut }
            .mapToSet { it.product.productToken }

        // Filter out products that are checked out or from brands already shown in brand insights
        val productsAddedButNotCheckedOut = retailerCartedProducts.filter { cartedProduct ->
            !cartedProduct.product.isCheckedOut &&
                cartedProduct.product.productToken !in checkedOutProducts &&
                cartedProduct.product.brandToken?.toToken() !in excludedBrandTokens
        }

        if (productsAddedButNotCheckedOut.isEmpty()) return null

        val mostRecentProductAdded = productsAddedButNotCheckedOut.first().product
        val brandToken = layoutEntitiesProvider.getLayoutProduct(mostRecentProductAdded.productToken.toToken()).brandToken
        val secondProductToken = if (mostRecentProductAdded.brandToken != null) {
            productsAddedButNotCheckedOut.drop(1)
                .firstOrNull { it.product.brandToken == brandToken }
                ?.product
                ?.productToken
        } else {
            null
        }

        val products = listOfNotNull(mostRecentProductAdded.productToken, secondProductToken).joinToString(",")
        return COMPLETE_THE_CART.prefix + brandToken + "$HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS$products"
    }
}
