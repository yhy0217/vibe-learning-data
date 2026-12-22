package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.orders.return_orders.CoreReturnOrderSetting
import com.faire.orders.return_orders.RealReturnableHolidayProducts
import com.faire.settings.SettingsMutator
import com.faire.settings.types.HolidayConfig
import com.faire.settings.types.HolidayNonReturnableKeywordsConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductNonReturnabilityUnitTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var realReturnableHolidayProducts: RealReturnableHolidayProducts

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `non-returnable keywords are correctly calculated within a single year`() {
        clock.setNow(DateTime(2025, 12, 15, 11, 12, 13))

        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    // Non-returnable because today is within 15 days before Holiday
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("Holiday", "Festive"),
                        holidayDate = "12/13",
                        cannotReturnDaysBefore = 15,
                        cannotReturnDaysAfter = 3,
                    ),
                    // Returnable because outside of non-returnable region
                    HolidayConfig(
                        holiday = "December 10",
                        keywords = setOf("Is Returnable"),
                        holidayDate = "12/10",
                        cannotReturnDaysBefore = 12,
                        cannotReturnDaysAfter = 3,
                    ),
                    // Non-returnable because today is within 3 days after Holiday
                    HolidayConfig(
                        holiday = "Chilling time",
                        keywords = setOf("Chilling"),
                        holidayDate = "12/29",
                        cannotReturnDaysBefore = 15,
                        cannotReturnDaysAfter = 3,
                    ),
                    // Returnable because outside of non-returnable region
                    HolidayConfig(
                        holiday = "Christmas Approaching",
                        keywords = setOf("Approaching"),
                        holidayDate = "12/30",
                        cannotReturnDaysBefore = 12,
                        cannotReturnDaysAfter = 2,
                    ),
                ),
            ),
        )

        assertThat(realReturnableHolidayProducts.findHolidayKeywordsInEffect()).hasSameElementsAs(
            setOf("Holiday", "Festive", "Chilling"),
        )
    }

    @Test
    fun `non-returnable keywords are correctly calculated when holiday is next year`() {
        clock.setNow(DateTime(2025, 12, 15, 11, 12, 13))

        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    // Non-returnable because today is within 15 days before Holiday
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("Holiday", "Festive"),
                        holidayDate = "01/01",
                        cannotReturnDaysBefore = 17,
                        cannotReturnDaysAfter = 3,
                    ),
                    // Returnable because outside of non-returnable region
                    HolidayConfig(
                        holiday = "January 1",
                        keywords = setOf("Is Returnable"),
                        holidayDate = "01/02",
                        cannotReturnDaysBefore = 14,
                        cannotReturnDaysAfter = 3,
                    ),
                ),
            ),
        )

        assertThat(realReturnableHolidayProducts.findHolidayKeywordsInEffect()).hasSameElementsAs(
            setOf("Holiday", "Festive"),
        )
    }

    @Test
    fun `non-returnable keywords are correctly calculated when holiday is previous year`() {
        clock.setNow(DateTime(2025, 1, 1, 11, 12, 13))

        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    // Non-returnable because today is within 15 days before Holiday
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("Holiday", "Festive"),
                        holidayDate = "12/31",
                        cannotReturnDaysBefore = 15,
                        cannotReturnDaysAfter = 3,
                    ),
                    // Returnable because outside of non-returnable region
                    HolidayConfig(
                        holiday = "December 10",
                        keywords = setOf("Is Returnable"),
                        holidayDate = "12/29",
                        cannotReturnDaysBefore = 15,
                        cannotReturnDaysAfter = 2,
                    ),
                ),
            ),
        )

        assertThat(realReturnableHolidayProducts.findHolidayKeywordsInEffect()).hasSameElementsAs(
            setOf("Holiday", "Festive"),
        )
    }

    @Test
    fun `non-returnable keywords work all year round when the date is missing`() {
        clock.setNow(DateTime(2025, 1, 1, 11, 12, 13))

        settingsMutator.writeSingleValue(
            CoreReturnOrderSetting.NON_RETURNABLE_HOLIDAY_KEYWORD_CONFIGS,
            HolidayNonReturnableKeywordsConfig(
                holidayConfigs = setOf(
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("Happy New Year"),
                        holidayDate = "01/01",
                        cannotReturnDaysBefore = 2,
                        cannotReturnDaysAfter = 2,
                    ),
                    HolidayConfig(
                        holiday = "Holiday",
                        keywords = setOf("Holiday", "Festive"),
                        holidayDate = null,
                        cannotReturnDaysBefore = 0,
                        cannotReturnDaysAfter = 0,
                    ),
                    HolidayConfig(
                        holiday = "Something Else",
                        keywords = setOf("Is Non Returnable"),
                        holidayDate = null,
                        cannotReturnDaysBefore = 0,
                        cannotReturnDaysAfter = 0,
                    ),
                ),
            ),
        )

        assertThat(realReturnableHolidayProducts.findHolidayKeywordsInEffect()).hasSameElementsAs(
            setOf("Happy New Year", "Holiday", "Festive", "Is Non Returnable"),
        )
    }
}
