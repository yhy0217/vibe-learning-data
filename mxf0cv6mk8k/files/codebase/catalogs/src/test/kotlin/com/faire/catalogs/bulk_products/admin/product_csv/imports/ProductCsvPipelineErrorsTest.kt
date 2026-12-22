package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.api.isBadRequest
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvRowGroupPreparer
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroup
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.product.ApparelAttributes
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvError.Type.CLASSIFICATION_ERROR
import com.faire.proto.data.ProductCsvError.Type.INVALID_CELL_FORMAT
import com.faire.proto.data.ProductCsvError.Type.INVALID_PRODUCT
import com.faire.proto.data.ProductCsvError.Type.INVALID_SHORTHAND
import com.faire.proto.data.ProductCsvError.Type.MISSING_COLUMN
import com.faire.proto.data.ProductCsvError.Type.UNKNOWN_COLUMN
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.fail
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCsvPipelineErrorsTest {
    private val fixture = ProductCsvConversionFixture()

    @Test
    fun `imports every product but reports each unknown column once`() {
        val outcome = fixture.convertReportingErrors(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Category,Category,Category
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,Home Decor: Candles,Home Decor: Garden,Home Decor: Fragrance
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,Men: Men's Apparel  ,Kids: Kids' Apparel,
                         , True,     ,      , ,    ,S ,                    ,                   ,
                         , True,     ,      , ,    ,M ,                    ,                   ,
                         , True,     ,      , ,    ,L ,                    ,                   ,
                         , True,     ,      , ,    ,XL,                    ,                   ,
            """.trimIndent(),
        )

        assertThat(outcome.products.map { it.name }).containsExactly("Vanilla Candle", "Shrek T-Shirt")
        assertThat(outcome.errors).containsExactlyInAnyOrder(
            unknownColumnError(columnNumber = 8),
            unknownColumnError(columnNumber = 9),
            unknownColumnError(columnNumber = 10),
        )
    }

    @Test
    fun `skips blank lines while still numbering rows by their position in the file`() {
        val outcome = fixture.prepare(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
                        ,      ,               ,            ,
            Vanilla Candle,False,$6.00,$11.99,2
                        ,      ,               ,            ,
            """.trimIndent(),
        )

        assertThat(outcome.unmappedColumnErrors).isEmpty()
        val group = assertPrepared(outcome).single()
        assertThat(group.productRow.data.name).isEqualTo("Vanilla Candle")
        assertThat(group.productRow.number).isEqualTo(3)
        assertThat(group.optionRows).isEmpty()
    }

    @Test
    fun `abandons the whole import when a single row fails to parse`() {
        val outcome = fixture.prepare(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Sage Candle,False,$0.50,$1.00,6
            Vanilla Candle,False,FREE,$1.00,6
            Lavender Candle,False,$0.50,$1.00,6
            """.trimIndent(),
        )

        assertThat(assertNotPrepared(outcome)).containsExactly(
            ProductCsvError(
                type = INVALID_CELL_FORMAT,
                cellContents = "FREE",
                columnHeader = "Wholesale Price",
                rowNumber = 3,
                columnNumber = 3,
                description = "column \"Wholesale Price\" (#3) has invalid value \"FREE\": please use MONEY format",
            ),
        )
    }

    @Test
    fun `abandons the whole import when a required column is missing`() {
        val outcome = fixture.prepare(
            """
            Product Name,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(assertNotPrepared(outcome)).containsExactly(
            ProductCsvError(
                type = MISSING_COLUMN,
                description = "the following columns are required: Active",
            ),
        )
    }

    @Test
    fun `abandons the whole import when a single row cannot be classified`() {
        val outcome = fixture.prepare(
            """
            Token,Product Name,Active,Wholesale Price,Retail Price,Case Size
            bad_tok,Vanilla Candle,True,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(assertNotPrepared(outcome)).containsExactly(
            ProductCsvError(
                type = CLASSIFICATION_ERROR,
                rowNumber = 2,
                description = "invalid token \"bad_tok\"",
            ),
        )
    }

    @Test
    fun `abandons the whole import when a single group fails validation`() {
        val outcome = fixture.prepare(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Mickey T-Shirt,True,$6.00,,2,Size,
            ,True,$7.00,$12.99,,,Small
            """.trimIndent(),
        )

        assertThat(assertNotPrepared(outcome)).containsExactly(
            ProductCsvError(
                type = INVALID_SHORTHAND,
                columnHeader = "Wholesale Price",
                columnNumber = 3,
                rowNumber = 2,
                description = "invalid shorthand",
            ),
        )
    }

    @Test
    fun `resolves product types for standalone and variant products`() {
        val products = ProductCsvConversionFixture(taxonomyTypes = setOf("Bath Caddy", "Apron")).convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Product Type
            Vanilla Candle,True ,$6.00,$11.99,2,    ,  ,Bath Caddy
            Shrek T-Shirt ,False,$8.00,$17.99,2,Size,  ,Apron
                          , True,     ,      , ,    ,S ,
                          , True,     ,      , ,    ,M ,
                          , True,     ,      , ,    ,L ,
                          , True,     ,      , ,    ,XL,
            """.trimIndent(),
        )

        assertThat(products.productNamed("Vanilla Candle").taxonomyType?.name).isEqualTo("Bath Caddy")
        assertThat(products.productNamed("Shrek T-Shirt").taxonomyType?.name).isEqualTo("Apron")
    }

    @Test
    fun `reports an unresolvable product type per product row and imports the rest`() {
        val outcome = ProductCsvConversionFixture(taxonomyTypes = setOf("Elixir")).convertReportingErrors(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Product Type
            Vanilla Candle,False,$6.00,$11.99,2,Size,  ,Invalid Type
                          , True,     ,      , ,    ,S ,
                          , True,     ,      , ,    ,M ,
                          , True,     ,      , ,    ,L ,
                          , True,     ,      , ,    ,XL,
            Shrek T-Shirt ,False,$8.00,$17.99,2,Size,  ,Elixir
                          , True,     ,      , ,    ,S ,
                          , True,     ,      , ,    ,M ,
                          , True,     ,      , ,    ,L ,
                          , True,     ,      , ,    ,XL,
            Invalid Product,False,$6.00,$11.99,2,   ,  ,Other Invalid-Type
            """.trimIndent(),
        )

        assertThat(outcome.errors).containsExactlyInAnyOrder(
            ProductCsvError(
                type = INVALID_PRODUCT,
                rowNumber = 2,
                description = "Taxonomy type not found: Invalid Type",
            ),
            ProductCsvError(
                type = INVALID_PRODUCT,
                rowNumber = 12,
                description = "Taxonomy type not found: Other Invalid-Type",
            ),
        )
        assertThat(outcome.products.map { it.name }).containsExactly("Shrek T-Shirt")
        assertThat(outcome.products.single().taxonomyType?.name).isEqualTo("Elixir")
    }

    @Test
    fun `rejects an option group whose variation name is missing`() {
        val csvWithNoVariationName =
            """
            Product Name  ,Active,Description                        ,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt ,False ,Funny shirt that kids love.        ,               ,            ,2        ,             ,
                          ,True  ,                                   ,$4.00          , $9.99      ,         ,             ,Baby
                          ,True  ,                                   ,$9.00          ,$18.99      ,         ,             ,Adult
            """.trimIndent()

        assertThatThrownBy { fixture.convert(csvWithNoVariationName) }
            .isBadRequest("No variation name specified")
    }

    @Test
    fun `carries apparel care instructions and season onto the product, normalising casing and spacing`() {
        val products = apparelFixture().convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Description,Fabric Content, Care Instructions, Season
            Vanilla Candle,False,$6.00,$11.99,2,   ,  ,A candle,100% Fabric, Dry clean only , spring / summer
            Mickey T-Shirt,False,$8  ,$17.99,2,Size,  ,It's a shirt!,90% Fabric,Hand Wash ,pre- fall
                         , True,     ,      , ,    ,S ,    ,    ,    ,
                         , True,     ,      , ,    ,M ,    ,    ,    ,
            Cool Candle,False,$6.00,$11.99,2,   ,  ,Description,100% Fabric, Dry clean only , core
            """.trimIndent(),
        )

        products.productNamed("Vanilla Candle").assertApparelFields("Dry clean only", "Spring/Summer")
        products.productNamed("Mickey T-Shirt").assertApparelFields("Hand wash", "Pre-Fall")
        products.productNamed("Cool Candle").assertApparelFields("Dry clean only", "Core")
    }

    @Test
    fun `leaves apparel attributes off a product whose apparel cells are blank, ignoring option rows`() {
        val products = apparelFixture().convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Description,Fabric Content, Care Instructions, Season
            Shrek T-Shirt,False,$8.00,$17.99,2,Size,  ,Another shirt!,80% Fabric,    ,
                         , True,     ,      , ,    ,S ,    ,    , do not wash ,
                         , True,     ,      , ,    ,M ,    ,    ,    ,Resort
                         , True,     ,      , ,    ,L ,    ,60% Fabric,Hand Wash,spring/summer
                         , True,     ,      , ,    ,XL,    ,    ,    ,
            """.trimIndent(),
        )

        val product = products.productNamed("Shrek T-Shirt")
        assertThat(product.description).isEqualTo("Another shirt!")
        assertThat(product.attributeValues).isEmpty()
        assertThat(product.options.map { it.variations.single().value_ })
            .containsExactlyInAnyOrder("S", "M", "L", "XL")
    }

    @Test
    fun `keeps a quoted field containing a comma in a single cell`() {
        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Description
            Vanilla Candle,False,$6.00,$11.99,2,"Subtle vanilla, for the home"
            """.trimIndent(),
        )

        val product = products.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.description).isEqualTo("Subtle vanilla, for the home")
        assertThat(product.unitMultiplier).isEqualTo(2L)
    }

    @Test
    fun `keeps a quoted field containing a newline in a single row`() {
        val products = fixture.convert(
            "Product Name,Active,Wholesale Price,Retail Price,Case Size,Description\n" +
                "Vanilla Candle,False,$6.00,$11.99,2,\"Subtle vanilla.\nFor the home.\"\n" +
                "Sage Candle,False,$7.00,$12.99,2,Sage\n",
        )

        assertThat(products.map { it.name }).containsExactly("Vanilla Candle", "Sage Candle")
        assertThat(products.first().description).isEqualTo("Subtle vanilla.\nFor the home.")
    }

    @Test
    fun `carries a description longer than 500 characters through unchanged`() {
        val longDescription = "This is a description that is more than 500 characters long. ".repeat(10).take(601)
        assertThat(longDescription.length).isEqualTo(601)

        val products = fixture.convert(
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Description
            Vanilla Candle,False,$6.00,$11.99,2,$longDescription
            """.trimIndent(),
        )

        assertThat(products.single().description).isEqualTo(longDescription)
    }

    private fun apparelFixture(): ProductCsvConversionFixture =
        ProductCsvConversionFixture(apparelAttributeValues = ProductCsvConversionFixture.apparelAttributeValues())

    private fun unknownColumnError(columnNumber: Long): ProductCsvError = ProductCsvError(
        type = UNKNOWN_COLUMN,
        cellContents = "Category",
        columnHeader = "Category",
        columnNumber = columnNumber,
        description = "Skipping unknown column \"Category\" (#$columnNumber)",
    )

    private fun assertPrepared(
        outcome: ProductCsvRowGroupPreparer.PreparedRowGroups,
    ): List<ProductRowGroup> = when (val result = outcome.rowGroups) {
        is CsvResult.Success -> result.value
        is CsvResult.Failure -> fail("Expected the csv to prepare, got ${result.error}")
    }

    private fun assertNotPrepared(
        outcome: ProductCsvRowGroupPreparer.PreparedRowGroups,
    ): List<ProductCsvError> = when (val result = outcome.rowGroups) {
        is CsvResult.Success -> fail("Expected the csv to fail preparation")
        is CsvResult.Failure -> result.error
    }
}

private fun List<BrandProductUpdate>.productNamed(name: String): BrandProductUpdate = single { it.name == name }

private fun BrandProductUpdate.assertApparelFields(careInstructions: String, apparelSeason: String) {
    assertThat(soleValueOf(ApparelAttributes.CARE_INSTRUCTIONS)).isEqualTo(careInstructions)
    assertThat(soleValueOf(ApparelAttributes.SEASON)).isEqualTo(apparelSeason)
}

private fun BrandProductUpdate.soleValueOf(attributeName: String): String? =
    attributeValues.single { it.attribute?.name == attributeName }.values.single().value_
