package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isDefaultOption
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductConverterFieldMappingTest {
    private val fixture = ProductCsvConversionFixture()

    @Test
    fun `creates one option per option row of a variant product, with its own price`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt,False,     ,      ,2,    ,
                         , True,$4.00, $9.99, ,Size,Baby
                         , True,$9.00,$18.99, ,Size,Adult
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(product.unitMultiplier).isEqualTo(2L)
        assertThat(product.variationValues()).isEqualTo(setOf("Baby", "Adult"))

        val baby = product.optionFor("Baby")
        assertThat(baby.lifecycleState).isEqualTo(PUBLISHED)
        baby.assertUsaPrice(moneyOf(4_00L, USD), moneyOf(9_99L, USD))

        val adult = product.optionFor("Adult")
        assertThat(adult.lifecycleState).isEqualTo(PUBLISHED)
        adult.assertUsaPrice(moneyOf(9_00L, USD), moneyOf(18_99L, USD))
    }

    @Test
    fun `fans out the product row price to every shorthand option row`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,
                         , True,     ,      , ,    ,S
                         , True,     ,      , ,    ,M
                         , True,     ,      , ,    ,L
                         , True,     ,      , ,    ,XL
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(product.unitMultiplier).isEqualTo(2L)
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M", "L", "XL"))
        assertThat(product.options.map { it.lifecycleState }).containsOnly(PUBLISHED)
        product.optionFor("S").assertUsaPrice(moneyOf(8_00L, USD), moneyOf(17_99L, USD))
        product.optionFor("M").assertUsaPrice(moneyOf(8_00L, USD), moneyOf(17_99L, USD))
        product.optionFor("L").assertUsaPrice(moneyOf(8_00L, USD), moneyOf(17_99L, USD))
        product.optionFor("XL").assertUsaPrice(moneyOf(8_00L, USD), moneyOf(17_99L, USD))
    }

    @Test
    fun `maps the SKU column to the brand code of a standalone product option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,SKU
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,VA-CN
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.defaultOption().brandCode).isEqualTo("VA-CN")
    }

    @Test
    fun `fans out the product row SKU to the brand code of every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,SKU
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,MICK-T
                         , True,     ,      , ,    ,S ,
                         , True,     ,      , ,    ,M ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.optionFor("S").brandCode).isEqualTo("MICK-T")
        assertThat(product.optionFor("M").brandCode).isEqualTo("MICK-T")
    }

    @Test
    fun `keeps per-option SKUs as option brand codes`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,SKU
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,
                         , True,     ,      , ,    ,S ,SHR-T-S
                         , True,     ,      , ,    ,M ,SHR-T-M
                         , True,     ,      , ,    ,L ,SHR-T-L
                         , True,     ,      , ,    ,XL,SHR-T-XL
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M", "L", "XL"))
        assertThat(product.optionFor("S").brandCode).isEqualTo("SHR-T-S")
        assertThat(product.optionFor("M").brandCode).isEqualTo("SHR-T-M")
        assertThat(product.optionFor("L").brandCode).isEqualTo("SHR-T-L")
        assertThat(product.optionFor("XL").brandCode).isEqualTo("SHR-T-XL")
    }

    @Test
    fun `maps the tariff code column to a standalone product option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Tariff Code
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,11-11-11
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.defaultOption().tariffCode).isEqualTo("11-11-11")
    }

    @Test
    fun `fans out the product row tariff code to every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Tariff Code
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,22-22-22
                         , True,     ,      , ,    ,S ,
                         , True,     ,      , ,    ,M ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.optionFor("S").tariffCode).isEqualTo("22-22-22")
        assertThat(product.optionFor("M").tariffCode).isEqualTo("22-22-22")
    }

    @Test
    fun `keeps per-option tariff codes`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Tariff Code
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,
                         , True,     ,      , ,    ,S ,33-11-11
                         , True,     ,      , ,    ,M ,33-22-22
                         , True,     ,      , ,    ,L ,33-33-33
                         , True,     ,      , ,    ,XL,33-44-44
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M", "L", "XL"))
        assertThat(product.optionFor("S").tariffCode).isEqualTo("33-11-11")
        assertThat(product.optionFor("M").tariffCode).isEqualTo("33-22-22")
        assertThat(product.optionFor("L").tariffCode).isEqualTo("33-33-33")
        assertThat(product.optionFor("XL").tariffCode).isEqualTo("33-44-44")
    }

    @Test
    fun `maps the available units column to a standalone product option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Available Units
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,5
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.defaultOption().availableUnits).isEqualTo(5L)
    }

    @Test
    fun `fans out the product row available units to every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Available Units
            Ugly Sweater ,False,$8  ,$17.99, 2,Size,  ,4
                         , False,     ,      , ,    ,S ,
                         , False,     ,      , ,    ,M ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Ugly Sweater")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.optionFor("S").availableUnits).isEqualTo(4L)
        assertThat(product.optionFor("M").availableUnits).isEqualTo(4L)
    }

    @Test
    fun `keeps per-option available units, including a zero`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Available Units
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,
                          , False,     ,      , ,    ,S ,12
                          , False,     ,      , ,    ,M ,0
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.optionFor("S").availableUnits).isEqualTo(12L)
        assertThat(product.optionFor("M").availableUnits).isEqualTo(0L)
    }

    @Test
    fun `creates one option per combination of three variation dimensions`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Option 2 Name,Option 2 Value,Option 3 Name,Option 3 Value
            Down Jacket  ,False, $100,  $200,1,Color,     ,Size, ,Style,
                         , True,     ,      , ,     ,Green,    ,S,     ,Hooded
                         , True,     ,      , ,     ,Green,    ,M,     ,Hooded
                         , True,     ,      , ,     ,Green,    ,L,     ,Hooded
                         , True,     ,      , ,     ,Blue ,    ,S,     ,Hooded
                         , True,     ,      , ,     ,Blue ,    ,M,     ,Hooded
                         , True,     ,      , ,     ,Blue ,    ,L,     ,Hooded
                         , True,     ,      , ,     ,Black,    ,S,     ,Hooded
                         , True,     ,      , ,     ,Black,    ,M,     ,Hooded
                         , True,     ,      , ,     ,Black,    ,L,     ,Hooded
                         , True,     ,      , ,     ,Green,    ,S,     ,Plain
                         , True,     ,      , ,     ,Green,    ,M,     ,Plain
                         , True,     ,      , ,     ,Green,    ,L,     ,Plain
                         , True,     ,      , ,     ,Blue ,    ,S,     ,Plain
                         , True,     ,      , ,     ,Blue ,    ,M,     ,Plain
                         , True,     ,      , ,     ,Blue ,    ,L,     ,Plain
                         , True,     ,      , ,     ,Black,    ,S,     ,Plain
                         , True,     ,      , ,     ,Black,    ,M,     ,Plain
                         , True,     ,      , ,     ,Black,    ,L,     ,Plain
            """.trimIndent(),
        )

        val expectedVariations = listOf("Green", "Blue", "Black").flatMap { color ->
            listOf("S", "M", "L").flatMap { size ->
                listOf("Hooded", "Plain").map { style ->
                    mapOf("Color" to color, "Size" to size, "Style" to style)
                }
            }
        }

        val product = products.single()
        assertThat(product.name).isEqualTo("Down Jacket")
        assertThat(product.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(product.unitMultiplier).isEqualTo(1L)
        assertThat(product.options.map { it.variationsByName() })
            .containsExactlyInAnyOrderElementsOf(expectedVariations)
        assertThat(product.options.map { it.lifecycleState }).containsOnly(PUBLISHED)
    }

    @Test
    fun `trims the trailing whitespace off the description of a variant product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Description,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt,False,Funny shirt that kids love.        ,     ,      ,2,    ,
                         , True,                                   ,$4.00, $9.99, ,Size,Baby
                         , True,                                   ,$9.00,$18.99, ,Size,Adult
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.description).isEqualTo("Funny shirt that kids love.")
    }

    @Test
    fun `maps the description column to a standalone product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Description,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Vanilla Candle,False,Subtle vanilla smell for the home.,$6.00,$11.99,2,    ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.options.single().isDefaultOption()).isTrue()
        assertThat(product.description).isEqualTo("Subtle vanilla smell for the home.")
    }

    @Test
    fun `maps the measurement columns to a standalone product option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Length,Width,Height,Weight
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,1.1,1.2,1.3,1.4
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")

        val measurements = product.defaultOption().measurements
        assertThat(measurements?.length).isEqualTo(1.1)
        assertThat(measurements?.width).isEqualTo(1.2)
        assertThat(measurements?.height).isEqualTo(1.3)
        assertThat(measurements?.weight).isEqualTo(1.4)
        assertThat(measurements?.massUnit).isEqualTo(POUNDS)
    }

    @Test
    fun `fans out the product row measurements to every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Length,Width,Height,Weight
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,2.1,2.2,2.3,2.4
                         , True,     ,      , ,    ,S ,   ,   ,   ,
                         , True,     ,      , ,    ,M ,   ,   ,   ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        for (option in listOf(product.optionFor("S"), product.optionFor("M"))) {
            assertThat(option.measurements?.length).isEqualTo(2.1)
            assertThat(option.measurements?.width).isEqualTo(2.2)
            assertThat(option.measurements?.height).isEqualTo(2.3)
            assertThat(option.measurements?.weight).isEqualTo(2.4)
            assertThat(option.measurements?.massUnit).isEqualTo(POUNDS)
        }
    }

    @Test
    fun `keeps partial per-option measurements and leaves the missing ones unset`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Length,Width,Height,Weight
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,   ,   ,   ,
                         , True,     ,      , ,    ,S ,   ,4.2,4.3,4.4
                         , True,     ,      , ,    ,M ,5.1,   ,5.3,5.4
                         , True,     ,      , ,    ,L ,6.1,6.2,   ,6.4
                         , True,     ,      , ,    ,XL,7.1,7.2,7.3,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M", "L", "XL"))

        val small = product.optionFor("S").measurements
        assertThat(small?.length).isNull()
        assertThat(small?.width).isEqualTo(4.2)
        assertThat(small?.height).isEqualTo(4.3)
        assertThat(small?.weight).isEqualTo(4.4)
        assertThat(small?.massUnit).isEqualTo(POUNDS)

        val medium = product.optionFor("M").measurements
        assertThat(medium?.length).isEqualTo(5.1)
        assertThat(medium?.width).isNull()
        assertThat(medium?.height).isEqualTo(5.3)
        assertThat(medium?.weight).isEqualTo(5.4)
        assertThat(medium?.massUnit).isEqualTo(POUNDS)

        val large = product.optionFor("L").measurements
        assertThat(large?.length).isEqualTo(6.1)
        assertThat(large?.width).isEqualTo(6.2)
        assertThat(large?.height).isNull()
        assertThat(large?.weight).isEqualTo(6.4)
        assertThat(large?.massUnit).isEqualTo(POUNDS)

        val extraLarge = product.optionFor("XL").measurements
        assertThat(extraLarge?.length).isEqualTo(7.1)
        assertThat(extraLarge?.width).isEqualTo(7.2)
        assertThat(extraLarge?.height).isEqualTo(7.3)
        assertThat(extraLarge?.weight).isNull()
        assertThat(extraLarge?.massUnit).isNull()
    }

    @Test
    fun `keeps only the first image of an option row that carries several`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Image,Image
            Mickey T-Shirt,True,$8.00,$17.99,2,Size, ,http://i/hero.jpg,
                         ,True,     ,      , ,    ,S,http://i/small-front.jpg,http://i/small-back.jpg
            """.trimIndent(),
        )

        val option = products.single().optionFor("S")
        assertThat(option.images.map { it.url }).containsExactly("http://i/small-front.jpg")
    }

    @Test
    fun `sets the backordered until date on a standalone product and its option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Image,Case Size,Option 1 Name,Option 1 Value,Backordered until
            Vanilla Candle,True,$6.00,$11.99,http://i/img.jpg,2,   ,  ,12/1/2019
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 1))
        assertThat(product.defaultOption().backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 1))
    }

    @Test
    fun `sets the backordered until date on a variant product and every option`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Image,Case Size,Option 1 Name,Option 1 Value,Backordered until
            Mickey T-Shirt,True,$8  ,$17.99,http://i/img.jpg,2,Size,  ,12/10/2019
                         , True,     ,      ,, ,    ,S ,12/10/2019
                         , True,     ,      ,, ,    ,M ,12/10/2019
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 10))
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.optionFor("S").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 10))
        assertThat(product.optionFor("M").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 10))
    }

    @Test
    fun `keeps per-option backordered until dates`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Image,Case Size,Option 1 Name,Option 1 Value,Backordered until
            Shrek T-Shirt,True,$8.00,$17.99,http://i/img.jpg,2,Size,  ,
                         , True,     ,      ,, ,    ,S ,12/15/2019
                         , True,     ,      ,, ,    ,M ,12/16/2019
                         , True,     ,      ,, ,    ,L ,12/17/2019
                         , True,     ,      ,, ,    ,XL,12/18/2019
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek T-Shirt")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M", "L", "XL"))
        assertThat(product.optionFor("S").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 15))
        assertThat(product.optionFor("M").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 16))
        assertThat(product.optionFor("L").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 17))
        assertThat(product.optionFor("XL").backorderedUntilDate).isEqualTo(dateMillis(2019, 12, 18))
    }

    @Test
    fun `maps the minimum order quantity column to a standalone product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Minimum Order Quantity
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,2
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.options.single().isDefaultOption()).isTrue()
        assertThat(product.minOrderQuantity).isEqualTo(2L)
    }

    @Test
    fun `maps the minimum order quantity column to a variant product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Minimum Order Quantity
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,4
                         , True,     ,      , ,    ,S ,
                         , True,     ,      , ,    ,M ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Mickey T-Shirt")
        assertThat(product.minOrderQuantity).isEqualTo(4L)
    }

    @Test
    fun `keeps the made in country cell verbatim, whether it is a country name or an ISO code`() {
        val products = fixture.convert(
            """
            Product Name,Active,Description,Wholesale Price,Retail Price,Case Size,Made in Country
            Shrek T-Shirt,False,Funny shirt that kids love.        ,$4.00, $9.99,2,Canada
            Shrek Sweater,False,Funny sweater that kids love.      ,$7.00,$13.99,2,CAN
            """.trimIndent(),
        )

        assertThat(products.mapToSet { it.name }).isEqualTo(setOf("Shrek T-Shirt", "Shrek Sweater"))
        assertThat(products.productNamed("Shrek T-Shirt").madeInCountry).isEqualTo("Canada")
        assertThat(products.productNamed("Shrek Sweater").madeInCountry).isEqualTo("CAN")
    }

    @Test
    fun `creates every variant and standalone product of a multi-product csv`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Sage Candle  ,False,$6.00,$11.99,2,    ,
            Shrek T-Shirt,False,     ,      ,2,    ,
                         , True,$4.00, $9.99, ,Size,Baby
                         , True,$9.00,$18.99, ,Size,Adult
            Diamond Necklace,False,  ,      ,1,    ,
                         , True,$250 ,$500  , ,Material,Gold
                         , True,$125 ,$250  , ,Material,Silver
            Vanilla Candle,False,$6.00,$11.99,2,   ,
            """.trimIndent(),
        )

        assertThat(products.mapToSet { it.name })
            .isEqualTo(setOf("Sage Candle", "Shrek T-Shirt", "Diamond Necklace", "Vanilla Candle"))

        val tShirt = products.productNamed("Shrek T-Shirt")
        assertThat(tShirt.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(tShirt.unitMultiplier).isEqualTo(2L)
        assertThat(tShirt.variationValues()).isEqualTo(setOf("Baby", "Adult"))
        assertThat(tShirt.options.map { it.lifecycleState }).containsOnly(PUBLISHED)
        tShirt.optionFor("Baby").assertUsaPrice(moneyOf(4_00L, USD), moneyOf(9_99L, USD))
        tShirt.optionFor("Adult").assertUsaPrice(moneyOf(9_00L, USD), moneyOf(18_99L, USD))

        val necklace = products.productNamed("Diamond Necklace")
        assertThat(necklace.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(necklace.unitMultiplier).isEqualTo(1L)
        assertThat(necklace.variationValues()).isEqualTo(setOf("Gold", "Silver"))
        assertThat(necklace.options.map { it.lifecycleState }).containsOnly(PUBLISHED)
        necklace.optionFor("Gold").assertUsaPrice(moneyOf(250_00L, USD), moneyOf(500_00L, USD))
        necklace.optionFor("Silver").assertUsaPrice(moneyOf(125_00L, USD), moneyOf(250_00L, USD))

        val vanillaCandle = products.productNamed("Vanilla Candle")
        assertThat(vanillaCandle.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(vanillaCandle.unitMultiplier).isEqualTo(2L)
        val vanillaCandleOption = vanillaCandle.defaultOption()
        assertThat(vanillaCandleOption.lifecycleState).isEqualTo(UNPUBLISHED)
        vanillaCandleOption.assertUsaPrice(moneyOf(6_00L, USD), moneyOf(11_99L, USD))

        val sageCandle = products.productNamed("Sage Candle")
        assertThat(sageCandle.lifecycleState).isEqualTo(UNPUBLISHED)
        assertThat(sageCandle.unitMultiplier).isEqualTo(2L)
        val sageCandleOption = sageCandle.defaultOption()
        assertThat(sageCandleOption.lifecycleState).isEqualTo(UNPUBLISHED)
        sageCandleOption.assertUsaPrice(moneyOf(6_00L, USD), moneyOf(11_99L, USD))
    }

    @Test
    fun `parses allow sales when out of stock on standalone products`() {
        val products = fixture.convert(
            """
            Product Name,Active,Description,Wholesale Price,Retail Price,Case Size,Allow Sales When Out of Stock, Option 1 Name, Option 1 Value
            Shrek T-Shirt,False,Funny shirt that kids love.        ,$4.00, $9.99,2,TRUE ,    ,
            Shrek Sweater,False,Funny sweater that kids love.      ,$7.00,$13.99,2,FALSE,    ,
            """.trimIndent(),
        )

        assertThat(products.mapToSet { it.name }).isEqualTo(setOf("Shrek T-Shirt", "Shrek Sweater"))
        assertThat(products.productNamed("Shrek T-Shirt").allowSalesWhenOutOfStock).isTrue()
        assertThat(products.productNamed("Shrek Sweater").allowSalesWhenOutOfStock).isFalse()
    }

    @Test
    fun `parses allow sales when out of stock on a variant product`() {
        val products = fixture.convert(
            """
            Product Name,Active,Description,Wholesale Price,Retail Price,Case Size,Allow Sales When Out of Stock, Option 1 Name, Option 1 Value
            Shrek Jacket,False,Funny jacket that kids love.        ,$7.00,$13.99,2,TRUE ,Size, 
                        ,False,                                    ,     ,      , ,     ,    , S
                        ,False,                                    ,     ,      , ,     ,    , M
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Shrek Jacket")
        assertThat(product.variationValues()).isEqualTo(setOf("S", "M"))
        assertThat(product.allowSalesWhenOutOfStock).isTrue()
    }
}

private fun List<BrandProductUpdate>.productNamed(name: String): BrandProductUpdate {
    return single { product -> product.name == name }
}

private fun BrandProductUpdate.defaultOption(): BrandProductOptionUpdate {
    val option = options.single()
    assertThat(option.isDefaultOption()).isTrue()
    return option
}

private fun BrandProductUpdate.optionFor(variationValue: String): BrandProductOptionUpdate {
    return options.single { option -> option.variations.single().value_ == variationValue }
}

private fun BrandProductUpdate.variationValues(): Set<String> {
    return options.mapToSet { option -> option.variations.single().value_!! }
}

private fun BrandProductOptionUpdate.variationsByName(): Map<String, String> {
    return variations.associate { variation -> variation.name!! to variation.value_!! }
}

private fun BrandProductOptionUpdate.assertUsaPrice(wholesalePrice: FaireMoney, retailPrice: FaireMoney) {
    val price = prices.single { it.geoConstraint?.country == USA }
    assertThat(price.wholesalePrice).isEqualTo(wholesalePrice)
    assertThat(price.retailPrice).isEqualTo(retailPrice)
}

private fun dateMillis(year: Int, month: Int, date: Int): Long = DateTime(year, month, date, 0, 0).millis
