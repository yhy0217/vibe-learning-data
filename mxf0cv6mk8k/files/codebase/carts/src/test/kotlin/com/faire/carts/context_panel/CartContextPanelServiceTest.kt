package com.faire.carts.context_panel

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.context_panel.ContextPanelProductMapper
import com.faire.core.context_panel.ContextPanelProductMapper.OptionOrderDetails
import com.faire.core.context_panel.ContextPanelProductMapper.ProductOrderDetails
import com.faire.core.context_panel.ContextPanelUserType
import com.faire.core.context_panel.ProductTile
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)
internal class CartContextPanelServiceTest {
    private val dataFetcher: CartContextPanelDataFetcher = mockk()
    private val productMapper: ContextPanelProductMapper = mockk()
    private val urlFactory: UrlFactory = mockk(relaxed = true)
    private val urlFactoryBuilder: UrlFactory.Builder = mockk {
        every { build(viewOnTheWeb = true) } returns urlFactory
    }
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider = mockk {
        every { get() } returns urlFactoryBuilder
    }
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val moneyChanger: MoneyChanger = mockk()
    private val moneyFormatter: MoneyFormatter = mockk()

    private val service = CartContextPanelService(
        dataFetcher = dataFetcher,
        productMapper = productMapper,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        stringTranslator = stringTranslator,
        moneyChanger = moneyChanger,
        moneyFormatter = moneyFormatter,
    )

    private val brandToken = "b_test".toToken<BRAND>()
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val localeKey = LocaleKey.ENGLISH

    private var capturedProducts: List<ProductOrderDetails> = listOf()

    @BeforeEach
    fun setup() {
        every { moneyChanger.convert(any<FaireMoney>(), any()) } answers {
            moneyOf(firstArg<FaireMoney>().amountCents!!, secondArg<CurrencyUnit>())
        }
        every {
            productMapper.buildProductTiles(
                any(),
                any(),
                any(),
            )
        } answers {
            capturedProducts = firstArg()
            listOf(ProductTile(token = "p_123"))
        }
    }

    @Test
    fun `should set itemTotal in shop currency for brand user with no tester`() {
        val singleItemPrice = moneyOf(1000, CurrencyUnit.USD)
        every {
            dataFetcher.fetchProductData(brandToken, retailerToken, localeKey)
        } returns CartProductData(
            products = listOf(
                buildProductOrderDetails(
                    quantity = 5,
                    singleItemPrice = singleItemPrice,
                    includesTester = false,
                ),
            ),
            shopCurrency = CurrencyUnit.USD,
            retailerCurrency = CurrencyUnit.CAD,
        )
        val expectedTotal = moneyOf(5000, CurrencyUnit.USD)
        every { moneyFormatter.formatWithLocale(any(), expectedTotal, any(), any()) } returns "$50.00"

        service.buildCartSection(
            ContextPanelUserType.BRAND,
            brandToken,
            retailerToken,
            localeKey,
        )

        val enrichedProduct = capturedProducts.single()
        assertThat(enrichedProduct.itemTotalDisplayString).isEqualTo("$50.00")
        assertThat(enrichedProduct.includesTester).isFalse()
    }

    @Test
    fun `should set itemTotal in retailer currency for retailer user with no tester`() {
        val singleItemPrice = moneyOf(1000, CurrencyUnit.USD)
        every {
            dataFetcher.fetchProductData(brandToken, retailerToken, localeKey)
        } returns CartProductData(
            products = listOf(
                buildProductOrderDetails(
                    quantity = 5,
                    singleItemPrice = singleItemPrice,
                    includesTester = false,
                ),
            ),
            shopCurrency = CurrencyUnit.USD,
            retailerCurrency = CurrencyUnit.CAD,
        )
        val expectedTotal = moneyOf(5000, CurrencyUnit.CAD)
        every { moneyFormatter.formatWithLocale(any(), expectedTotal, any(), any()) } returns "CA$50.00"

        service.buildCartSection(
            ContextPanelUserType.RETAILER,
            brandToken,
            retailerToken,
            localeKey,
        )

        val enrichedProduct = capturedProducts.single()
        assertThat(enrichedProduct.itemTotalDisplayString).isEqualTo("CA$50.00")
        assertThat(enrichedProduct.includesTester).isFalse()
    }

    @Test
    fun `should include tester price in itemTotal and set includesTester when tester is present`() {
        val singleItemPrice = moneyOf(1000, CurrencyUnit.USD)
        val testerPrice = moneyOf(500, CurrencyUnit.USD)
        every {
            dataFetcher.fetchProductData(brandToken, retailerToken, localeKey)
        } returns CartProductData(
            products = listOf(
                buildProductOrderDetails(
                    quantity = 3,
                    singleItemPrice = singleItemPrice,
                    testerPrice = testerPrice,
                    includesTester = true,
                ),
            ),
            shopCurrency = CurrencyUnit.USD,
            retailerCurrency = CurrencyUnit.CAD,
        )
        val expectedTotal = moneyOf(3500, CurrencyUnit.USD)
        every { moneyFormatter.formatWithLocale(any(), expectedTotal, any(), any()) } returns "$35.00"

        service.buildCartSection(
            ContextPanelUserType.BRAND,
            brandToken,
            retailerToken,
            localeKey,
        )

        val enrichedProduct = capturedProducts.single()
        assertThat(enrichedProduct.itemTotalDisplayString).isEqualTo("$35.00")
        assertThat(enrichedProduct.includesTester).isTrue()
    }

    @Test
    fun `should sum itemTotal across all options and set includesTester when any option has tester`() {
        val price1 = moneyOf(1000, CurrencyUnit.USD)
        val price2 = moneyOf(2000, CurrencyUnit.USD)
        val testerPrice = moneyOf(500, CurrencyUnit.USD)

        val option1 = OptionOrderDetails(
            localizedName = "Small / Pink",
            quantity = 2,
            imageUrl = null,
            singleItemPrice = price1,
            includesTester = false,
        )
        val option2 = OptionOrderDetails(
            localizedName = "Medium / Yellow",
            quantity = 3,
            imageUrl = null,
            singleItemPrice = price2,
            testerPrice = testerPrice,
            includesTester = true,
        )
        val product = ProductOrderDetails(
            token = "p_123".toToken(),
            localizedName = "Test Product",
            hasOnlyDefaultOption = false,
            caseSize = 1,
            imageUrl = "test.png",
            optionsOrderDetails = listOf(option1, option2),
        )

        every {
            dataFetcher.fetchProductData(brandToken, retailerToken, localeKey)
        } returns CartProductData(
            products = listOf(product),
            shopCurrency = CurrencyUnit.USD,
            retailerCurrency = CurrencyUnit.CAD,
        )
        val combinedTotal = moneyOf(8500, CurrencyUnit.USD)
        every { moneyFormatter.formatWithLocale(any(), combinedTotal, any(), any()) } returns "$85.00"

        service.buildCartSection(
            ContextPanelUserType.BRAND,
            brandToken,
            retailerToken,
            localeKey,
        )

        val enrichedProduct = capturedProducts.single()
        assertThat(enrichedProduct.itemTotalDisplayString).isEqualTo("$85.00")
        assertThat(enrichedProduct.includesTester).isTrue()
    }

    private fun buildProductOrderDetails(
        quantity: Long = 1,
        singleItemPrice: FaireMoney? = null,
        testerPrice: FaireMoney? = null,
        includesTester: Boolean = false,
    ): ProductOrderDetails {
        return ProductOrderDetails(
            token = "p_123".toToken(),
            localizedName = "Test Product",
            hasOnlyDefaultOption = true,
            caseSize = 1,
            imageUrl = "test.png",
            optionsOrderDetails = listOf(
                OptionOrderDetails(
                    localizedName = "Default",
                    quantity = quantity,
                    imageUrl = null,
                    singleItemPrice = singleItemPrice,
                    testerPrice = testerPrice,
                    includesTester = includesTester,
                ),
            ),
        )
    }
}
