package com.faire.catalogs.pricing_parity.mispricing
import com.faire.address.PriceGeoConstraints
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.FaireMoney
import com.faire.proto.product.PriceRegion
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductOptionRetailPriceFetcherTest {
    private val session = mockk<ReadSession>()
    private val geoSpecificPricing = mockk<GeoSpecificPricing>()
    private val fetcher = ProductOptionRetailPriceFetcher(geoSpecificPricing)

    @BeforeEach
    fun setUp() {
        mockkObject(ProductOptionQueries)
        mockkObject(BrandQueries)
        mockkObject(ProductOptionPriceQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductOptionQueries)
        unmockkObject(BrandQueries)
        unmockkObject(ProductOptionPriceQueries)
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens returns empty map for empty option tokens`() {
        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = setOf(),
        )

        assertThat(pricesByOptionToken).isEmpty()
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens returns empty map when no option brands are found`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productOptionTokens = setOf(optionToken)

        every {
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        } returns mapOf()

        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = productOptionTokens,
        )

        assertThat(pricesByOptionToken).isEmpty()
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens returns empty map when no shop currencies are found`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productOptionTokens = setOf(optionToken)

        every {
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        } returns mapOf(optionToken to brandToken)
        every {
            BrandQueries.findShopCurrenciesByBrandTokens(session, setOf(brandToken))
        } returns mapOf()

        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = productOptionTokens,
        )

        assertThat(pricesByOptionToken).isEmpty()
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens omits options with no returned shop-currency price`() {
        val brandToken = Token.generate<BRAND>()
        val optionWithPriceToken = Token.generate<PRODUCT_OPTION>()
        val optionWithoutPriceToken = Token.generate<PRODUCT_OPTION>()
        val productOptionTokens = setOf(optionWithPriceToken, optionWithoutPriceToken)
        val price = FaireMoney(amountCents = 1_500L, currency = USD.code)

        every {
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        } returns mapOf(
            optionWithPriceToken to brandToken,
            optionWithoutPriceToken to brandToken,
        )
        every {
            BrandQueries.findShopCurrenciesByBrandTokens(session, setOf(brandToken))
        } returns mapOf(brandToken to USD)
        every {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(USD)
        } returns PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
        every {
            ProductOptionPriceQueries.findRetailPricesByOptionTokensAndCurrencies(
                session = session,
                productOptionTokens = productOptionTokens,
                currencies = setOf(USD),
            )
        } returns listOf(
            ProductOptionPriceQueries.OptionRetailPrice(
                productOptionToken = optionWithPriceToken,
                currency = USD,
                priceRegion = PriceRegion.USA,
                retailPriceCents = price.amountCents!!,
            ),
        )

        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = productOptionTokens,
        )

        assertThat(pricesByOptionToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(optionWithPriceToken to price),
        )
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens prefers dominant region for duplicate currency prices`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productOptionTokens = setOf(optionToken)

        every {
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        } returns mapOf(optionToken to brandToken)
        every {
            BrandQueries.findShopCurrenciesByBrandTokens(session, setOf(brandToken))
        } returns mapOf(brandToken to USD)
        every {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(USD)
        } returns PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
        every {
            ProductOptionPriceQueries.findRetailPricesByOptionTokensAndCurrencies(
                session = session,
                productOptionTokens = productOptionTokens,
                currencies = setOf(USD),
            )
        } returns listOf(
            ProductOptionPriceQueries.OptionRetailPrice(
                productOptionToken = optionToken,
                currency = USD,
                priceRegion = PriceRegion.CAN,
                retailPriceCents = 1_500L,
            ),
            ProductOptionPriceQueries.OptionRetailPrice(
                productOptionToken = optionToken,
                currency = USD,
                priceRegion = PriceRegion.USA,
                retailPriceCents = 2_500L,
            ),
        )

        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = productOptionTokens,
        )

        assertThat(pricesByOptionToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(optionToken to FaireMoney(amountCents = 2_500L, currency = USD.code)),
        )
    }

    @Test
    fun `findRetailPricesInBrandShopCurrencyByOptionTokens falls back to first duplicate price without dominant region`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productOptionTokens = setOf(optionToken)

        every {
            ProductOptionQueries.findBrandTokensByOptionTokens(session, productOptionTokens)
        } returns mapOf(optionToken to brandToken)
        every {
            BrandQueries.findShopCurrenciesByBrandTokens(session, setOf(brandToken))
        } returns mapOf(brandToken to USD)
        every {
            geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(USD)
        } returns PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
        every {
            ProductOptionPriceQueries.findRetailPricesByOptionTokensAndCurrencies(
                session = session,
                productOptionTokens = productOptionTokens,
                currencies = setOf(USD),
            )
        } returns listOf(
            ProductOptionPriceQueries.OptionRetailPrice(
                productOptionToken = optionToken,
                currency = USD,
                priceRegion = PriceRegion.CAN,
                retailPriceCents = 1_500L,
            ),
            ProductOptionPriceQueries.OptionRetailPrice(
                productOptionToken = optionToken,
                currency = USD,
                priceRegion = PriceRegion.GBR,
                retailPriceCents = 2_500L,
            ),
        )

        val pricesByOptionToken = fetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
            session = session,
            productOptionTokens = productOptionTokens,
        )

        assertThat(pricesByOptionToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(optionToken to FaireMoney(amountCents = 1_500L, currency = USD.code)),
        )
    }
}
