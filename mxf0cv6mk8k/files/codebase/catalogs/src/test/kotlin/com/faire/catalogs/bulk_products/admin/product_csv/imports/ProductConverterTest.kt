package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isDefaultOption
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductConverterTest {
    private val fixture = ProductCsvConversionFixture()

    @Test
    fun `creates a standalone product with a USA price`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,False,$6.00,$11.99,2
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(product.unitMultiplier).isEqualTo(2)
        assertThat(product.images).isEmpty()

        val option = product.options.single()
        assertThat(option.isDefaultOption()).isTrue()
        assertThat(option.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(option.images).isEmpty()
        option.assertPriceFor(USA, moneyOf(6_00L, USD), moneyOf(11_99L, USD))
    }

    @Test
    fun `marks a standalone option as having testers`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Has Testers,Tester Price
            Vanilla Candle,False,$6.00,$11.99,2,True ,$1
            """.trimIndent(),
        )

        assertThat(products.single().options.single().hasTesters).isTrue()
    }

    @Test
    fun `fans out the product row testers and tester price to every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Has Testers,Tester Price
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,True ,$1
                          , True,     ,      , ,    ,S ,     ,
                          , True,     ,      , ,    ,M ,     ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.testerPrices.single().testerPrice).isEqualTo(moneyOf(1_00L, USD))
        assertThat(product.optionFor("S").hasTesters).isTrue()
        assertThat(product.optionFor("M").hasTesters).isTrue()
    }

    @Test
    fun `keeps per-option testers flags alongside a product level tester price`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Has Testers,Tester Price
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,     ,$1.50
                         , True,     ,      , ,    ,S ,True ,
                         , True,     ,      , ,    ,M ,False,
                         , True,     ,      , ,    ,L ,False,
                         , True,     ,      , ,    ,XL,True ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.testerPrices.single().testerPrice).isEqualTo(moneyOf(1_50L, USD))
        assertThat(product.optionFor("S").hasTesters).isTrue()
        assertThat(product.optionFor("M").hasTesters).isFalse()
        assertThat(product.optionFor("L").hasTesters).isFalse()
        assertThat(product.optionFor("XL").hasTesters).isTrue()
    }

    @Test
    fun `creates a CAD price alongside the USA price of a standalone product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Canada Wholesale Price (CAD),Canada Retail Price (CAD),Case Size
            Vanilla Candle,False,$6.00,$11.99,$7.00,$13.99,2
            """.trimIndent(),
        )

        val option = products.single().options.single()
        option.assertPriceFor(USA, moneyOf(6_00L, USD), moneyOf(11_99L, USD))
        option.assertPriceFor(CAN, moneyOf(7_00L, CAD), moneyOf(13_99L, CAD))
    }

    @Test
    fun `fans out the product row CAD price to every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Canada Wholesale Price (CAD),Canada Retail Price (CAD),Case Size,Option 1 Name,Option 1 Value
            Mickey T-Shirt,False,$8.00,$15.99,$9.00,$17.99,2 ,Size,
                          , True,     ,      ,     ,      ,  ,    ,S
                          , True,     ,      ,     ,      ,  ,    ,M
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertPriceFor(CAN, moneyOf(9_00L, CAD), moneyOf(17_99L, CAD))
        product.optionFor("M").assertPriceFor(CAN, moneyOf(9_00L, CAD), moneyOf(17_99L, CAD))
    }

    @Test
    fun `keeps per-option CAD prices`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Canada Wholesale Price (CAD),Canada Retail Price (CAD),Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt ,False,$8.00,$15.99,     ,      , 2,Size,
                          , True,     ,      ,$9.01,$17.98,  ,    ,S
                          , True,     ,      ,$9.02,$17.97,  ,    ,M
                          , True,     ,      ,$9.03,$17.96,  ,    ,L
                          , True,     ,      ,$9.04,$17.95,  ,    ,XL
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertPriceFor(CAN, moneyOf(9_01L, CAD), moneyOf(17_98L, CAD))
        product.optionFor("M").assertPriceFor(CAN, moneyOf(9_02L, CAD), moneyOf(17_97L, CAD))
        product.optionFor("L").assertPriceFor(CAN, moneyOf(9_03L, CAD), moneyOf(17_96L, CAD))
        product.optionFor("XL").assertPriceFor(CAN, moneyOf(9_04L, CAD), moneyOf(17_95L, CAD))
    }

    @Test
    fun `creates a GBP price alongside the USA price of a standalone product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,United Kingdom Wholesale Price (GBP),United Kingdom Retail Price (GBP),Case Size
            Vanilla Candle,False,$6.00,$11.99,£5.00,£10.00,2
            """.trimIndent(),
        )

        val option = products.single().options.single()
        option.assertPriceFor(USA, moneyOf(6_00L, USD), moneyOf(11_99L, USD))
        option.assertPriceFor(GBR, moneyOf(5_00L, GBP), moneyOf(10_00L, GBP))
    }

    @Test
    fun `fans out the product row GBP price to every option, taking the currency from the column`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,United Kingdom Wholesale Price (GBP),United Kingdom Retail Price (GBP),Case Size,Option 1 Name,Option 1 Value
            Mickey T-Shirt,False,$8.00,$15.99,$6.00,$12.00,2,Size,
                          , True,     ,      ,  , , ,   ,S
                          , True,     ,      ,  , , ,   ,M
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertPriceFor(GBR, moneyOf(6_00L, GBP), moneyOf(12_00L, GBP))
        product.optionFor("M").assertPriceFor(GBR, moneyOf(6_00L, GBP), moneyOf(12_00L, GBP))
    }

    @Test
    fun `keeps per-option GBP prices`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,United Kingdom Wholesale Price (GBP),United Kingdom Retail Price (GBP),Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt ,False,$8.00,$15.99,  , ,2,Size,
                          , True,     ,      ,£8.01,£16.01, ,    ,S
                          , True,     ,      ,£8.02,£16.02, ,    ,M
                          , True,     ,      ,£8.03,£16.03, ,    ,L
                          , True,     ,      ,£8.04,£16.04, ,    ,XL
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertPriceFor(GBR, moneyOf(8_01L, GBP), moneyOf(16_01L, GBP))
        product.optionFor("M").assertPriceFor(GBR, moneyOf(8_02L, GBP), moneyOf(16_02L, GBP))
        product.optionFor("L").assertPriceFor(GBR, moneyOf(8_03L, GBP), moneyOf(16_03L, GBP))
        product.optionFor("XL").assertPriceFor(GBR, moneyOf(8_04L, GBP), moneyOf(16_04L, GBP))
    }

    @Test
    fun `creates an EU price alongside the USA price of a standalone product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,EU Wholesale Price (EUR),EU Retail Price (EUR),Case Size
            Vanilla Candle,False,$6.00,$11.99,£5.00,£10.00,2
            """.trimIndent(),
        )

        val option = products.single().options.single()
        option.assertPriceFor(USA, moneyOf(6_00L, USD), moneyOf(11_99L, USD))
        option.assertEuropeanUnionPrice(moneyOf(5_00L, EUR), moneyOf(10_00L, EUR))
    }

    @Test
    fun `fans out the product row EU price to every option, taking the currency from the column`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,EU Wholesale Price (EUR),EU Retail Price (EUR),Case Size,Option 1 Name,Option 1 Value
            Mickey T-Shirt,False,$8.00,$15.99,$6.00,$12.00,2,Size,
                          , True,     ,      ,  , , ,   ,S
                          , True,     ,      ,  , , ,   ,M
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertEuropeanUnionPrice(moneyOf(6_00L, EUR), moneyOf(12_00L, EUR))
        product.optionFor("M").assertEuropeanUnionPrice(moneyOf(6_00L, EUR), moneyOf(12_00L, EUR))
    }

    @Test
    fun `keeps per-option EU prices`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,EU Wholesale Price (EUR),EU Retail Price (EUR),Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt ,False,$8.00,$15.99,  , ,2,Size,
                          , True,     ,      ,€8.01,€16.01, ,    ,S
                          , True,     ,      ,€8.02,€16.02, ,    ,M
                          , True,     ,      ,€8.03,€16.03, ,    ,L
                          , True,     ,      ,£8.04,£16.04, ,    ,XL
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("S").assertEuropeanUnionPrice(moneyOf(8_01L, EUR), moneyOf(16_01L, EUR))
        product.optionFor("M").assertEuropeanUnionPrice(moneyOf(8_02L, EUR), moneyOf(16_02L, EUR))
        product.optionFor("L").assertEuropeanUnionPrice(moneyOf(8_03L, EUR), moneyOf(16_03L, EUR))
        product.optionFor("XL").assertEuropeanUnionPrice(moneyOf(8_04L, EUR), moneyOf(16_04L, EUR))
    }
}

private fun BrandProductUpdate.optionFor(variationValue: String): BrandProductOptionUpdate {
    return options.single { option -> option.variations.single().value_ == variationValue }
}

private fun BrandProductOptionUpdate.assertPriceFor(
    country: ISO3166Alpha3,
    wholesalePrice: FaireMoney,
    retailPrice: FaireMoney,
) {
    val price = prices.single { it.geoConstraint?.country == country }
    assertThat(price.wholesalePrice).isEqualTo(wholesalePrice)
    assertThat(price.retailPrice).isEqualTo(retailPrice)
}

private fun BrandProductOptionUpdate.assertEuropeanUnionPrice(
    wholesalePrice: FaireMoney,
    retailPrice: FaireMoney,
) {
    val price = prices.single { it.geoConstraint?.countryGroup == EUROPEAN_UNION }
    assertThat(price.wholesalePrice).isEqualTo(wholesalePrice)
    assertThat(price.retailPrice).isEqualTo(retailPrice)
}
