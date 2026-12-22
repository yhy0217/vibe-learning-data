package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.FakeSettings
import com.faire.settings.PreorderDateKeywordSetting
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateKeywordsBuilder
import com.faire.shop_integration.link.brand.preorder_sync.date.ShopifyPreorderDateResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

private val BRAND_TOKEN = Token.generate<BRAND>()
private val FIRST_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val SECOND_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val FIRST_POS_PRODUCT_OPTION_ID = 1L.toId<DbPosProductOption>()
private val SECOND_POS_PRODUCT_OPTION_ID = 2L.toId<DbPosProductOption>()
private val DEFAULT_SHIP_WINDOW = PreorderMissingShipWindowFallback.DefaultShipWindow(
    startDaysAfterBecomingPreorder = 30,
    windowDays = 14,
)
private val ORDER_DEADLINE_RULE = PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 7)
private val MARCH_SHIP_DATE_FIELDS = PreorderOptionFields(
    orderabilityType = OrderabilityType.PREORDER,
    expectedShipDate = PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 3, 1)),
    expectedShipWindowDays = 30L,
    stopSellingAt = PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 2, 22)),
)
private val DEFAULT_SHIP_WINDOW_FIELDS = PreorderOptionFields(
    orderabilityType = OrderabilityType.PREORDER,
    expectedShipDate = Instant.parse("2027-02-14T12:59:59Z").toEpochMilli(),
    expectedShipWindowDays = 14L,
    stopSellingAt = Instant.parse("2027-02-07T12:59:59Z").toEpochMilli(),
)
private val UNDATED_PREORDER_FIELDS = PreorderOptionFields(
    orderabilityType = OrderabilityType.PREORDER,
    expectedShipDate = null,
    expectedShipWindowDays = null,
    stopSellingAt = null,
)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderFieldsPushResolverTest {
    private val resolver = PreorderFieldsPushResolver(
        dateResolver = ShopifyPreorderDateResolver(
            clock = TestClock(DateTime(2027, 1, 15, 0, 0, DateTimeZone.UTC)),
            dateKeywordBuilder = PreorderDateKeywordsBuilder(
                FakeSettings.create(definitions = setOf(PreorderDateKeywordSetting)),
            ),
        ),
    )

    @Test
    fun `sets the default ship window on the options that became preorders`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN), option(SECOND_OPTION_TOKEN)))

        val decision = resolve(product, fallback = DEFAULT_SHIP_WINDOW)

        assertThat(decision).isEqualTo(updateFirstOption(DEFAULT_SHIP_WINDOW_FIELDS))
    }

    @Test
    fun `sets the ship date read from the Shopify product`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = DEFAULT_SHIP_WINDOW,
            productTitle = "Preorder Lamp, ships March 2027",
        )

        assertThat(decision).isEqualTo(updateFirstOption(MARCH_SHIP_DATE_FIELDS))
    }

    @Test
    fun `replaces the Faire dates of options that are already preorders when the Shopify product has a date`() {
        val product = product(
            LifecycleState.PUBLISHED,
            listOf(
                option(
                    token = FIRST_OPTION_TOKEN,
                    orderabilityType = OrderabilityType.PREORDER,
                    expectedShipDate = PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 5, 1)),
                ),
                option(SECOND_OPTION_TOKEN),
            ),
        )

        val decision = resolve(
            product = product,
            fallback = DEFAULT_SHIP_WINDOW,
            productTitle = "Preorder Lamp, ships March 2027",
            posProductOptionIdsByOptionToken = mapOf(
                FIRST_OPTION_TOKEN to FIRST_POS_PRODUCT_OPTION_ID,
                SECOND_OPTION_TOKEN to SECOND_POS_PRODUCT_OPTION_ID,
            ),
        )

        assertThat(decision).isEqualTo(
            PreorderFieldsPushDecision.Update(
                optionFieldsByOptionToken = mapOf(
                    FIRST_OPTION_TOKEN to MARCH_SHIP_DATE_FIELDS,
                    SECOND_OPTION_TOKEN to MARCH_SHIP_DATE_FIELDS,
                ),
                alreadyPreorderOptionTokens = setOf(),
            ),
        )
    }

    @Test
    fun `reports an option that is already a preorder on Faire alongside the options it updates`() {
        val product = product(
            LifecycleState.PUBLISHED,
            listOf(
                option(
                    token = FIRST_OPTION_TOKEN,
                    orderabilityType = OrderabilityType.PREORDER,
                    expectedShipDate = PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 5, 1)),
                ),
                option(SECOND_OPTION_TOKEN),
            ),
        )

        val decision = resolve(
            product = product,
            fallback = DEFAULT_SHIP_WINDOW,
            posProductOptionIdsByOptionToken = mapOf(
                FIRST_OPTION_TOKEN to FIRST_POS_PRODUCT_OPTION_ID,
                SECOND_OPTION_TOKEN to SECOND_POS_PRODUCT_OPTION_ID,
            ),
        )

        with(decision as PreorderFieldsPushDecision.Update) {
            assertThat(optionFieldsByOptionToken.keys).containsExactly(SECOND_OPTION_TOKEN)
            assertThat(alreadyPreorderOptionTokens).containsExactly(FIRST_OPTION_TOKEN)
        }
    }

    @Test
    fun `skips when every option that became a preorder is already a preorder or deleted`() {
        val product = product(
            LifecycleState.PUBLISHED,
            listOf(
                option(FIRST_OPTION_TOKEN, orderabilityType = OrderabilityType.PREORDER),
                option(SECOND_OPTION_TOKEN, lifecycleState = LifecycleState.SOFT_DELETED),
            ),
        )

        val decision = resolve(
            product = product,
            fallback = DEFAULT_SHIP_WINDOW,
            posProductOptionIdsByOptionToken = mapOf(
                FIRST_OPTION_TOKEN to FIRST_POS_PRODUCT_OPTION_ID,
                SECOND_OPTION_TOKEN to SECOND_POS_PRODUCT_OPTION_ID,
            ),
        )

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
        assertThat(decision.alreadyPreorderOptionTokens).containsExactly(FIRST_OPTION_TOKEN)
    }

    @Test
    fun `keeps the Faire dates of a draft product's preorder when the brand deadline for the Shopify date has passed`() {
        val product = product(
            LifecycleState.DRAFT,
            listOf(
                option(
                    token = FIRST_OPTION_TOKEN,
                    orderabilityType = OrderabilityType.PREORDER,
                    expectedShipDate = PreorderDateFormatConverter.toEpochMillis(LocalDate.of(2027, 5, 1)),
                ),
            ),
        )

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            productTitle = "Preorder Lamp, ships January 2027",
        )

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
        assertThat(decision.alreadyPreorderOptionTokens).containsExactly(FIRST_OPTION_TOKEN)
    }

    @Test
    fun `leaves an option of a published product with no ship date as it is when the brand imports preorders as drafts`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(product, fallback = PreorderMissingShipWindowFallback.ImportAsDraft)

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
        assertThat(decision.alreadyPreorderOptionTokens).isEmpty()
    }

    @Test
    fun `leaves an option of an unpublished product with no ship date as it is when the brand imports preorders as drafts`() {
        val product = product(LifecycleState.UNPUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(product, fallback = PreorderMissingShipWindowFallback.ImportAsDraft)

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
        assertThat(decision.alreadyPreorderOptionTokens).isEmpty()
    }

    @Test
    fun `dates an unpublished product from Shopify when the brand imports preorders as drafts`() {
        val product = product(LifecycleState.UNPUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            productTitle = "Preorder Lamp, ships March 2027",
        )

        assertThat(decision).isEqualTo(updateFirstOption(MARCH_SHIP_DATE_FIELDS))
    }

    @Test
    fun `dates a published product from Shopify when the brand imports preorders as drafts`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            productTitle = "Preorder Lamp, ships March 2027",
        )

        assertThat(decision).isEqualTo(updateFirstOption(MARCH_SHIP_DATE_FIELDS))
    }

    @Test
    fun `pushes only the dated options of a published product and leaves the undated ones as they are`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN), option(SECOND_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.ImportAsDraft,
            posProductOptionIdsByOptionToken = mapOf(
                FIRST_OPTION_TOKEN to FIRST_POS_PRODUCT_OPTION_ID,
                SECOND_OPTION_TOKEN to SECOND_POS_PRODUCT_OPTION_ID,
            ),
            optionValuesByPosProductOptionId = mapOf(SECOND_POS_PRODUCT_OPTION_ID to listOf("Blue, ships March 2027")),
        )

        assertThat((decision as PreorderFieldsPushDecision.Update).optionFieldsByOptionToken.keys)
            .containsExactly(SECOND_OPTION_TOKEN)
    }

    @Test
    fun `makes the options of a draft product undated preorders when the brand imports preorders as drafts`() {
        val product = product(LifecycleState.DRAFT, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.ImportAsDraft,
        )

        assertThat(decision).isEqualTo(updateFirstOption(UNDATED_PREORDER_FIELDS))
    }

    @Test
    fun `leaves an option of a published product with no ship date as it is when the brand has no fallback configured`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(product, fallback = PreorderMissingShipWindowFallback.FallbackNotConfigured)

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
    }

    @Test
    fun `makes the options of a draft product undated preorders when the brand has no fallback configured`() {
        val product = product(LifecycleState.DRAFT, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(
            product = product,
            fallback = PreorderMissingShipWindowFallback.FallbackNotConfigured,
        )

        assertThat(decision).isEqualTo(updateFirstOption(UNDATED_PREORDER_FIELDS))
    }

    @Test
    fun `skips a deleted product`() {
        val product = product(LifecycleState.SOFT_DELETED, listOf(option(FIRST_OPTION_TOKEN)))

        val decision = resolve(product, fallback = DEFAULT_SHIP_WINDOW)

        assertThat(decision).isInstanceOf(PreorderFieldsPushDecision.Skip::class.java)
    }

    @Test
    fun `throws when an option that became a preorder comes back without an orderability type`() {
        val product = product(LifecycleState.PUBLISHED, listOf(option(FIRST_OPTION_TOKEN, orderabilityType = null)))

        assertThatThrownBy { resolve(product, fallback = DEFAULT_SHIP_WINDOW) }
            .isIllegalStateException("Faire option ${FIRST_OPTION_TOKEN.id} of product null has no orderability type")
    }

    @Test
    fun `ignores a missing orderability type on options that did not become preorders`() {
        val product = product(
            LifecycleState.PUBLISHED,
            listOf(option(FIRST_OPTION_TOKEN), option(SECOND_OPTION_TOKEN, orderabilityType = null)),
        )

        val decision = resolve(product, fallback = DEFAULT_SHIP_WINDOW)

        assertThat(decision).isEqualTo(updateFirstOption(DEFAULT_SHIP_WINDOW_FIELDS))
    }

    private fun resolve(
        product: InternalProduct,
        fallback: PreorderMissingShipWindowFallback,
        productTitle: String = "Preorder Lamp",
        posProductOptionIdsByOptionToken: Map<Token<PRODUCT_OPTION>, Id<DbPosProductOption>> =
            mapOf(FIRST_OPTION_TOKEN to FIRST_POS_PRODUCT_OPTION_ID),
        optionValuesByPosProductOptionId: Map<Id<DbPosProductOption>, List<String>> = mapOf(),
    ): PreorderFieldsPushDecision {
        return resolver.resolve(
            brandToken = BRAND_TOKEN,
            product = product,
            posProductOptionIdsByOptionToken = posProductOptionIdsByOptionToken,
            signalFields = ProductPreorderSignalFields(
                title = productTitle,
                descriptionHtml = null,
                tags = setOf(),
                templateSuffix = null,
                variants = listOf(FIRST_POS_PRODUCT_OPTION_ID, SECOND_POS_PRODUCT_OPTION_ID).map { posProductOptionId ->
                    VariantPreorderSignalFields(
                        posProductOptionId = posProductOptionId,
                        optionValues = optionValuesByPosProductOptionId[posProductOptionId].orEmpty(),
                        preorderSellingPlans = listOf(),
                    )
                },
            ),
            preorderDateSettings = PreorderDateSettings(
                brandPreorderKeywords = PreorderKeywords.of(listOf("preorder")),
                missingShipWindowFallback = fallback,
                orderDeadlineRule = ORDER_DEADLINE_RULE,
            ),
            brandLocale = BrandLocale.UNKNOWN,
        )
    }

    private fun updateFirstOption(optionFields: PreorderOptionFields): PreorderFieldsPushDecision {
        return PreorderFieldsPushDecision.Update(
            optionFieldsByOptionToken = mapOf(FIRST_OPTION_TOKEN to optionFields),
            alreadyPreorderOptionTokens = setOf(),
        )
    }

    private fun product(lifecycleState: LifecycleState, options: List<InternalProductOption>): InternalProduct {
        return InternalProduct(lifecycleState = lifecycleState, options = options)
    }

    private fun option(
        token: Token<PRODUCT_OPTION>,
        orderabilityType: OrderabilityType? = OrderabilityType.IMMEDIATE,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
        expectedShipDate: Long? = null,
    ): InternalProductOption {
        return InternalProductOption(
            token = token.id,
            orderabilityType = orderabilityType,
            lifecycleState = lifecycleState,
            expectedShipDate = expectedShipDate,
        )
    }
}
