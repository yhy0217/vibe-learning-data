package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.isBadRequest
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.preorder.PreorderConstants
import com.faire.proto.shop_integration.preorder_sync.PreorderSyncSettingLimits
import com.faire.settings.FakeSettings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PreorderSyncSettings
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.shop_integration.PreorderSignalSource as PreorderSignalSourceProto

private const val MAX_SHIP_WINDOW_END_DAYS = 730
private const val DAYS_PER_YEAR = 365
private val BRAND_TOKEN = "b_preorder_sync".toToken<BRAND>()
private const val ORDER_DEADLINE_BEFORE_PREORDER_MESSAGE =
    "orderDeadlineDaysBeforeShipWindow must be at most defaultShipWindowStartDaysAfterBecomingPreorder, " +
        "so the order deadline is not before the product becomes a preorder"
private const val SELLING_PLAN_MATCH_HANDLING_NOT_ALLOWED_MESSAGE =
    "sellingPlanMatchHandling is only allowed with SYNC_AS_PREORDER and the PREORDER_APP signal source"

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSyncSettingsValidatorTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))
    private val validator = PreorderSyncSettingsValidator(settings)

    @Test
    fun `accepts settings that sync as preorder with a preorder app and tags`() {
        assertThatCode { validator.validate(BRAND_TOKEN, validSettings()) }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts settings that sync as available to ship without date fields`() {
        assertThatCode { validator.validate(BRAND_TOKEN, availableToShipSettings()) }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts settings that sync as available to ship without signal sources`() {
        val settings = availableToShipSettings().copy(preorderSignalSources = listOf())

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `validates signal sources sent when syncing as available to ship`() {
        assertRejected(
            settings = availableToShipSettings().copy(
                preorderSignalSources = listOf(
                    PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TITLE),
                ),
            ),
            message = "Every keyword-based signal source needs at least one keyword",
        )
    }

    @Test
    fun `rejects settings that sync as preorder without signal sources`() {
        assertRejected(
            settings = validSettings().copy(preorderSignalSources = listOf()),
            message = "At least one preorder signal source is required",
        )
    }

    @Test
    fun `rejects a missing sync mode`() {
        assertRejected(validSettings().copy(preorderProductSyncMode = null), "preorderProductSyncMode is required")
    }

    @Test
    fun `rejects an unknown sync mode`() {
        assertRejected(
            settings = validSettings().copy(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode
                    .PREORDER_PRODUCT_SYNC_MODE_UNKNOWN,
            ),
            message = "preorderProductSyncMode is required",
        )
    }

    @Test
    fun `rejects date fields when syncing as available to ship`() {
        assertRejected(
            settings = validSettings().copy(
                preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
            ),
            message = "Ship window and order deadline fields are only allowed with SYNC_AS_PREORDER",
        )
    }

    @Test
    fun `rejects feedback without the OTHER source`() {
        assertRejected(
            settings = validSettings().copy(unsupportedPreorderSourceFeedback = "We use a spreadsheet"),
            message = "unsupportedPreorderSourceFeedback is only allowed with the OTHER signal source",
        )
    }

    @Test
    fun `accepts blank feedback without the OTHER source`() {
        val settings = validSettings().copy(unsupportedPreorderSourceFeedback = " ")

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects the OTHER source without feedback`() {
        assertRejected(
            settings = validSettings().copy(
                preorderSignalSources = listOf(otherSource()),
                unsupportedPreorderSourceFeedback = " ",
            ),
            message = "unsupportedPreorderSourceFeedback is required",
        )
    }

    @Test
    fun `rejects feedback over the length limit`() {
        assertRejected(
            settings = validSettings().copy(
                preorderSignalSources = listOf(otherSource()),
                unsupportedPreorderSourceFeedback = "a".repeat(1_001),
            ),
            message = "unsupportedPreorderSourceFeedback must be at most 1000 characters",
        )
    }

    @Test
    fun `accepts the review answer for selling-plan-only matches`() {
        val settings = validSettings().copy(
            sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW,
        )

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects the preorder app without an answer for selling-plan-only matches`() {
        assertRejected(
            settings = validSettings().copy(sellingPlanMatchHandling = null),
            message = "sellingPlanMatchHandling is required",
        )
    }

    @Test
    fun `rejects an unknown answer for selling-plan-only matches`() {
        assertRejected(
            settings = validSettings().copy(
                sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling
                    .SELLING_PLAN_MATCH_HANDLING_UNKNOWN,
            ),
            message = "sellingPlanMatchHandling is required",
        )
    }

    @Test
    fun `rejects an answer for selling-plan-only matches without the preorder app`() {
        assertRejected(
            settings = validSettings().copy(preorderSignalSources = listOf(tagsSource(keywords = listOf("preorder")))),
            message = SELLING_PLAN_MATCH_HANDLING_NOT_ALLOWED_MESSAGE,
        )
    }

    @Test
    fun `rejects an answer for selling-plan-only matches when syncing as available to ship`() {
        assertRejected(
            settings = availableToShipSettings().copy(
                sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.FLAG_FOR_REVIEW,
            ),
            message = SELLING_PLAN_MATCH_HANDLING_NOT_ALLOWED_MESSAGE,
        )
    }

    @Test
    fun `rejects a missing ship window handling`() {
        assertRejected(
            settings = validSettings().copy(missingShipWindowHandling = null),
            message = "missingShipWindowHandling is required",
        )
    }

    @Test
    fun `rejects default ship window days when importing as draft`() {
        assertRejected(
            settings = validSettings().copy(
                missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
            ),
            message = "Default ship window days are only allowed with DEFAULT_SHIP_WINDOW",
        )
    }

    @Test
    fun `rejects a default ship window without start days`() {
        assertRejected(
            settings = validSettings().copy(defaultShipWindowStartDaysAfterBecomingPreorder = null),
            message = "defaultShipWindowStartDaysAfterBecomingPreorder is required",
        )
    }

    @Test
    fun `accepts a default ship window without end days`() {
        val settings = validSettings().copy(defaultShipWindowEndDaysAfterStart = null)

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts a default ship window that starts at the limit without end days`() {
        val settings = validSettings().copy(
            defaultShipWindowStartDaysAfterBecomingPreorder = MAX_SHIP_WINDOW_END_DAYS,
            defaultShipWindowEndDaysAfterStart = null,
        )

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects start days below the minimum`() {
        assertRejected(
            settings = validSettings().copy(defaultShipWindowStartDaysAfterBecomingPreorder = -1),
            message = "defaultShipWindowStartDaysAfterBecomingPreorder must be between 0 and $MAX_SHIP_WINDOW_END_DAYS",
        )
    }

    @Test
    fun `accepts a ship window that starts when the product becomes a preorder`() {
        val settings = validSettings().copy(
            defaultShipWindowStartDaysAfterBecomingPreorder = 0,
            orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
            orderDeadlineDaysBeforeShipWindow = null,
        )

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects negative end days`() {
        assertRejected(
            settings = validSettings().copy(defaultShipWindowEndDaysAfterStart = -1),
            message = "defaultShipWindowEndDaysAfterStart must not be negative",
        )
    }

    @Test
    fun `rejects a default ship window that ends past the limit`() {
        assertRejected(
            settings = validSettings().copy(
                defaultShipWindowStartDaysAfterBecomingPreorder = MAX_SHIP_WINDOW_END_DAYS,
                defaultShipWindowEndDaysAfterStart = 1,
            ),
            message = "The default ship window must end within $MAX_SHIP_WINDOW_END_DAYS days",
        )
    }

    @Test
    fun `rejects a default ship window end that would overflow when added to the start`() {
        assertRejected(
            settings = validSettings().copy(
                defaultShipWindowStartDaysAfterBecomingPreorder = 1,
                defaultShipWindowEndDaysAfterStart = Int.MAX_VALUE,
            ),
            message = "The default ship window must end within $MAX_SHIP_WINDOW_END_DAYS days",
        )
    }

    @Test
    fun `rejects a missing order deadline`() {
        assertRejected(validSettings().copy(orderDeadline = null), "orderDeadline is required")
    }

    @Test
    fun `rejects order deadline days without UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START`() {
        assertRejected(
            settings = validSettings().copy(
                orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
            ),
            message = "orderDeadlineDaysBeforeShipWindow is only allowed with UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START",
        )
    }

    @Test
    fun `rejects UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START without days`() {
        assertRejected(
            settings = validSettings().copy(orderDeadlineDaysBeforeShipWindow = null),
            message = "orderDeadlineDaysBeforeShipWindow is required",
        )
    }

    @Test
    fun `rejects order deadline days outside the allowed range`() {
        assertRejected(
            settings = validSettings().copy(orderDeadlineDaysBeforeShipWindow = MAX_SHIP_WINDOW_END_DAYS + 1),
            message = "orderDeadlineDaysBeforeShipWindow must be between 1 and $MAX_SHIP_WINDOW_END_DAYS",
        )
    }

    @Test
    fun `accepts order deadline days equal to the ship window start days`() {
        val settings = validSettings().copy(
            defaultShipWindowStartDaysAfterBecomingPreorder = 7,
            orderDeadlineDaysBeforeShipWindow = 7,
        )

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects an order deadline before the product becomes a preorder`() {
        assertRejected(
            settings = validSettings().copy(
                defaultShipWindowStartDaysAfterBecomingPreorder = 7,
                orderDeadlineDaysBeforeShipWindow = 8,
            ),
            message = ORDER_DEADLINE_BEFORE_PREORDER_MESSAGE,
        )
    }

    @Test
    fun `rejects any order deadline days when the ship window starts when the product becomes a preorder`() {
        assertRejected(
            settings = validSettings().copy(
                defaultShipWindowStartDaysAfterBecomingPreorder = 0,
                orderDeadlineDaysBeforeShipWindow = 1,
            ),
            message = ORDER_DEADLINE_BEFORE_PREORDER_MESSAGE,
        )
    }

    @Test
    fun `accepts order deadline days without a default ship window`() {
        val settings = validSettings().copy(
            missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT,
            defaultShipWindowStartDaysAfterBecomingPreorder = null,
            defaultShipWindowEndDaysAfterStart = null,
            orderDeadlineDaysBeforeShipWindow = 30,
        )

        assertThatCode { validator.validate(BRAND_TOKEN, settings) }.doesNotThrowAnyException()
    }

    @Test
    fun `applies the limits from the setting`() {
        settings.writeSingleValue(
            ShopIntegrationSetting.PREORDER_SYNC_SETTING_LIMITS,
            defaultLimits().copy(maxPreorderKeywordsPerSignal = 1),
        )

        assertRejected(
            settings = validSettings().copy(
                preorderSignalSources = listOf(tagsSource(keywords = listOf("preorder", "pre-order"))),
            ),
            message = "At most 1 keywords are allowed per signal source",
        )
    }

    @Test
    fun `applies the max ship window end days from the setting`() {
        settings.writeSingleValue(
            ShopIntegrationSetting.PREORDER_SYNC_SETTING_LIMITS,
            defaultLimits().copy(maxShipWindowEndDaysAfterBecomingPreorder = 10),
        )

        assertRejected(
            settings = validSettings().copy(defaultShipWindowStartDaysAfterBecomingPreorder = 11),
            message = "defaultShipWindowStartDaysAfterBecomingPreorder must be between 0 and 10",
        )
    }

    @Test
    fun `the default max ship window end days matches the product editor's preorder limit`() {
        assertThat(defaultLimits().maxShipWindowEndDaysAfterBecomingPreorder)
            .isEqualTo(MAX_SHIP_WINDOW_END_DAYS)
            .isEqualTo(PreorderConstants.MAX_YEARS_IN_THE_FUTURE_PREORDER * DAYS_PER_YEAR)
    }

    private fun defaultLimits(): PreorderSyncSettingLimits =
        ShopIntegrationSetting.PREORDER_SYNC_SETTING_LIMITS.metadata.defaultValue

    private fun assertRejected(settings: PreorderSyncSettings, message: String) {
        assertThatThrownBy { validator.validate(BRAND_TOKEN, settings) }.isBadRequest(message)
    }

    private fun validSettings(): PreorderSyncSettings = PreorderSyncSettings(
        preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER,
        preorderSignalSources = listOf(preorderAppSource(), tagsSource(keywords = listOf("preorder"))),
        missingShipWindowHandling = PreorderSyncSettings.MissingShipWindowHandling.DEFAULT_SHIP_WINDOW,
        defaultShipWindowStartDaysAfterBecomingPreorder = 30,
        defaultShipWindowEndDaysAfterStart = 14,
        orderDeadline = PreorderSyncSettings.OrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START,
        orderDeadlineDaysBeforeShipWindow = 7,
        sellingPlanMatchHandling = PreorderSyncSettings.SellingPlanMatchHandling.CONVERT_TO_PREORDER,
    )

    private fun availableToShipSettings(): PreorderSyncSettings = PreorderSyncSettings(
        preorderProductSyncMode = PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP,
        preorderSignalSources = listOf(preorderAppSource(), tagsSource(keywords = listOf("preorder"))),
    )

    private fun preorderAppSource(): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.PREORDER_APP)

    private fun otherSource(): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.OTHER)

    private fun tagsSource(keywords: List<String>): PreorderSignalSourceProto =
        PreorderSignalSourceProto(source = PreorderSignalSourceProto.Source.TAGS, preorderKeywords = keywords)
}
