package com.faire.settings

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.EasyPostSettingConfigurationModule.Companion.EASYPOST_CARRIER_ACCOUNTS_DEFAULT
import com.faire.settings.EasyPostSettingConfigurationModule.Companion.EASYPOST_CARRIER_ACCOUNTS_MAP
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostSettingConfigurationModuleTest {
    @Test
    fun `should not have duplicate carrier accounts`() {
        val carrierAccounts = EASYPOST_CARRIER_ACCOUNTS_MAP.values.flatten() + EASYPOST_CARRIER_ACCOUNTS_DEFAULT
        assertThat(carrierAccounts.size).isEqualTo(carrierAccounts.toSet().size)
    }

    @Test
    fun `should contain launched countries and they should not be empty`() {
        val countries = listOf(
            Country.BEL,
            Country.DEU,
            Country.DNK,
            Country.ESP,
            Country.FIN,
            Country.FRA,
            Country.GBR,
            Country.ITA,
            Country.NLD,
            Country.PRT,
            Country.SWE,
            Country.IRL,
            Country.AUT,
            Country.CAN,
        )
        for (country in countries) {
            assertThat(EASYPOST_CARRIER_ACCOUNTS_MAP.containsKey(country)).isTrue()
            assertThat(EASYPOST_CARRIER_ACCOUNTS_MAP[country]).isNotEmpty()
        }
    }

    @Test
    fun `default should not be empty`() {
        assertThat(EASYPOST_CARRIER_ACCOUNTS_DEFAULT).isNotEmpty()
    }
}
