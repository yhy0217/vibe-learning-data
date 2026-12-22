package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.isDefaultOption
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.ApparelAttributes
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_mickeymouse"
private const val SMALL_OPTION_TOKEN = "po_small"
private const val MEDIUM_OPTION_TOKEN = "po_medium"
private const val DEFAULT_OPTION_TOKEN = "po_default"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductConverterUpdateTest {

    @Test
    fun `matches the update to the product named by the token column`() {
        val products = updateFixture(standaloneProduct(name = "Mickey Mouse Figurine")).convert(
            """
            Token,Active,Product Name
            $PRODUCT_TOKEN,False,Happy Mickey Figure
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.token).isEqualTo(PRODUCT_TOKEN)
        assertThat(product.name).isEqualTo("Happy Mickey Figure")
        assertThat(product.options.single().token).isEqualTo(DEFAULT_OPTION_TOKEN)
        assertThat(product.options.single().isDefaultOption()).isTrue()
    }

    @Test
    fun `updates the name, price and case size of a standalone product`() {
        val products = updateFixture(standaloneProduct(name = "Mickey Mouse Figurine")).convert(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size
            $PRODUCT_TOKEN,Happy Mickey Figure,False,$7.50,$14.99,8
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Happy Mickey Figure")
        assertThat(product.unitMultiplier).isEqualTo(8L)
        product.options.single().assertUsaPrice(moneyOf(7_50L, USD), moneyOf(14_99L, USD))
    }

    @Test
    fun `upgrades a standalone product to a variant product`() {
        val products = updateFixture(standaloneProduct(name = "Mickey Mouse Figurine")).convert(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,Mickey Mouse Figurine,False,$10,$19.99,12,Size,
                          ,                     ,     ,   ,      ,  ,    ,Small
                          ,                     ,     ,   ,      ,  ,    ,Large
            """.trimIndent(),
        )

        val product = products.single()
        val softDeleted = product.options.single { it.lifecycleState == SOFT_DELETED }
        assertThat(softDeleted.token).isEqualTo(DEFAULT_OPTION_TOKEN)
        assertThat(product.options.filterNot { it.lifecycleState == SOFT_DELETED }.map { it.variations.single() })
            .containsExactlyInAnyOrder(
                ProductVariation(name = "Size", value_ = "Small"),
                ProductVariation(name = "Size", value_ = "Large"),
            )
    }

    @Test
    fun `fills in the retail price from the existing option when only a wholesale price is given`() {
        val products = updateFixture(standaloneProduct(name = "Mickey Mouse Figurine")).convert(
            """
            Token,Active,Product Name,Wholesale Price
            $PRODUCT_TOKEN,False,Mickey Mouse Figurine,$7.50
            """.trimIndent(),
        )

        products.single().options.single().assertUsaPrice(moneyOf(7_50L, USD), moneyOf(19_99L, USD))
    }

    @Test
    fun `fills in the retail price from the existing option when the product carries no USA price`() {
        val optionWithLegacyPriceOnly = ProductOption(
            token = DEFAULT_OPTION_TOKEN,
            lifecycleState = UNPUBLISHED,
            wholesalePriceCents = 10_00L,
            retailPriceCents = 19_99L,
        )
        val fixture = updateFixture(
            standaloneProduct(name = "Mickey Mouse Figurine").copy(options = listOf(optionWithLegacyPriceOnly)),
        )

        val products = fixture.convert(
            """
            Token,Active,Product Name,Wholesale Price
            $PRODUCT_TOKEN,False,Mickey Mouse Figurine,$7.50
            """.trimIndent(),
        )

        products.single().options.single().assertUsaPrice(moneyOf(7_50L, USD), moneyOf(19_99L, USD))
    }

    @Test
    fun `fills in the wholesale price from the existing option when only a retail price is given`() {
        val products = updateFixture(standaloneProduct(name = "Mickey Mouse Figurine")).convert(
            """
            Token,Active,Product Name,Retail Price
            $PRODUCT_TOKEN,False,Mickey Mouse Figurine,$17.50
            """.trimIndent(),
        )

        products.single().options.single().assertUsaPrice(moneyOf(10_00L, USD), moneyOf(17_50L, USD))
    }

    @Test
    fun `patches each option's wholesale price and keeps that option's existing retail price`() {
        val products = updateFixture(variantProduct()).convert(
            """
            Token,Product Name,Active,Wholesale Price,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,Shrek T-Shirt,False,      ,    ,
            $SMALL_OPTION_TOKEN,            , True,   $12,Size,Small
            $MEDIUM_OPTION_TOKEN,            , True,   $13,Size,Medium
            """.trimIndent(),
        )

        val product = products.single()
        product.optionFor("Small").assertUsaPrice(moneyOf(12_00L, USD), moneyOf(19_99L, USD))
        product.optionFor("Medium").assertUsaPrice(moneyOf(13_00L, USD), moneyOf(21_99L, USD))
    }

    @Test
    fun `updates a variant product's case size and both prices of each of its options`() {
        val products = updateFixture(variantProduct()).convert(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,Shrek T-Shirt,False,      ,      ,6,    ,
            $SMALL_OPTION_TOKEN,            , True,   $12,$22.99, ,Size,Small
            $MEDIUM_OPTION_TOKEN,            , True,   $12,$22.99, ,Size,Medium
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.unitMultiplier).isEqualTo(6L)
        product.optionFor("Small").assertUsaPrice(moneyOf(12_00L, USD), moneyOf(22_99L, USD))
        product.optionFor("Medium").assertUsaPrice(moneyOf(12_00L, USD), moneyOf(22_99L, USD))
    }

    @Test
    fun `adds an option row without a token as a new option on an existing product`() {
        val products = updateFixture(variantProduct()).convert(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,Shrek T-Shirt,False,      ,      ,12,    ,
            $SMALL_OPTION_TOKEN,            , True,   $10,$19.99,  ,Size,Small
                       ,            , True,   $10,$19.99,  ,Size,Medium
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.options.map { it.token }).containsExactlyInAnyOrder(SMALL_OPTION_TOKEN, null)
        product.optionFor("Small").assertUsaPrice(moneyOf(10_00L, USD), moneyOf(19_99L, USD))
        product.optionFor("Medium").assertUsaPrice(moneyOf(10_00L, USD), moneyOf(19_99L, USD))
    }

    @Test
    fun `keeps the image on an existing variation value when a new variation value is added`() {
        val redImage = Image(token = "im_red", url = "http://i/red.jpg")
        val existingProduct = variantProduct(
            options = listOf(
                option(SMALL_OPTION_TOKEN, "Color", "Red", wholesalePriceCents = 10_00L, retailPriceCents = 19_99L),
            ),
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        entryValues = listOf(
                            ProductVariationMap.Entry.Value(value_ = "Red", image = redImage),
                        ),
                    ),
                ),
            ),
        )

        val products = updateFixture(existingProduct).convert(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN        ,Shrek T-Shirt,False,      ,      ,12,    ,
            $SMALL_OPTION_TOKEN,             , True,   $10,$19.99,  ,Color,Red
                              ,             , True,   $10,$19.99,  ,Color,Blue
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.options.map { it.variations.single().value_ }).containsExactlyInAnyOrder("Red", "Blue")
        val entry = product.variationMap!!.entries.single { it.name == "Color" }
        assertThat(entry.entryValues.single { it.value_ == "Red" }.image?.token).isEqualTo("im_red")
        assertThat(entry.entryValues.single { it.value_ == "Blue" }.image).isNull()
    }

    @Test
    fun `reports a row whose token names a product of another brand as not found`() {
        val foreignProduct = standaloneProduct(name = "Vanilla Candle").copy(brandToken = Token.generate<BRAND>().id)
        val outcome = updateFixture(foreignProduct).convertReportingErrors(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size
            $PRODUCT_TOKEN,Vanilla Candle,False,$6.00,$11.99,2
            """.trimIndent(),
        )

        outcome.assertProductNotFound()
    }

    @Test
    fun `reports a deleted product of another brand as not found`() {
        val foreignProduct = standaloneProduct(name = "Vanilla Candle").copy(
            brandToken = Token.generate<BRAND>().id,
            lifecycleState = SOFT_DELETED,
        )
        val outcome = updateFixture(foreignProduct).convertReportingErrors(
            """
            Token,Product Name,Active
            $PRODUCT_TOKEN,Vanilla Candle,False
            """.trimIndent(),
        )

        outcome.assertProductNotFound()
    }

    @Test
    fun `rejects a deleted product of the importing brand`() {
        val fixture = updateFixture(standaloneProduct(name = "Vanilla Candle").copy(lifecycleState = SOFT_DELETED))

        assertThatThrownBy {
            fixture.convertReportingErrors(
                """
                Token,Product Name,Active
                $PRODUCT_TOKEN,Vanilla Candle,False
                """.trimIndent(),
            )
        }.isNotFound(PRODUCT_TOKEN)
    }

    @Test
    fun `reports a row whose token matches no product`() {
        val outcome = ProductCsvConversionFixture(productLookupIsStubbed = true).convertReportingErrors(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size
            p_abcde,Vanilla Candle,False,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(outcome.products).isEmpty()
        assertThat(outcome.errors).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.PRODUCT_NOT_FOUND,
                rowNumber = 2,
                description = "could not find product with token \"p_abcde\"",
            ),
        )
    }

    @Test
    fun `overwrites the editable apparel attributes and leaves the others alone`() {
        val fixture = ProductCsvConversionFixture(
            apparelAttributeValues = ProductCsvConversionFixture.apparelAttributeValues(),
            oldProduct = standaloneProduct(name = "T Shirt").copy(attributeValues = apparelAttributes()),
        )

        val products = fixture.convert(
            """
            Token,Active,Product Name,Fabric Content,Care Instructions,Season
            $PRODUCT_TOKEN,False,T Shirt,50% Fabric,dry    clean    ONLY, fall   /winter
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.valuesOf(ApparelAttributes.CARE_INSTRUCTIONS)).containsExactly("Dry clean only")
        assertThat(product.valuesOf(ApparelAttributes.SEASON)).containsExactly("Fall/Winter")
        assertThat(product.valuesOf(ApparelAttributes.AESTHETIC)).containsExactlyInAnyOrder("Romantic/Whimsical", "Bohemian")
        assertThat(product.valuesOf(ApparelAttributes.FIT)).containsExactly("Plus size")
    }

    @Test
    fun `sets the editable apparel attributes on a product that had none`() {
        val fixture = ProductCsvConversionFixture(
            apparelAttributeValues = ProductCsvConversionFixture.apparelAttributeValues(),
            oldProduct = standaloneProduct(name = "Sweater"),
        )

        val products = fixture.convert(
            """
            Token,Active,Product Name,Fabric Content,Care Instructions,Season
            $PRODUCT_TOKEN,False,Sweater,100% Something,do NOT wash, rESORT
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.valuesOf(ApparelAttributes.CARE_INSTRUCTIONS)).containsExactly("Do not wash")
        assertThat(product.valuesOf(ApparelAttributes.SEASON)).containsExactly("Resort")
    }

    @Test
    fun `clears the editable apparel attributes when their cells are blank, keeping the others`() {
        val fixture = ProductCsvConversionFixture(
            apparelAttributeValues = ProductCsvConversionFixture.apparelAttributeValues(),
            oldProduct = standaloneProduct(name = "T Shirt").copy(attributeValues = apparelAttributes()),
        )

        val products = fixture.convert(
            """
            Token,Active,Product Name,Fabric Content,Care Instructions,Season
            $PRODUCT_TOKEN,False,T Shirt,50% Fabric, , ,
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.valuesOf(ApparelAttributes.CARE_INSTRUCTIONS)).isEmpty()
        assertThat(product.valuesOf(ApparelAttributes.SEASON)).isEmpty()
        assertThat(product.valuesOf(ApparelAttributes.AESTHETIC)).containsExactlyInAnyOrder("Romantic/Whimsical", "Bohemian")
        assertThat(product.valuesOf(ApparelAttributes.FIT)).containsExactly("Plus size")
    }

    @Test
    fun `unsets a per-style minimum order quantity when the csv sets a product minimum`() {
        val products = updateFixture(variantProduct().copy(perStyleMinOrderQuantity = 12L)).convert(
            """
            Token,Active,Product Name,Minimum Order Quantity,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,           False,           Shrek T-Shirt,5,1,    ,
            $SMALL_OPTION_TOKEN,False,Shrek T-Shirt, ,1,Size,Small
            $MEDIUM_OPTION_TOKEN,False,Shrek T-Shirt, ,1,Size,Medium
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.minOrderQuantity).isEqualTo(5L)
        assertThat(product.perStyleMinOrderQuantity).isEqualTo(0L)
    }

    @Test
    fun `leaves a per-style minimum order quantity alone when the csv sets no product minimum`() {
        val products = updateFixture(variantProduct().copy(perStyleMinOrderQuantity = 12L)).convert(
            """
            Token,Active,Product Name,Minimum Order Quantity,Case Size,Option 1 Name,Option 1 Value
            $PRODUCT_TOKEN,           False,           Shrek T-Shirt,0,1,    ,
            $SMALL_OPTION_TOKEN,False,Shrek T-Shirt, ,1,Size,Small
            $MEDIUM_OPTION_TOKEN,False,Shrek T-Shirt, ,1,Size,Medium
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.minOrderQuantity).isEqualTo(0L)
        assertThat(product.perStyleMinOrderQuantity).isNull()
    }

    private fun updateFixture(oldProduct: Product): ProductCsvConversionFixture =
        ProductCsvConversionFixture(oldProduct = oldProduct)

    private fun standaloneProduct(name: String): Product = Product(
        token = PRODUCT_TOKEN,
        brandToken = ProductCsvConversionFixture.BRAND_TOKEN,
        name = name,
        lifecycleState = UNPUBLISHED,
        unitMultiplier = 12L,
        options = listOf(
            ProductOption(
                token = DEFAULT_OPTION_TOKEN,
                lifecycleState = UNPUBLISHED,
                prices = listOf(usaPrice(10_00L, 19_99L)),
            ),
        ),
    )

    private fun variantProduct(
        options: List<ProductOption> = listOf(
            option(SMALL_OPTION_TOKEN, "Size", "S", wholesalePriceCents = 10_00L, retailPriceCents = 19_99L),
            option(MEDIUM_OPTION_TOKEN, "Size", "M", wholesalePriceCents = 11_00L, retailPriceCents = 21_99L),
        ),
        variationMap: ProductVariationMap? = null,
    ): Product = Product(
        token = PRODUCT_TOKEN,
        brandToken = ProductCsvConversionFixture.BRAND_TOKEN,
        name = "Shrek T-Shirt",
        lifecycleState = UNPUBLISHED,
        unitMultiplier = 12L,
        options = options,
        variationMap = variationMap,
    )

    private fun option(
        token: String,
        variationName: String,
        variationValue: String,
        wholesalePriceCents: Long,
        retailPriceCents: Long,
    ): ProductOption = ProductOption(
        token = token,
        lifecycleState = PUBLISHED,
        variations = listOf(ProductVariation(name = variationName, value_ = variationValue)),
        prices = listOf(usaPrice(wholesalePriceCents, retailPriceCents)),
    )

    private fun usaPrice(wholesalePriceCents: Long, retailPriceCents: Long): ProductOption.Price =
        ProductOption.Price(
            geoConstraint = GeoConstraint(country = USA),
            wholesalePrice = moneyOf(wholesalePriceCents, USD),
            retailPrice = moneyOf(retailPriceCents, USD),
        )

    private fun apparelAttributes(): List<ProductTaxonomyAttributeValues> = listOf(
        attributeValues(
            ApparelAttributeSlugs.SEASON.id,
            ApparelAttributes.SEASON,
            listOf(ApparelAttributes.SPRING_SUMMER),
        ),
        attributeValues(
            ApparelAttributeSlugs.CARE_INSTRUCTIONS.id,
            ApparelAttributes.CARE_INSTRUCTIONS,
            listOf(ApparelAttributes.HAND_WASH),
        ),
        attributeValues(
            ApparelAttributeSlugs.AESTHETIC.id,
            ApparelAttributes.AESTHETIC,
            listOf("Romantic/Whimsical", "Bohemian"),
        ),
        attributeValues(ApparelAttributeSlugs.FIT.id, ApparelAttributes.FIT, listOf("Plus size")),
    )

    private fun attributeValues(
        slug: String,
        name: String,
        values: List<String>,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(slug = slug, name = name),
        values = values.map { value -> ProductTaxonomyAttributeValue(value_ = value) },
    )
}

private fun ProductCsvConversionFixture.ConversionOutcome.assertProductNotFound() {
    assertThat(products).isEmpty()
    assertThat(errors).containsExactly(
        ProductCsvError(
            type = ProductCsvError.Type.PRODUCT_NOT_FOUND,
            rowNumber = 2,
            description = "could not find product with token \"$PRODUCT_TOKEN\"",
        ),
    )
}

private fun BrandProductUpdate.optionFor(variationValue: String): BrandProductOptionUpdate =
    options.single { option -> option.variations.single().value_ == variationValue }

private fun BrandProductUpdate.valuesOf(attributeName: String): List<String?> =
    attributeValues.filter { it.attribute?.name == attributeName }.flatMap { it.values }.map { it.value_ }

private fun BrandProductOptionUpdate.assertUsaPrice(
    wholesalePrice: FaireMoney,
    retailPrice: FaireMoney,
) {
    val price = prices.single { it.geoConstraint?.country == USA }
    assertThat(price.wholesalePrice).isEqualTo(wholesalePrice)
    assertThat(price.retailPrice).isEqualTo(retailPrice)
}
