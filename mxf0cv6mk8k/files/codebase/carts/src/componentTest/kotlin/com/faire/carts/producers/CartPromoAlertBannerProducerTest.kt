package com.faire.carts.producers

import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.PromoStatus
import com.faire.carts.CartBrandFixture
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.FakeEnvModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.carts.CartPromoAlertBanner
import com.faire.settings.DefaultSettingsModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartPromoAlertBannerProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            bind<CartBrandLoader>().to<TestCartBrandLoader>()
        }
    }

    @Inject
    private lateinit var producer: CartPromoAlertBannerProducer

    @Inject
    private lateinit var cartBrandLoader: TestCartBrandLoader

    @BeforeEach
    fun setup() {
        cartBrandLoader.reset()
    }

    private val firstPageRequest = requestWith(
        PaginatedFilteredBrandCartRetrievalParams(
            maxResults = 20,
            cursor = null,
            query = null,
            filterBrandCartsByKeys = setOf(),
            savedForLater = null,
            hasFbfBenefits = null,
        ),
    )

    @Test
    fun `returns no banner when the experiment is disabled`() {
        val entry = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 3)

        val banner = produce(listOf(entry), enabled = false)

        assertThat(banner).isNull()
    }

    @Test
    fun `returns no banner on a follow up page`() {
        val entry = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 3)

        val banner = produce(
            listOf(entry),
            request = requestWith(
                PaginatedFilteredBrandCartRetrievalParams(
                    maxResults = 20,
                    cursor = "next",
                    query = null,
                    filterBrandCartsByKeys = setOf(),
                    savedForLater = null,
                    hasFbfBenefits = null,
                ),
            ),
        )

        assertThat(banner).isNull()
    }

    @Test
    fun `returns no banner when no cart is ending soon or new`() {
        val entry = entry("Brand A", PromoStatus.NONE)

        val banner = produce(listOf(entry))

        assertThat(banner).isNull()
    }

    @Test
    fun `one ending soon promo`() {
        val entry = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 3, promoDescription = "Up to 15% off")

        val banner = produce(listOf(entry))!!

        assertThat(banner.title).isEqualTo("Promo ending soon")
        assertThat(banner.titleShort).isEqualTo("Promo ending soon")
        assertThat(banner.titleLineTwoShort).isNull()
        assertThat(banner.subtitle).isEqualTo("Brand A: Up to 15% off ends in 3 days")
        assertThat(banner.ctaText).isEqualTo("View cart")
        assertThat(banner.endingSoonCount).isEqualTo(1L)
        assertThat(banner.newCount).isEqualTo(0L)
    }

    @Test
    fun `one promo ending today`() {
        val entry = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 0, promoDescription = "Up to 15% off")

        val banner = produce(listOf(entry))!!

        assertThat(banner.subtitle).isEqualTo("Brand A: Up to 15% off ends today")
    }

    @Test
    fun `several ending soon promos list at most two brands`() {
        val entries = listOf(
            entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 2),
            entry("Brand B", PromoStatus.ENDING_SOON, daysLeft = 2),
            entry("Brand C", PromoStatus.ENDING_SOON, daysLeft = 2),
            entry("Brand D", PromoStatus.ENDING_SOON, daysLeft = 2),
        )

        val banner = produce(entries)!!

        assertThat(banner.title).isEqualTo("4 promos ending soon")
        assertThat(banner.subtitle)
            .isEqualTo("Brand A, Brand B, and 2 other brands in your cart have promos ending in 7 days or less.")
        assertThat(banner.ctaText).isEqualTo("View carts")
        assertThat(banner.endingSoonCount).isEqualTo(4L)
        assertThat(banner.newCount).isEqualTo(0L)
    }

    @Test
    fun `one new promo`() {
        val entry = entry("Brand A", PromoStatus.NEW, promoDescription = "Up to 15% off")

        val banner = produce(listOf(entry))!!

        assertThat(banner.title).isEqualTo("New promo added")
        assertThat(banner.subtitle).isEqualTo("Brand A: Up to 15% off")
        assertThat(banner.ctaText).isEqualTo("View cart")
        assertThat(banner.endingSoonCount).isEqualTo(0L)
        assertThat(banner.newCount).isEqualTo(1L)
    }

    @Test
    fun `several new promos`() {
        val entries = listOf(
            entry("Brand A", PromoStatus.NEW),
            entry("Brand B", PromoStatus.NEW),
        )

        val banner = produce(entries)!!

        assertThat(banner.title).isEqualTo("2 new promos added")
        assertThat(banner.subtitle).isEqualTo("Brand A and Brand B in your cart have new promos.")
        assertThat(banner.endingSoonCount).isEqualTo(0L)
        assertThat(banner.newCount).isEqualTo(2L)
    }

    @Test
    fun `mixed ending soon and new promos use two title lines`() {
        val entries = listOf(
            entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 2),
            entry("Brand B", PromoStatus.ENDING_SOON, daysLeft = 1),
            entry("Brand C", PromoStatus.NEW),
            entry("Brand D", PromoStatus.NEW),
        )

        val banner = produce(entries)!!

        assertThat(banner.titleShort).isEqualTo("2 promos ending soon.")
        assertThat(banner.titleLineTwoShort).isEqualTo("2 new promos added.")
        assertThat(banner.title).isEqualTo("2 promos ending soon. 2 new promos added.")
        assertThat(banner.subtitle).isEqualTo("Ending soon: Brand B and 1 other. New: Brand C and 1 other.")
        assertThat(banner.ctaText).isEqualTo("View carts")
        assertThat(banner.endingSoonCount).isEqualTo(2L)
        assertThat(banner.newCount).isEqualTo(2L)
    }

    @Test
    fun `orders named brands by soonest ending and newest start timestamp`() {
        val endingSoonEntries = listOf(
            entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 5),
            entry("Brand B", PromoStatus.ENDING_SOON, daysLeft = 1),
            entry("Brand C", PromoStatus.ENDING_SOON, daysLeft = 3),
            entry("Brand D", PromoStatus.ENDING_SOON, daysLeft = 6),
        )
        val endingSoonBanner = produce(endingSoonEntries)!!
        assertThat(endingSoonBanner.subtitle)
            .isEqualTo("Brand B, Brand C, and 2 other brands in your cart have promos ending in 7 days or less.")

        val newEntries = listOf(
            entry("Brand A", PromoStatus.NEW, saleStartedAtMillis = 100L),
            entry("Brand B", PromoStatus.NEW, saleStartedAtMillis = 300L),
            entry("Brand C", PromoStatus.NEW, saleStartedAtMillis = 200L),
        )
        val newBanner = produce(newEntries)!!
        assertThat(newBanner.subtitle)
            .isEqualTo("Brand B, Brand C, and 1 other brand in your cart have new promos.")
    }

    @Test
    fun `omits subtitle when single promo has no promo description`() {
        val endingSoonBanner = produce(listOf(entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 3)))!!
        assertThat(endingSoonBanner.title).isEqualTo("Promo ending soon")
        assertThat(endingSoonBanner.subtitle).isNull()

        val newBanner = produce(listOf(entry("Brand B", PromoStatus.NEW)))!!
        assertThat(newBanner.title).isEqualTo("New promo added")
        assertThat(newBanner.subtitle).isNull()
    }

    @Test
    fun `loads off-page brand names only for displayed brands and uses full unfiltered count`() {
        val onPage = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 5, onPage = true)
        val offPageSoonest = entry("Brand B", PromoStatus.ENDING_SOON, daysLeft = 1, onPage = false)
        val offPageSecond = entry("Brand C", PromoStatus.ENDING_SOON, daysLeft = 2, onPage = false)
        val offPageLast = entry("Brand D", PromoStatus.ENDING_SOON, daysLeft = 6, onPage = false)

        val banner = produce(listOf(onPage, offPageSoonest, offPageSecond, offPageLast))!!

        assertThat(banner.title).isEqualTo("4 promos ending soon")
        assertThat(banner.subtitle)
            .isEqualTo("Brand B, Brand C, and 2 other brands in your cart have promos ending in 7 days or less.")
        assertThat(cartBrandLoader.requestedTokens).containsExactlyInAnyOrder(
            offPageSoonest.entry.brandToken,
            offPageSecond.entry.brandToken,
        )
    }

    @Test
    fun `still returns the banner on page one when filters are applied and omits off-page single subtitle`() {
        val offPageSingle = entry("Brand A", PromoStatus.ENDING_SOON, daysLeft = 3, onPage = false)
        val filteredRequest = requestWith(
            PaginatedFilteredBrandCartRetrievalParams(
                maxResults = 20,
                cursor = null,
                query = "Other Brand",
                filterBrandCartsByKeys = setOf("ON_SALE"),
                savedForLater = null,
                hasFbfBenefits = null,
            ),
        )

        val banner = produce(listOf(offPageSingle), request = filteredRequest)!!

        assertThat(banner.title).isEqualTo("Promo ending soon")
        assertThat(banner.subtitle).isNull()
        assertThat(banner.ctaText).isEqualTo("View cart")
    }

    @Test
    fun `orders ending soon brands by exact earliestPromoEndAtMillis within the same daysLeft`() {
        val entries = listOf(
            entry("Brand Later", PromoStatus.ENDING_SOON, daysLeft = 2, earliestPromoEndAtMillis = 300_000L),
            entry("Brand Earliest", PromoStatus.ENDING_SOON, daysLeft = 2, earliestPromoEndAtMillis = 100_000L),
            entry("Brand Middle", PromoStatus.ENDING_SOON, daysLeft = 2, earliestPromoEndAtMillis = 200_000L),
        )

        val banner = produce(entries)!!

        assertThat(banner.title).isEqualTo("3 promos ending soon")
        assertThat(banner.subtitle).isEqualTo(
            "Brand Earliest, Brand Middle, and 1 other brand in your cart have promos ending in 7 days or less.",
        )
    }

    private fun produce(
        fixtures: List<TestBannerEntry>,
        enabled: Boolean = true,
        request: ValidatedGetCartRequest = firstPageRequest,
    ): CartPromoAlertBanner? {
        val onPageBrands = mutableMapOf<Token<BRAND>, CartBrand>()
        val promoDescriptions = mutableMapOf<Token<BRAND>, String>()
        for (fixture in fixtures) {
            val cartBrand = CartBrandFixture.create(token = fixture.entry.brandToken, name = fixture.brandName)
            if (fixture.onPage) {
                onPageBrands[fixture.entry.brandToken] = cartBrand
                if (fixture.promoDescription != null) {
                    promoDescriptions[fixture.entry.brandToken] = fixture.promoDescription
                }
            } else {
                cartBrandLoader.put(cartBrand)
            }
        }
        return producer.produces(
            activeCartPromoStatuses = fixtures.map { it.entry },
            cartBrands = onPageBrands,
            promoDescriptionsByBrandToken = promoDescriptions,
            validatedGetCartRequest = request,
            isOnSaleCartPrioritizationEnabled = enabled,
        )
    }

    private fun requestWith(params: BrandCartRetrievalParams): ValidatedGetCartRequest = mockk {
        every { retrievalParams } returns params
    }

    private fun entry(
        brandName: String,
        status: PromoStatus,
        daysLeft: Int? = null,
        saleStartedAtMillis: Long? = null,
        earliestPromoEndAtMillis: Long? = null,
        promoDescription: String? = null,
        onPage: Boolean = true,
    ): TestBannerEntry = TestBannerEntry(
        entry = ActiveCartPromoEntry(
            brandToken = Token.generate(),
            promoStatus = CartPromoStatus(status, daysLeft, saleStartedAtMillis),
            earliestPromoEndAtMillis = earliestPromoEndAtMillis,
        ),
        brandName = brandName,
        promoDescription = promoDescription,
        onPage = onPage,
    )

    private data class TestBannerEntry(
        val entry: ActiveCartPromoEntry,
        val brandName: String,
        val promoDescription: String?,
        val onPage: Boolean,
    )

    @Singleton
    internal class TestCartBrandLoader @Inject constructor() : CartBrandLoader {
        private val brands = ConcurrentHashMap<Token<BRAND>, CartBrand>()
        val requestedTokens: MutableList<Token<BRAND>> = mutableListOf()

        fun put(brand: CartBrand) {
            brands[brand.token] = brand
        }

        fun reset() {
            brands.clear()
            requestedTokens.clear()
        }

        override fun loadCartBrands(
            brandTokens: Collection<Token<BRAND>>,
            allowStale: Boolean,
        ): Map<Token<BRAND>, CartBrand> {
            requestedTokens.addAll(brandTokens)
            return brandTokens.mapNotNull { token -> brands[token]?.let { token to it } }.toMap()
        }
    }
}
