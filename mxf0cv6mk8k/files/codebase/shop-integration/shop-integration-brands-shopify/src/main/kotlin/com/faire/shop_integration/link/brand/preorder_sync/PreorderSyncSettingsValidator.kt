package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.shop_integration.preorder_sync.PreorderSyncSettingLimits
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.PreorderSyncSettings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_SHIP_WINDOW_START_DAYS = 0
private const val MIN_ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW = 1

private const val SIGNAL_SOURCES_FIELD = "preorderSignalSources"
private const val SYNC_MODE_FIELD = "preorderProductSyncMode"
private const val FEEDBACK_FIELD = "unsupportedPreorderSourceFeedback"
private const val MISSING_SHIP_WINDOW_HANDLING_FIELD = "missingShipWindowHandling"
private const val SHIP_WINDOW_START_FIELD = "defaultShipWindowStartDaysAfterBecomingPreorder"
private const val SHIP_WINDOW_END_FIELD = "defaultShipWindowEndDaysAfterStart"
private const val ORDER_DEADLINE_FIELD = "orderDeadline"
private const val ORDER_DEADLINE_DAYS_FIELD = "orderDeadlineDaysBeforeShipWindow"
private const val SELLING_PLAN_MATCH_HANDLING_FIELD = "sellingPlanMatchHandling"

@Singleton
internal class PreorderSyncSettingsValidator @Inject constructor(
    private val settings: Settings,
) {
    /**
     * Checks a brand's Shopify preorder sync preferences before they are saved. The first rule that fails rejects
     * the request with a bad request error naming the field to fix.
     *
     * - A sync mode must be chosen: sync preorder products as preorders, or as available to ship.
     * - When products sync as preorders, at least one preorder signal source must be chosen. When they sync as
     *   available to ship, signal sources are optional. Any that are sent are validated the same way in both modes,
     *   and no source can be chosen twice.
     * - Keywords are only allowed on the title, description, tags, and theme template sources, and each of those
     *   needs at least one. Keywords cannot be blank or repeat within a source (ignoring case and spaces). A source
     *   can have at most `PREORDER_SYNC_SETTING_LIMITS.maxPreorderKeywordsPerSignal` keywords, each at most
     *   `PREORDER_SYNC_SETTING_LIMITS.maxPreorderKeywordLength` characters.
     * - Feedback on how the brand marks preorders is required when they choose "other" and not allowed otherwise.
     *   It can be at most `PREORDER_SYNC_SETTING_LIMITS.maxUnsupportedPreorderSourceFeedbackLength` characters, and
     *   blank feedback counts as none.
     * - When products sync as preorders, the brand must say what to do with products that have no ship window:
     *   - with a default ship window, its start is required and its length is optional; without a length the
     *     window starts and ends on the start day; it can start from the day the product becomes a preorder and
     *     must end within `PREORDER_SYNC_SETTING_LIMITS.maxShipWindowEndDaysAfterBecomingPreorder` days of becoming
     *     a preorder;
     *   - when importing such products as drafts, no default ship window can be given.
     * - When products sync as preorders, an order deadline must be chosen. A number of days before the ship window
     *   is required for the "days before ship window" deadline and not allowed for the others. It must be at least
     *   one day and at most `PREORDER_SYNC_SETTING_LIMITS.maxShipWindowEndDaysAfterBecomingPreorder`, and with a
     *   default ship window it cannot put the deadline before the product becomes a preorder.
     * - When products sync as available to ship, no ship window or order deadline answers can be given.
     * - When products sync as preorders with the preorder app source, the brand must say what to do with variants
     *   whose only match is a preorder selling plan. The answer is not allowed in any other case.
     */
    fun validate(brandToken: Token<BRAND>, preorderSyncSettings: PreorderSyncSettings) {
        val preorderSettingLimits = settings.get(brandToken, ShopIntegrationSetting.PREORDER_SYNC_SETTING_LIMITS)
        val syncMode = validateSyncMode(preorderSyncSettings.preorderProductSyncMode)
        val selectedPreorderSignals = PreorderSignalSourcesValidator.validate(
            preorderSignalSources = preorderSyncSettings.preorderSignalSources,
            preorderSyncSettingLimits = preorderSettingLimits,
        )
        if (syncMode == PreorderProductSyncMode.SYNC_AS_PREORDER && selectedPreorderSignals.isEmpty()) {
            throw badRequest("At least one preorder signal source is required", fieldName = SIGNAL_SOURCES_FIELD)
        }
        validateFeedback(
            unsupportedPreorderSourceFeedback = preorderSyncSettings.unsupportedPreorderSourceFeedback,
            selectedPreorderSignals = selectedPreorderSignals,
            maxFeedbackLength = preorderSettingLimits.maxUnsupportedPreorderSourceFeedbackLength!!,
        )
        when (syncMode) {
            PreorderProductSyncMode.SYNC_AS_PREORDER -> {
                validateShipWindow(preorderSyncSettings, preorderSettingLimits)
                validateOrderDeadline(preorderSyncSettings, preorderSettingLimits)
            }
            PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP -> requirePreorderDateFieldsEmpty(preorderSyncSettings)
        }
        validateSellingPlanMatchHandling(
            sellingPlanMatchHandling = preorderSyncSettings.sellingPlanMatchHandling,
            asksAboutSellingPlanOnlyMatches = syncMode == PreorderProductSyncMode.SYNC_AS_PREORDER &&
                PreorderSignalSource.PREORDER_APP in selectedPreorderSignals,
        )
    }

    private fun validateSyncMode(
        syncMode: PreorderSyncSettings.PreorderProductSyncMode?,
    ): PreorderProductSyncMode = when (syncMode) {
        PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_PREORDER -> PreorderProductSyncMode.SYNC_AS_PREORDER
        PreorderSyncSettings.PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP ->
            PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP
        null,
        PreorderSyncSettings.PreorderProductSyncMode.PREORDER_PRODUCT_SYNC_MODE_UNKNOWN,
        -> throw badRequest("$SYNC_MODE_FIELD is required", fieldName = SYNC_MODE_FIELD)
    }

    private fun validateFeedback(
        unsupportedPreorderSourceFeedback: String?,
        selectedPreorderSignals: Set<PreorderSignalSource>,
        maxFeedbackLength: Int,
    ) {
        val feedback = unsupportedPreorderSourceFeedback?.trim()?.takeIf { it.isNotEmpty() }
        if (PreorderSignalSource.OTHER !in selectedPreorderSignals) {
            if (feedback != null) {
                throw badRequest(
                    message = "$FEEDBACK_FIELD is only allowed with the OTHER signal source",
                    fieldName = FEEDBACK_FIELD,
                )
            }
            return
        }
        if (feedback == null) {
            throw badRequest("$FEEDBACK_FIELD is required", fieldName = FEEDBACK_FIELD)
        }
        if (feedback.length > maxFeedbackLength) {
            throw badRequest(
                message = "$FEEDBACK_FIELD must be at most $maxFeedbackLength characters",
                fieldName = FEEDBACK_FIELD,
            )
        }
    }

    private fun validateSellingPlanMatchHandling(
        sellingPlanMatchHandling: PreorderSyncSettings.SellingPlanMatchHandling?,
        asksAboutSellingPlanOnlyMatches: Boolean,
    ) {
        val isAnswered = sellingPlanMatchHandling != null &&
            sellingPlanMatchHandling !=
            PreorderSyncSettings.SellingPlanMatchHandling.SELLING_PLAN_MATCH_HANDLING_UNKNOWN
        if (asksAboutSellingPlanOnlyMatches && !isAnswered) {
            throw badRequest(
                message = "$SELLING_PLAN_MATCH_HANDLING_FIELD is required",
                fieldName = SELLING_PLAN_MATCH_HANDLING_FIELD,
            )
        }
        if (!asksAboutSellingPlanOnlyMatches && sellingPlanMatchHandling != null) {
            throw badRequest(
                message = "$SELLING_PLAN_MATCH_HANDLING_FIELD is only allowed with SYNC_AS_PREORDER and the " +
                    "PREORDER_APP signal source",
                fieldName = SELLING_PLAN_MATCH_HANDLING_FIELD,
            )
        }
    }

    private fun validateShipWindow(
        preorderSyncSettings: PreorderSyncSettings,
        preorderSettingLimits: PreorderSyncSettingLimits,
    ) {
        val startDaysAfterBecomingPreorder = preorderSyncSettings.defaultShipWindowStartDaysAfterBecomingPreorder
        val endDaysAfterStart = preorderSyncSettings.defaultShipWindowEndDaysAfterStart
        when (preorderSyncSettings.missingShipWindowHandling) {
            PreorderSyncSettings.MissingShipWindowHandling.DEFAULT_SHIP_WINDOW ->
                validateDefaultShipWindow(
                    startDaysAfterBecomingPreorder = startDaysAfterBecomingPreorder,
                    endDaysAfterStart = endDaysAfterStart,
                    maxEndDaysAfterBecomingPreorder = preorderSettingLimits.maxShipWindowEndDaysAfterBecomingPreorder!!,
                )
            PreorderSyncSettings.MissingShipWindowHandling.IMPORT_AS_DRAFT ->
                if (startDaysAfterBecomingPreorder != null || endDaysAfterStart != null) {
                    throw badRequest(
                        message = "Default ship window days are only allowed with DEFAULT_SHIP_WINDOW",
                        fieldName = MISSING_SHIP_WINDOW_HANDLING_FIELD,
                    )
                }
            null,
            PreorderSyncSettings.MissingShipWindowHandling.MISSING_SHIP_WINDOW_HANDLING_UNKNOWN,
            -> throw badRequest(
                message = "$MISSING_SHIP_WINDOW_HANDLING_FIELD is required",
                fieldName = MISSING_SHIP_WINDOW_HANDLING_FIELD,
            )
        }
    }

    private fun validateDefaultShipWindow(
        startDaysAfterBecomingPreorder: Int?,
        endDaysAfterStart: Int?,
        maxEndDaysAfterBecomingPreorder: Int,
    ) {
        if (startDaysAfterBecomingPreorder == null) {
            throw badRequest("$SHIP_WINDOW_START_FIELD is required", fieldName = SHIP_WINDOW_START_FIELD)
        }
        if (startDaysAfterBecomingPreorder !in MIN_SHIP_WINDOW_START_DAYS..maxEndDaysAfterBecomingPreorder) {
            throw badRequest(
                message = "$SHIP_WINDOW_START_FIELD must be between " +
                    "$MIN_SHIP_WINDOW_START_DAYS and $maxEndDaysAfterBecomingPreorder",
                fieldName = SHIP_WINDOW_START_FIELD,
            )
        }
        if (endDaysAfterStart == null) {
            return
        }
        if (endDaysAfterStart < 0) {
            throw badRequest("$SHIP_WINDOW_END_FIELD must not be negative", fieldName = SHIP_WINDOW_END_FIELD)
        }
        val maxEndDaysAfterStart = maxEndDaysAfterBecomingPreorder - startDaysAfterBecomingPreorder
        if (endDaysAfterStart > maxEndDaysAfterStart) {
            throw badRequest(
                message = "The default ship window must end within $maxEndDaysAfterBecomingPreorder days",
                fieldName = SHIP_WINDOW_END_FIELD,
            )
        }
    }

    private fun validateOrderDeadline(
        preorderSyncSettings: PreorderSyncSettings,
        preorderSettingLimits: PreorderSyncSettingLimits,
    ) {
        val deadlineDaysBeforeShip = preorderSyncSettings.orderDeadlineDaysBeforeShipWindow
        val startDaysAfterBecomingPreorder = preorderSyncSettings.defaultShipWindowStartDaysAfterBecomingPreorder
        when (preorderSyncSettings.orderDeadline) {
            PreorderSyncSettings.OrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START,
            PreorderSyncSettings.OrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START,
            -> if (deadlineDaysBeforeShip != null) {
                throw badRequest(
                    message = "$ORDER_DEADLINE_DAYS_FIELD is only allowed with UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START",
                    fieldName = ORDER_DEADLINE_DAYS_FIELD,
                )
            }
            PreorderSyncSettings.OrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START -> {
                if (deadlineDaysBeforeShip == null) {
                    throw badRequest("$ORDER_DEADLINE_DAYS_FIELD is required", fieldName = ORDER_DEADLINE_DAYS_FIELD)
                }
                validateDeadlineDaysBeforeShipWindow(
                    deadlineDaysBeforeShip = deadlineDaysBeforeShip,
                    startDaysAfterBecomingPreorder = startDaysAfterBecomingPreorder,
                    maxEndDaysAfterBecomingPreorder = preorderSettingLimits.maxShipWindowEndDaysAfterBecomingPreorder!!,
                )
            }
            null,
            PreorderSyncSettings.OrderDeadline.ORDER_DEADLINE_UNKNOWN,
            -> throw badRequest("$ORDER_DEADLINE_FIELD is required", fieldName = ORDER_DEADLINE_FIELD)
        }
    }

    private fun validateDeadlineDaysBeforeShipWindow(
        deadlineDaysBeforeShip: Int,
        startDaysAfterBecomingPreorder: Int?,
        maxEndDaysAfterBecomingPreorder: Int,
    ) {
        if (deadlineDaysBeforeShip !in MIN_ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW..maxEndDaysAfterBecomingPreorder) {
            throw badRequest(
                message = "$ORDER_DEADLINE_DAYS_FIELD must be between " +
                    "$MIN_ORDER_DEADLINE_DAYS_BEFORE_SHIP_WINDOW and $maxEndDaysAfterBecomingPreorder",
                fieldName = ORDER_DEADLINE_DAYS_FIELD,
            )
        }
        if (startDaysAfterBecomingPreorder != null && deadlineDaysBeforeShip > startDaysAfterBecomingPreorder) {
            throw badRequest(
                message = "$ORDER_DEADLINE_DAYS_FIELD must be at most $SHIP_WINDOW_START_FIELD, " +
                    "so the order deadline is not before the product becomes a preorder",
                fieldName = ORDER_DEADLINE_DAYS_FIELD,
            )
        }
    }

    private fun requirePreorderDateFieldsEmpty(preorderSyncSettings: PreorderSyncSettings) {
        val hasPreorderDateField = listOf(
            preorderSyncSettings.missingShipWindowHandling,
            preorderSyncSettings.defaultShipWindowStartDaysAfterBecomingPreorder,
            preorderSyncSettings.defaultShipWindowEndDaysAfterStart,
            preorderSyncSettings.orderDeadline,
            preorderSyncSettings.orderDeadlineDaysBeforeShipWindow,
        ).any { field -> field != null }
        if (hasPreorderDateField) {
            throw badRequest(
                message = "Ship window and order deadline fields are only allowed with SYNC_AS_PREORDER",
                fieldName = SYNC_MODE_FIELD,
            )
        }
    }
}
