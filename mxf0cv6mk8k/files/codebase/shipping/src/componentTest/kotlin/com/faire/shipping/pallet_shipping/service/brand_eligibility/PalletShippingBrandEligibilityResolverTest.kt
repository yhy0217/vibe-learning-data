package com.faire.shipping.pallet_shipping.service.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.proto.shipping.PalletBrandEligibilitySourceEnum.PalletBrandEligibilitySource
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_PALLET_SHIPPING_SOYO_BRAND_260921
import com.faire.shipments.CoreShipmentSetting.PALLET_BRAND_ELIGIBILITY_SOURCE
import com.faire.shipping.pallet_shipping.TestPalletShippingBrandEligibilityModule
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.DbPalletShippingBrandEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private const val ENABLED_BUCKET = "enabled"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityResolverTest {
    @MiskTestModule
    val module = TestPalletShippingBrandEligibilityModule()

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var resolver: PalletShippingBrandEligibilityResolver

    private val settingOnlyBrandToken = Token.generate<BRAND>()
    private val tableOnlyBrandToken = Token.generate<BRAND>()
    private val ineligibleBrandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeConfiguration(ENABLE_PALLET_SHIPPING_SOYO_BRAND_260921) {
            segments {
                testSegment(ENABLED_BUCKET) { directValue { true } }
                default { directValue { false } }
            }
        }
        settingsMutator.override(settingOnlyBrandToken, ENABLE_PALLET_SHIPPING_SOYO_BRAND_260921, ENABLED_BUCKET)
        createRow(tableOnlyBrandToken, isEligibleFromDag = false, adminOverride = true)
        createRow(ineligibleBrandToken, isEligibleFromDag = true, adminOverride = false)
    }

    @Test
    fun `the default source follows the brand setting only`() {
        assertThat(isEligible()).containsExactlyInAnyOrderEntriesOf(
            mapOf(settingOnlyBrandToken to true, tableOnlyBrandToken to false, ineligibleBrandToken to false),
        )
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sourceCases")
    fun `each source reads eligibility from the setting, the table, both or neither`(sourceCase: SourceCase) {
        settingsMutator.writeSingleValue(PALLET_BRAND_ELIGIBILITY_SOURCE, sourceCase.source)

        assertThat(isEligible()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                settingOnlyBrandToken to sourceCase.isSettingOnlyBrandEligible,
                tableOnlyBrandToken to sourceCase.isTableOnlyBrandEligible,
                ineligibleBrandToken to false,
            ),
        )
    }

    private fun isEligible(): Map<Token<BRAND>, Boolean> {
        return resolver.isEligible(setOf(settingOnlyBrandToken, tableOnlyBrandToken, ineligibleBrandToken))
    }

    private fun createRow(brandToken: Token<BRAND>, isEligibleFromDag: Boolean, adminOverride: Boolean?) {
        transactor.callPrimary { session ->
            DbPalletShippingBrandEligibility.Factory.create(
                session = session,
                brandToken = brandToken,
                isEligibleFromDag = isEligibleFromDag,
                adminOverride = adminOverride,
            )
        }
    }

    companion object {
        data class SourceCase(
            val source: PalletBrandEligibilitySource,
            val isSettingOnlyBrandEligible: Boolean,
            val isTableOnlyBrandEligible: Boolean,
        ) {
            override fun toString(): String = source.name
        }

        @JvmStatic
        fun sourceCases(): List<SourceCase> {
            return listOf(
                SourceCase(
                    PalletBrandEligibilitySource.SETTING,
                    isSettingOnlyBrandEligible = true,
                    isTableOnlyBrandEligible = false,
                ),
                SourceCase(
                    PalletBrandEligibilitySource.SETTING_OR_TABLE,
                    isSettingOnlyBrandEligible = true,
                    isTableOnlyBrandEligible = true,
                ),
                SourceCase(
                    PalletBrandEligibilitySource.TABLE,
                    isSettingOnlyBrandEligible = false,
                    isTableOnlyBrandEligible = true,
                ),
                SourceCase(
                    PalletBrandEligibilitySource.DISABLED,
                    isSettingOnlyBrandEligible = false,
                    isTableOnlyBrandEligible = false,
                ),
                SourceCase(
                    PalletBrandEligibilitySource.PALLET_BRAND_ELIGIBILITY_SOURCE_UNKNOWN,
                    isSettingOnlyBrandEligible = false,
                    isTableOnlyBrandEligible = false,
                ),
            )
        }
    }
}
