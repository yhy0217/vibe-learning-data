package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.languages.Language
import com.faire.proto.shop_integration.preorder_sync.PreorderDateKeywordList
import com.faire.settings.FakeSettings
import com.faire.settings.PreorderDateKeywordSetting
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowFallback
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowFallback.DefaultShipWindow
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadlineRule
import com.faire.shop_integration.link.brand.preorder_sync.ProductPreorderSignalFields
import com.faire.shop_integration.link.brand.preorder_sync.VariantPreorderSignalFields
import com.faire.shop_integration.link.brand.preorder_sync.date.pattern.PreorderDatePatternName
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

private val POS_PRODUCT_OPTION_ID = 1.toId<DbPosProductOption>()
private val OTHER_POS_PRODUCT_OPTION_ID = 2.toId<DbPosProductOption>()
private val MARCH_2027 = DateInterval.ofMonth(YearMonth.of(2027, Month.MARCH))
private val DEFAULT_SHIP_WINDOW_FROM_MID_JANUARY_2027 = DateInterval(
    start = LocalDate.of(2027, 1, 29),
    end = LocalDate.of(2027, 2, 5),
)
private val DEFAULT_SHIP_WINDOW = DefaultShipWindow(startDaysAfterBecomingPreorder = 14, windowDays = 7)
private val SEVEN_DAYS_BEFORE_SHIP_WINDOW = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 7)
private val FAKE_SHIP_DATE_KEYWORDS = listOf(
    "ships",
    "shipment",
    "preorder",
    "preorders",
    "estimated",
    "expected",
    "delivery",
    "dispatched",
    "arriving",
    "release",
)
private val FAKE_ORDER_DEADLINE_KEYWORDS = listOf("order by", "close", "deadline", "cut off")

@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPreorderDateResolverTest {
    private val settings = FakeSettings.create(definitions = setOf(PreorderDateKeywordSetting))
    private val resolver = ShopifyPreorderDateResolver(
        clock = TestClock(DateTime(2027, 1, 15, 0, 0, DateTimeZone.UTC)),
        dateKeywordBuilder = PreorderDateKeywordsBuilder(settings),
    )

    @Test
    fun `applies the brand deadline rule to a ship window read from Shopify`() {
        val resolution = resolveOne(
            productTitle = "Ships March 2027",
            orderDeadlineRule = SEVEN_DAYS_BEFORE_SHIP_WINDOW,
        )

        assertThat(resolution).isEqualTo(preorder(shipWindow = MARCH_2027, orderDeadline = LocalDate.of(2027, 2, 22)))
    }

    @Test
    fun `applies the brand deadline rule to a ship window read from Shopify when undated products import as drafts`() {
        val resolution = resolveOne(
            productTitle = "Ships March 2027",
            missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            orderDeadlineRule = SEVEN_DAYS_BEFORE_SHIP_WINDOW,
        )

        assertThat(resolution).isEqualTo(preorder(shipWindow = MARCH_2027, orderDeadline = LocalDate.of(2027, 2, 22)))
    }

    @Test
    fun `applies the brand deadline rule to a ship window read from a variant option value`() {
        val resolution = resolver.resolve(
            input(
                productOptions = listOf(
                    preorderSignals(
                        posProductOptionId = POS_PRODUCT_OPTION_ID,
                        optionValues = listOf("Ships March 2027"),
                    ),
                ),
                orderDeadlineRule = SEVEN_DAYS_BEFORE_SHIP_WINDOW,
            ),
        ).single()

        assertThat(resolution).isEqualTo(
            preorder(
                shipWindow = MARCH_2027,
                orderDeadline = LocalDate.of(2027, 2, 22),
                shipWindowSource = PreorderDateSource.VARIANT_OPTION_VALUES,
            ),
        )
    }

    @Test
    fun `gives a ship window read from Shopify no deadline when the brand rule has none`() {
        val resolution = resolveOne(
            productTitle = "Ships March 2027",
            orderDeadlineRule = PreorderOrderDeadlineRule.NO_DEADLINE,
        )

        assertThat(resolution).isEqualTo(preorder(shipWindow = MARCH_2027))
    }

    @Test
    fun `prefers the text deadline over the brand deadline rule`() {
        val resolution = resolveOne(
            productTitle = "Ships March 2027, order by Feb 1, 2027",
            orderDeadlineRule = SEVEN_DAYS_BEFORE_SHIP_WINDOW,
        )

        assertThat(resolution).isEqualTo(
            preorder(
                shipWindow = MARCH_2027,
                orderDeadline = LocalDate.of(2027, 2, 1),
                orderDeadlineSource = PreorderDateSource.PRODUCT_TITLE,
                orderDeadlinePattern = PreorderDatePatternName.MONTH_DAY_YEAR,
            ),
        )
    }

    @Test
    fun `sends the option for brand review when the brand deadline for a Shopify ship window has passed`() {
        val resolution = resolveOne(
            productTitle = "Ships January 2027",
            orderDeadlineRule = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 20),
        )

        assertThat(resolution).isEqualTo(needsBrandReview(BrandReviewReason.ORDER_DEADLINE_PASSED))
    }

    @Test
    fun `resolves an option whose only window has ended as if it had no window`() {
        val productTitle = "Ships December 2026, order by Jan 20, 2027"

        assertThat(resolveOne(productTitle = productTitle)).isEqualTo(
            defaultWindowPreorder(
                orderDeadline = LocalDate.of(2027, 1, 20),
                orderDeadlineSource = PreorderDateSource.PRODUCT_TITLE,
                orderDeadlinePattern = PreorderDatePatternName.MONTH_DAY_YEAR,
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.ALREADY_ENDED,
                    ),
                ),
            ),
        )
        assertThat(
            resolveOne(
                productTitle = productTitle,
                missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            ),
        ).isEqualTo(
            needsBrandReview(
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.SHIP_WINDOW,
                        reason = PreorderDateSkipReason.ALREADY_ENDED,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `uses a window read from Shopify instead of the Faire preorder dates`() {
        val resolution = resolveOne(
            productTitle = "Ships March 2027",
            faireOptionPreorderDates = FaireOptionPreorderDates(
                shipWindow = DateInterval(start = LocalDate.of(2027, 1, 10), end = LocalDate.of(2027, 1, 15)),
                orderDeadline = null,
            ),
        )

        assertThat(resolution).isEqualTo(preorder(shipWindow = MARCH_2027))
    }

    @Test
    fun `uses the default window when the option has no Faire preorder dates`() {
        assertThat(resolveOne(faireOptionPreorderDates = null)).isEqualTo(defaultWindowPreorder())
    }

    @Test
    fun `keeps the Faire preorder dates even when the Faire window has ended`() {
        val resolution = resolveOne(
            faireOptionPreorderDates = FaireOptionPreorderDates(
                shipWindow = DateInterval(start = LocalDate.of(2026, 12, 1), end = LocalDate.of(2026, 12, 31)),
                orderDeadline = null,
            ),
        )

        assertThat(resolution).isEqualTo(keepFairePreorderDates())
    }

    @Test
    fun `keeps a Faire preorder with no ship date`() {
        val resolution = resolveOne(
            faireOptionPreorderDates = FaireOptionPreorderDates(shipWindow = null, orderDeadline = null),
        )

        assertThat(resolution).isEqualTo(keepFairePreorderDates())
    }

    @Test
    fun `sends the option for brand review when there is no window and no default window`() {
        assertThat(resolveOne(missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft))
            .isEqualTo(needsBrandReview(BrandReviewReason.NO_FUTURE_SHIP_WINDOW))
        assertThat(resolveOne(missingShipWindowFallback = PreorderMissingShipWindowFallback.FallbackNotConfigured))
            .isEqualTo(needsBrandReview(BrandReviewReason.FALLBACK_NOT_CONFIGURED))
    }

    @Test
    fun `applies the brand deadline rule to the default window`() {
        val resolution = resolveOne(orderDeadlineRule = SEVEN_DAYS_BEFORE_SHIP_WINDOW)

        assertThat(resolution).isEqualTo(defaultWindowPreorder(orderDeadline = LocalDate.of(2027, 1, 22)))
    }

    @Test
    fun `skips a text order deadline after the ship window start, which moves the deadline to the start`() {
        val resolution = resolveOne(productTitle = "Ships March 2027, order by Mar 15, 2027")

        assertThat(resolution).isEqualTo(
            preorder(
                shipWindow = MARCH_2027,
                orderDeadline = MARCH_2027.start,
                orderDeadlineSource = PreorderDateSource.PRODUCT_TITLE,
                skippedDates = listOf(
                    SkippedPreorderDate(
                        source = PreorderDateSource.PRODUCT_TITLE,
                        dateType = PreorderDateType.ORDER_DEADLINE,
                        reason = PreorderDateSkipReason.AFTER_SHIP_WINDOW_START,
                        candidate = DateInterval.ofDay(LocalDate.of(2027, 3, 15)),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `sends the option for brand review when the text deadline has passed`() {
        val resolution = resolveOne(productTitle = "Ships January 2027, order by Jan 10, 2027")

        assertThat(resolution).isEqualTo(needsBrandReview(BrandReviewReason.ORDER_DEADLINE_PASSED))
    }

    @ParameterizedTest
    @CsvSource(
        "Expected March 2027, expected",
        "Estimated delivery: March 2027, delivery",
        "Preorders dispatched March 2027, dispatched",
        "Shipment arriving March 2027, arriving",
        "Release date March 2027, release",
    )
    fun `reads a ship date from real product text with fake ship date keywords`(
        productTitle: String,
        shipWindowKeyword: String,
    ) {
        writeFakeDateKeywords()

        assertThat(resolveOne(productTitle = productTitle))
            .isEqualTo(preorder(shipWindow = MARCH_2027, shipWindowKeyword = shipWindowKeyword))
    }

    @ParameterizedTest
    @CsvSource(
        "'Pre-orders close Feb 1, 2027. Ships March 2027', ships, close",
        "'Pre order will close on Feb 1, 2027, ships March 2027', ships, close",
        "'Pre-order by Feb 1, 2027, ships March 2027', ships, orderby",
        "'Order by Feb 1, 2027 for delivery March 2027', delivery, orderby",
        "'Preorder deadline Feb 1, 2027, ships March 2027', ships, deadline",
        "'Ships March 2027, cut off Feb 1, 2027', ships, cutoff",
    )
    fun `reads an order deadline from real product text with fake order deadline keywords`(
        productTitle: String,
        shipWindowKeyword: String,
        orderDeadlineKeyword: String,
    ) {
        writeFakeDateKeywords()

        assertThat(resolveOne(productTitle = productTitle)).isEqualTo(
            preorder(
                shipWindow = MARCH_2027,
                shipWindowKeyword = shipWindowKeyword,
                orderDeadline = LocalDate.of(2027, 2, 1),
                orderDeadlineSource = PreorderDateSource.PRODUCT_TITLE,
                orderDeadlinePattern = PreorderDatePatternName.MONTH_DAY_YEAR,
                orderDeadlineKeyword = orderDeadlineKeyword,
            ),
        )
    }

    @Test
    fun `keeps the Faire preorder dates when the brand deadline for a Shopify ship window has passed`() {
        val resolution = resolveOne(
            productTitle = "Ships January 2027",
            faireOptionPreorderDates = FaireOptionPreorderDates(
                shipWindow = DateInterval(start = LocalDate.of(2027, 4, 1), end = LocalDate.of(2027, 4, 30)),
                orderDeadline = null,
            ),
            orderDeadlineRule = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 20),
        )

        assertThat(resolution).isEqualTo(keepFairePreorderDates())
    }

    @Test
    fun `reads ship date keywords from the setting and the brand's preorder keywords`() {
        settings.writeSingleValue(
            setting = PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE,
            value = mapOf(Language.DEU.name to PreorderDateKeywordList(keywords = listOf("Versand"))),
        )
        val brandPreorderKeywords = PreorderKeywords.of(listOf("drop"))

        assertThat(resolveOne(productTitle = "Versand März 2027", brandPreorderKeywords = brandPreorderKeywords))
            .isEqualTo(preorder(shipWindow = MARCH_2027, shipWindowKeyword = "versand"))
        assertThat(resolveOne(productTitle = "Drop March 2027", brandPreorderKeywords = brandPreorderKeywords))
            .isEqualTo(
                preorder(
                    shipWindow = MARCH_2027,
                    shipWindowKeyword = "drop",
                    shipWindowKeywordOrigin = PreorderDateKeywordOrigin.BRAND_SUPPLIED_PREORDER_KEYWORDS,
                ),
            )
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            USA, ENG, 2027-03-04
            GBR, ENG, 2027-04-03
            CAN, ENG, 2027-03-04
               , ENG, 2027-03-04""",
    )
    fun `reads a numeric title date in the brand's numeric date order`(
        country: Country?,
        shopLanguage: Language,
        shipDay: LocalDate,
    ) {
        val resolution = resolveOne(
            productTitle = "Ships 03/04/2027",
            brandLocale = BrandLocale(country = country, shopLanguage = shopLanguage),
        )

        assertThat(resolution).isEqualTo(
            preorder(
                shipWindow = DateInterval.ofDay(shipDay),
                shipWindowPattern = PreorderDatePatternName.NUMERIC_DAY_MONTH_YEAR,
            ),
        )
    }

    @Test
    fun `resolves each product option on its own in the order given`() {
        val resolutions = resolver.resolve(
            input(
                productOptions = listOf(
                    preorderSignals(
                        posProductOptionId = POS_PRODUCT_OPTION_ID,
                        optionValues = listOf("Ships March 2027"),
                    ),
                    preorderSignals(posProductOptionId = OTHER_POS_PRODUCT_OPTION_ID, optionValues = listOf("Blue")),
                ),
                missingShipWindowFallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            ),
        )

        assertThat(resolutions).containsExactly(
            preorder(shipWindow = MARCH_2027, shipWindowSource = PreorderDateSource.VARIANT_OPTION_VALUES),
            PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = OTHER_POS_PRODUCT_OPTION_ID,
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = listOf(),
            ),
        )
    }

    private fun writeFakeDateKeywords() {
        settings.writeSingleValue(
            setting = PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE,
            value = mapOf(Language.ENG.name to PreorderDateKeywordList(keywords = FAKE_SHIP_DATE_KEYWORDS)),
        )
        settings.writeSingleValue(
            setting = PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE,
            value = mapOf(
                Language.ENG.name to PreorderDateKeywordList(keywords = FAKE_ORDER_DEADLINE_KEYWORDS),
            ),
        )
    }

    private fun resolveOne(
        productTitle: String? = null,
        faireOptionPreorderDates: FaireOptionPreorderDates? = null,
        missingShipWindowFallback: PreorderMissingShipWindowFallback = DEFAULT_SHIP_WINDOW,
        orderDeadlineRule: PreorderOrderDeadlineRule = PreorderOrderDeadlineRule.NO_DEADLINE,
        brandPreorderKeywords: PreorderKeywords = PreorderKeywords.of(listOf()),
        brandLocale: BrandLocale = BrandLocale.UNKNOWN,
    ): PreorderDateResolution {
        return resolver.resolve(
            input(
                productOptions = listOf(
                    preorderSignals(
                        posProductOptionId = POS_PRODUCT_OPTION_ID,
                        productTitle = productTitle,
                        faireOptionPreorderDates = faireOptionPreorderDates,
                    ),
                ),
                missingShipWindowFallback = missingShipWindowFallback,
                orderDeadlineRule = orderDeadlineRule,
                brandPreorderKeywords = brandPreorderKeywords,
                brandLocale = brandLocale,
            ),
        ).single()
    }

    private fun input(
        productOptions: List<ProductOptionDateSourceFields>,
        missingShipWindowFallback: PreorderMissingShipWindowFallback = DEFAULT_SHIP_WINDOW,
        orderDeadlineRule: PreorderOrderDeadlineRule = PreorderOrderDeadlineRule.NO_DEADLINE,
        brandPreorderKeywords: PreorderKeywords = PreorderKeywords.of(listOf()),
        brandLocale: BrandLocale = BrandLocale.UNKNOWN,
    ): PreorderDateResolverInput {
        return PreorderDateResolverInput(
            productOptions = productOptions,
            brandPreorderKeywords = brandPreorderKeywords,
            brandLocale = brandLocale,
            missingShipWindowFallback = missingShipWindowFallback,
            orderDeadlineRule = orderDeadlineRule,
        )
    }

    private fun preorderSignals(
        posProductOptionId: Id<DbPosProductOption>,
        optionValues: List<String> = listOf(),
        productTitle: String? = null,
        faireOptionPreorderDates: FaireOptionPreorderDates? = null,
    ): ProductOptionDateSourceFields {
        return ProductOptionDateSourceFields(
            productSignalFields = ProductPreorderSignalFields(
                title = productTitle,
                descriptionHtml = null,
                tags = setOf(),
                templateSuffix = null,
                variants = listOf(),
            ),
            productOptionSignalFields = VariantPreorderSignalFields(
                posProductOptionId = posProductOptionId,
                optionValues = optionValues,
                preorderSellingPlans = listOf(),
            ),
            faireOptionPreorderDates = faireOptionPreorderDates,
        )
    }

    private fun preorder(
        shipWindow: DateInterval,
        orderDeadline: LocalDate? = null,
        shipWindowSource: PreorderDateSource = PreorderDateSource.PRODUCT_TITLE,
        shipWindowPattern: PreorderDatePatternName? = PreorderDatePatternName.MONTH_YEAR,
        shipWindowKeyword: String = "ships",
        shipWindowKeywordOrigin: PreorderDateKeywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_SHIP_DATE_KEYWORDS,
        orderDeadlineSource: PreorderDateSource = PreorderDateSource.BRAND_DEADLINE_RULE,
        orderDeadlinePattern: PreorderDatePatternName? = null,
        orderDeadlineKeyword: String = "orderby",
        skippedDates: List<SkippedPreorderDate> = listOf(),
    ): PreorderDateResolution {
        return PreorderDateResolution.Preorder(
            posProductOptionId = POS_PRODUCT_OPTION_ID,
            shipWindow = ParsedPreorderShipWindow(
                source = shipWindowSource,
                interval = shipWindow,
                textMatch = shipWindowPattern?.let { patternName ->
                    PreorderDateTextMatch(
                        patternName = patternName,
                        compactKeyword = shipWindowKeyword,
                        keywordOrigin = shipWindowKeywordOrigin,
                    )
                },
            ),
            orderDeadline = orderDeadline?.let { date ->
                ParsedPreorderDeadlineDate(
                    source = orderDeadlineSource,
                    date = date,
                    textMatch = orderDeadlinePattern?.let { patternName ->
                        PreorderDateTextMatch(
                            patternName = patternName,
                            compactKeyword = orderDeadlineKeyword,
                            keywordOrigin = PreorderDateKeywordOrigin.BUILT_IN_ORDER_DEADLINE_KEYWORDS,
                        )
                    },
                )
            },
            skippedDates = skippedDates,
        )
    }

    private fun defaultWindowPreorder(
        orderDeadline: LocalDate? = null,
        orderDeadlineSource: PreorderDateSource = PreorderDateSource.BRAND_DEADLINE_RULE,
        orderDeadlinePattern: PreorderDatePatternName? = null,
        skippedDates: List<SkippedPreorderDate> = listOf(),
    ): PreorderDateResolution {
        return preorder(
            shipWindow = DEFAULT_SHIP_WINDOW_FROM_MID_JANUARY_2027,
            orderDeadline = orderDeadline,
            shipWindowSource = PreorderDateSource.BRAND_DEFAULT,
            shipWindowPattern = null,
            orderDeadlineSource = orderDeadlineSource,
            orderDeadlinePattern = orderDeadlinePattern,
            skippedDates = skippedDates,
        )
    }

    private fun keepFairePreorderDates(): PreorderDateResolution {
        return PreorderDateResolution.KeepFairePreorderDates(POS_PRODUCT_OPTION_ID)
    }

    private fun needsBrandReview(
        reason: BrandReviewReason,
        skippedDates: List<SkippedPreorderDate> = listOf(),
    ): PreorderDateResolution {
        return PreorderDateResolution.NeedsBrandReview(
            posProductOptionId = POS_PRODUCT_OPTION_ID,
            reason = reason,
            skippedDates = skippedDates,
        )
    }
}
