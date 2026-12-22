package com.faire.catalogs.product_change_history.recording

import com.faire.catalogs.product_change_history.service.recording.RealProductChangeHistorySettingsChecker
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.RETAIL_PRICE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class RealProductChangeHistorySettingsCheckerTest {
    private lateinit var settingsChecker: RealProductChangeHistorySettingsChecker

    private val settings = mockk<Settings>()

    private val testProductToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        settingsChecker = RealProductChangeHistorySettingsChecker(
            settings = settings,
        )
    }

    @Test
    fun `returns true when field type is enabled for product`() {
        every {
            settings.get(testProductToken, ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD)
        } returns setOf(
            LIFECYCLE_STATE,
            RETAIL_PRICE,
            WHOLESALE_PRICE,
        )

        val result = settingsChecker.isRecordingEnabledForFieldType(testProductToken, LIFECYCLE_STATE)

        assertThat(result).isTrue()
    }

    @Test
    fun `returns false when field type is disabled for product`() {
        every {
            settings.get(testProductToken, ENABLED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES_TO_RECORD)
        } returns setOf(
            LIFECYCLE_STATE,
            RETAIL_PRICE,
            WHOLESALE_PRICE,
        )

        val result = settingsChecker.isRecordingEnabledForFieldType(testProductToken, ON_HAND_INVENTORY)

        assertThat(result).isFalse()
    }
}
