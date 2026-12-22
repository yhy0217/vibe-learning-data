package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolverTestFactory
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_H127_XP_261215
import com.faire.retailers.discovery_speed.DiscoverySpeedXpSetting.DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205
import com.faire.settings.FakeSettings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryWave2ShippingCacheResolverTest {
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
    private val settings = FakeSettings.create(definitions = setOf(DiscoverySpeedXpSetting))
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val resolver = CheckoutSummaryWave2ShippingCacheResolver(
        discoverySpeedBundleH127XpResolver = DiscoverySpeedBundleH127XpResolverTestFactory.create(settings),
        sessionDataProvider = sessionDataProvider,
    )

    @BeforeEach
    fun setup() {
        settings.reset()
        every { sessionDataProvider.get() } returns retailerSessionData
        configureWave2AndUnified(wave2Enabled = false, unifiedEnabled = false)
    }

    @ParameterizedTest
    @CsvSource(
        "false, false, false",
        "true,  false, true",
        "false, true,  true",
        "true,  true,  true",
    )
    fun `checkout summary gates cache reads and 20-minute max entry age on wave 2 or unified xp`(
        wave2Enabled: Boolean,
        unifiedEnabled: Boolean,
        expectedEnabled: Boolean,
    ) {
        configureWave2AndUnified(wave2Enabled = wave2Enabled, unifiedEnabled = unifiedEnabled)

        val decision = resolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = false,
            isPerfDarkRead = false,
        )

        with(decision) {
            assertThat(shouldReadFromCache).isEqualTo(expectedEnabled)
            assertThat(maxCacheEntryAgeMillis).isEqualTo(
                if (expectedEnabled) Duration.ofMinutes(20).toMillis() else null,
            )
        }
    }

    @Test
    fun `checkout summary records only unified assignment when wave 2 is zero percent`() {
        settings.writeConfiguration(DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ZERO_PERCENT
                treatmentRatio = FIFTY_PERCENT
            }
        }
        settings.writeConfiguration(DISCOVERY_SPEED_BUNDLE_H127_XP_261215) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = ONE_HUNDRED_PERCENT
            }
        }

        val decision = resolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = false,
            isPerfDarkRead = false,
        )

        assertThat(decision.shouldReadFromCache).isTrue()
        settings.assertNoAssignments(DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205)
        settings.assertAssignments(DISCOVERY_SPEED_BUNDLE_H127_XP_261215, retailerSessionData)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `interstitial keeps cache reads without max entry age cap regardless of wave 2 or unified xp`(
        isWave2Enabled: Boolean,
    ) {
        configureWave2AndUnified(wave2Enabled = isWave2Enabled, unifiedEnabled = false)

        val decision = resolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = true,
            isPerfDarkRead = false,
        )

        with(decision) {
            assertThat(shouldReadFromCache).isTrue()
            assertThat(maxCacheEntryAgeMillis).isNull()
        }
    }

    @ParameterizedTest
    @CsvSource(
        "false, false, false",
        "true,  false, true",
        "false, true,  true",
    )
    fun `perf dark reads evaluate wave 2 or unified xp read-only and apply 20-minute max entry age`(
        wave2Enabled: Boolean,
        unifiedEnabled: Boolean,
        expectedEnabled: Boolean,
    ) {
        configureWave2AndUnified(wave2Enabled = wave2Enabled, unifiedEnabled = unifiedEnabled)

        val decision = resolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = false,
            isPerfDarkRead = true,
        )

        with(decision) {
            assertThat(shouldReadFromCache).isEqualTo(expectedEnabled)
            assertThat(maxCacheEntryAgeMillis).isEqualTo(
                if (expectedEnabled) Duration.ofMinutes(20).toMillis() else null,
            )
        }
        settings.assertNoAssignments(DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205)
        settings.assertNoAssignments(DISCOVERY_SPEED_BUNDLE_H127_XP_261215)
    }

    @Test
    fun `missing session data treats wave 2 xp as disabled and skips cache reads`() {
        every { sessionDataProvider.get() } returns null

        val decision = resolver.resolveForCheckoutSummary(
            isCheckoutInterstitial = false,
            isPerfDarkRead = false,
        )

        with(decision) {
            assertThat(shouldReadFromCache).isFalse()
            assertThat(maxCacheEntryAgeMillis).isNull()
        }
    }

    private fun configureWave2AndUnified(wave2Enabled: Boolean, unifiedEnabled: Boolean) {
        settings.writeConfiguration(DISCOVERY_SPEED_BUNDLE_WAVE_2_XP_261205) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = if (wave2Enabled) ONE_HUNDRED_PERCENT else ZERO_PERCENT
            }
        }
        settings.writeConfiguration(DISCOVERY_SPEED_BUNDLE_H127_XP_261215) {
            abTest(controlValue = false, treatmentValue = true) {
                traffic = ONE_HUNDRED_PERCENT
                treatmentRatio = if (unifiedEnabled) ONE_HUNDRED_PERCENT else ZERO_PERCENT
            }
        }
    }
}
