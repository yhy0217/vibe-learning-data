package com.faire.carts.promos

import com.faire.brand.promos.CartsBrandPromoCollectionFetcherDataLoader
import com.faire.brand.promos.CartsDarkReadPendingPromoEventResolver
import com.faire.carts.CartSetting.INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.retailers.dark_reads.PerfDarkReadsSetting.BRAND_PROMO_DARK_READ_ENABLED
import com.faire.retailers.dark_reads.PerfDarkReadsSetting.DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsBrandPromoCollectionFetcherDataLoaderTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var dataLoader: CartsBrandPromoCollectionFetcherDataLoader

    @Inject
    private lateinit var pendingPromoEventResolver: CartsDarkReadPendingPromoEventResolver

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: Clock

    private lateinit var marketEventType: PromotionalEventType
    private lateinit var brandToken: Token<BRAND>
    private lateinit var activePromoToken: Token<BRAND_PROMO_COLLECTION>
    private lateinit var pendingMarketPromoToken: Token<BRAND_PROMO_COLLECTION>
    private lateinit var pendingNonMarketPromoToken: Token<BRAND_PROMO_COLLECTION>

    @BeforeEach
    fun setUp() {
        val now = clock.currentDateTime()
        marketEventType = testSetupHelper.createPromotionalEvent(
            insiderEarlyAccessStartAt = now.plusDays(1),
            startAt = now.plusDays(2),
        ).event!!.eventType!!
        brandToken = testSetupHelper.createBrand().token

        activePromoToken = testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            startAt = now.minusDays(1),
            childPromos = listOf(createChildPromo()),
        ).token
        pendingMarketPromoToken = testSetupHelper.createMarketPromoCollection(
            brandToken = brandToken,
            childPromos = listOf(createChildPromo()),
        ).token
        pendingNonMarketPromoToken = testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            startAt = now.plusDays(1),
            childPromos = listOf(createChildPromo()),
        ).token

        settingsMutator.writeSingleValue(BRAND_PROMO_DARK_READ_ENABLED, true)
        settingsMutator.writeSingleValue(DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE, marketEventType)
    }

    @Test
    fun `non dark read requests only return active promo collections`() {
        assertThat(loadPromoCollectionTokens()).containsExactly(activePromoToken)
    }

    @Test
    fun `dark read requests never return pending promo collections`() {
        assertThat(asDarkRead { loadPromoCollectionTokens() }).containsExactly(activePromoToken)
    }

    @Test
    fun `dark read requests never return pending promo collections when loading without brand tokens`() {
        assertThat(asDarkRead { loadPromoCollectionTokens(brandTokens = null) })
            .contains(activePromoToken)
            .doesNotContain(pendingMarketPromoToken, pendingNonMarketPromoToken)
    }

    @Test
    fun `pending promo collections loaded by a dark read are not served to later requests`() {
        asDarkRead { loadPromoCollectionTokens() }

        val laterDarkReadTokens = asDarkRead { loadPromoCollectionTokens() }
        val laterRequestTokens = loadPromoCollectionTokens()

        assertThat(laterDarkReadTokens).containsExactly(activePromoToken)
        assertThat(laterRequestTokens).containsExactly(activePromoToken)
    }

    @Test
    fun `resolver returns the overridden event for dark read requests`() {
        assertThat(asDarkRead { pendingPromoEventResolver.resolve() }).isEqualTo(marketEventType)
    }

    @Test
    fun `resolver returns the overridden event even when it is not the next event`() {
        val otherEventType = PromotionalEventType.entries.first {
            it != marketEventType && it != PromotionalEventType.PROMOTIONAL_EVENT_TYPE_UNKNOWN
        }
        settingsMutator.writeSingleValue(DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE, otherEventType)

        assertThat(asDarkRead { pendingPromoEventResolver.resolve() }).isEqualTo(otherEventType)
    }

    @Test
    fun `resolver returns null for dark read requests when no event override is set`() {
        settingsMutator.writeSingleValue(
            DARK_READ_BRAND_PRODUCT_SEARCH_EVENT_TYPE_OVERRIDE,
            PromotionalEventType.PROMOTIONAL_EVENT_TYPE_UNKNOWN,
        )

        assertThat(asDarkRead { pendingPromoEventResolver.resolve() }).isNull()
    }

    @Test
    fun `resolver returns null for non dark read requests`() {
        assertThat(pendingPromoEventResolver.resolve()).isNull()
    }

    @Test
    fun `resolver returns null for dark read requests when the setting is off`() {
        settingsMutator.writeSingleValue(INCLUDE_PENDING_MARKET_PROMOS_IN_DARK_READS_261020, false)

        assertThat(asDarkRead { pendingPromoEventResolver.resolve() }).isNull()
    }

    @Test
    fun `resolver returns null for dark read requests when brand promo dark reads are off`() {
        settingsMutator.writeSingleValue(BRAND_PROMO_DARK_READ_ENABLED, false)

        assertThat(asDarkRead { pendingPromoEventResolver.resolve() }).isNull()
    }

    private fun loadPromoCollectionTokens(
        brandTokens: Collection<Token<BRAND>>? = listOf(brandToken),
    ): List<Token<BRAND_PROMO_COLLECTION>> {
        return dataLoader.getActivePromoCollectionsForBrands(
            types = setOf(BrandPromoCollection.Type.TIERED),
            programs = setOf(BrandPromoCollection.Program.BRAND_PROMOTION),
            minimumEndAt = clock.currentDateTime(),
            brandTokens = brandTokens,
        ).map { it.token!!.toToken<BRAND_PROMO_COLLECTION>() }
    }

    private fun <T> asDarkRead(block: () -> T): T {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(RequestInformation.PERF_DARK_READ_HEADER to "true"),
            enterActionScope = true,
            block = block,
        )
    }

    private fun createChildPromo() = testSetupHelper.createBrandPromo(
        minimumAmount = moneyOf(100_00L, CurrencyUnit.USD),
        discountBps = 10_00L,
    )
}
