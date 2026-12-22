package com.faire.catalogs.inventory

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.api.ProductOptionTokenFetcher
import com.faire.catalogs.inventory.service.CatalogsProductInventoryCsvParser
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.BRAND_CODE
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.ON_HAND_UNITS
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.RowError.ErrorType.DUPLICATE_EXISTING_SKU
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.RowError.ErrorType.DUPLICATE_SKU_IN_ROW
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.RowError.ErrorType.INVALID_UNITS
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.RowError.ErrorType.NO_MATCH
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.opencsv.CSVReader
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.StringReader

@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsProductInventoryCsvParserTest {
    private val productOptionTokenFetcher = mockk<ProductOptionTokenFetcher>()
    private val parser = CatalogsProductInventoryCsvParser(productOptionTokenFetcher)

    private val brandToken = Token.generate<BRAND>()

    private val csvHeader = "${BRAND_CODE.name},${ON_HAND_UNITS.name}"

    // region extractMappings

    @Test
    fun `get mapping for an empty csv throws bad request`() {
        assertThatThrownBy {
            parser.extractMappings(CSVReader(StringReader("")))
        }.isBadRequest("The provided CSV file is empty")
    }

    @Test
    fun `can find missing columns when extracting mappings`() {
        with(
            parser.extractMappings(
                csvReader(
                    """
                    sku
                    12345
                    """,
                ),
            ),
        ) {
            assertThat(fieldMappings.single().suppliedFieldName).isEqualTo("sku")
            assertThat(missingColumns.single()).isEqualTo(ON_HAND_UNITS)
        }

        with(
            parser.extractMappings(
                csvReader(
                    """
                    Column 1,units_on_hand
                    1,2
                    """,
                ),
            ),
        ) {
            assertThat(fieldMappings.firstOrNull { it.mappedFieldName == ON_HAND_UNITS }!!.suppliedFieldName)
                .isEqualTo("units_on_hand")
            assertThat(missingColumns.single()).isEqualTo(BRAND_CODE)
        }

        with(
            parser.extractMappings(
                csvReader(
                    """
                    sk,unit color,available sizes,unit material
                    1,blue,M,cotton
                    """,
                ),
            ),
        ) {
            assertThat(fieldMappings).allMatch { it.mappedFieldName == null }
            assertThat(missingColumns).containsExactlyInAnyOrder(BRAND_CODE, ON_HAND_UNITS)
        }
    }

    @Test
    fun `can match on hand units column when extracting mappings`() {
        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,units_on_hand
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("units_on_hand")
            assertThat(columnIndex).isEqualTo(1)
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,on hand units,available units
                    12345,5,7
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("on hand units")
            assertThat(columnIndex).isEqualTo(1)
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,units
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("units")
            assertThat(columnIndex).isEqualTo(1)
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,name,ON-HAND-UNITS
                    333,candle,5
                    222,hat,10
                    111,umbrella,7
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("ON-HAND-UNITS")
            assertThat(columnIndex).isEqualTo(2)
            assertThat(examples).containsExactlyInAnyOrder("5", "10", "7")
        }
    }

    @Test
    fun `can extract examples from csv columns`() {
        with(
            parser.extractMappings(
                csvReader(
                    """
                    sku,units_on_hand,name,color
                    A,5,,red
                    ,5,product_b,
                    ,5,product_c,yellow
                    ,5,product_d,green
                    E,5,product_e,purple
                    F,5,product_f,
                    G,5,product_g,aqua
                    """,
                ),
            ),
        ) {
            assertThat(fieldMappings.firstOrNull { it.suppliedFieldName == "sku" }!!.examples)
                .containsExactlyInAnyOrder("A", "E", "F", "G")
            assertThat(fieldMappings.firstOrNull { it.suppliedFieldName == "units_on_hand" }!!.examples)
                .allMatch { it == "5" }
            assertThat(fieldMappings.firstOrNull { it.suppliedFieldName == "name" }!!.examples)
                .containsExactlyInAnyOrder("product_b", "product_c", "product_d", "product_e", "product_f")
            assertThat(fieldMappings.firstOrNull { it.suppliedFieldName == "color" }!!.examples)
                .containsExactlyInAnyOrder("red", "yellow", "green", "purple", "aqua")
        }
    }

    @Test
    fun `can match alternate on hand units column names when extracting mappings`() {
        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,Stock
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("Stock")
            assertThat(columnIndex).isEqualTo(1)
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,Inventory
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("Inventory")
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,Quantity
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("Quantity")
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,Qty
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("Qty")
        }

        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,On Hand
                    12345,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("On Hand")
        }
    }

    @Test
    fun `specific on hand units column wins over generic alternate when both present`() {
        with(
            getOnHandFieldMapping(
                csvReader(
                    """
                    sku,Stock,On Hand Units
                    12345,in_stock,5
                    """,
                ),
            ),
        ) {
            assertThat(suppliedFieldName).isEqualTo("On Hand Units")
            assertThat(columnIndex).isEqualTo(2)
        }

        with(
            parser.extractMappings(
                csvReader(
                    """
                    sku,Stock,On Hand Units
                    12345,in_stock,5
                    """,
                ),
            ),
        ) {
            assertThat(fieldMappings.first { it.suppliedFieldName == "Stock" }.mappedFieldName).isNull()
        }
    }

    @Test
    fun `only first matching on hand units column is mapped when multiple alternate names present`() {
        with(
            parser.extractMappings(
                csvReader(
                    """
                    sku,On Hand,Stock
                    12345,5,7
                    """,
                ),
            ),
        ) {
            val onHandMappings = fieldMappings.filter { it.mappedFieldName == ON_HAND_UNITS }
            assertThat(onHandMappings).hasSize(1)
            assertThat(onHandMappings.single().suppliedFieldName).isEqualTo("On Hand")
            assertThat(fieldMappings.first { it.suppliedFieldName == "Stock" }.mappedFieldName).isNull()
            assertThat(missingColumns).doesNotContain(ON_HAND_UNITS)
        }
    }

    // endregion

    // region extractRows

    @Test
    fun `extractRows returns bad request when brand code index is negative`() {
        assertThatThrownBy {
            parser.extractRows(
                inputStream = "$csvHeader\nABC,5".byteInputStream(),
                brandToken = brandToken,
                brandCodeIndex = -1,
                inventoryUnitsIndex = 1,
            )
        }.isBadRequest("Index for sku should not be negative")
    }

    @Test
    fun `extractRows returns bad request when inventory units index is negative`() {
        assertThatThrownBy {
            parser.extractRows(
                inputStream = "$csvHeader\nABC,5".byteInputStream(),
                brandToken = brandToken,
                brandCodeIndex = 0,
                inventoryUnitsIndex = -1,
            )
        }.isBadRequest("Index for on_hand_units should not be negative")
    }

    @Test
    fun `extractRows returns bad request when indices are the same`() {
        assertThatThrownBy {
            parser.extractRows(
                inputStream = "$csvHeader\nABC,5".byteInputStream(),
                brandToken = brandToken,
                brandCodeIndex = 0,
                inventoryUnitsIndex = 0,
            )
        }.isBadRequest("Indices should be unique.")
    }

    @Test
    fun `extractRows matches brand code to product option token`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf("ABC" to listOf(optionToken))

        val response = parser.extractRows(
            inputStream = "$csvHeader\nABC,5".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).hasSize(1)
        assertThat(response.matchedRows.single().brandCode).isEqualTo("ABC")
        assertThat(response.matchedRows.single().productOptionToken).isEqualTo(optionToken.toString())
        assertThat(response.matchedRows.single().onHandUnits).isEqualTo(5)
        assertThat(response.rowErrors).isEmpty()
    }

    @Test
    fun `extractRows reports NO_MATCH for unrecognized brand code`() {
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf()

        val response = parser.extractRows(
            inputStream = "$csvHeader\nUNKNOWN,5".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).isEmpty()
        assertThat(response.rowErrors).hasSize(1)
        assertThat(response.rowErrors.single().brandCode).isEqualTo("UNKNOWN")
        assertThat(response.rowErrors.single().error).isEqualTo(NO_MATCH)
    }

    @Test
    fun `extractRows reports DUPLICATE_SKU_IN_ROW when same brand code appears twice`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf("ABC" to listOf(optionToken))

        val response = parser.extractRows(
            inputStream = "$csvHeader\nABC,5\nABC,10".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).isEmpty()
        assertThat(response.rowErrors).hasSize(1)
        assertThat(response.rowErrors.single().brandCode).isEqualTo("ABC")
        assertThat(response.rowErrors.single().error).isEqualTo(DUPLICATE_SKU_IN_ROW)
    }

    @Test
    fun `extractRows reports DUPLICATE_EXISTING_SKU when multiple product options share a brand code`() {
        val optionToken1 = Token.generate<PRODUCT_OPTION>()
        val optionToken2 = Token.generate<PRODUCT_OPTION>()
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf("ABC" to listOf(optionToken1, optionToken2))

        val response = parser.extractRows(
            inputStream = "$csvHeader\nABC,5".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).isEmpty()
        assertThat(response.rowErrors).hasSize(1)
        assertThat(response.rowErrors.single().brandCode).isEqualTo("ABC")
        assertThat(response.rowErrors.single().error).isEqualTo(DUPLICATE_EXISTING_SKU)
    }

    @Test
    fun `extractRows reports INVALID_UNITS when units value is not a number`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf("ABC" to listOf(optionToken))

        val response = parser.extractRows(
            inputStream = "$csvHeader\nABC,not_a_number".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).isEmpty()
        assertThat(response.rowErrors).hasSize(1)
        assertThat(response.rowErrors.single().brandCode).isEqualTo("ABC")
        assertThat(response.rowErrors.single().error).isEqualTo(INVALID_UNITS)
    }

    @Test
    fun `extractRows allows null on hand units`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf("ABC" to listOf(optionToken))

        val response = parser.extractRows(
            inputStream = "$csvHeader\nABC,".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).hasSize(1)
        assertThat(response.matchedRows.single().onHandUnits).isNull()
        assertThat(response.rowErrors).isEmpty()
    }

    @Test
    fun `extractRows skips rows with empty brand code`() {
        every {
            productOptionTokenFetcher.getTokensByBrandCodes(brandToken, any())
        } returns mapOf()

        val response = parser.extractRows(
            inputStream = "$csvHeader\n,5".byteInputStream(),
            brandToken = brandToken,
            brandCodeIndex = 0,
            inventoryUnitsIndex = 1,
        )

        assertThat(response.matchedRows).isEmpty()
        assertThat(response.rowErrors).isEmpty()
    }

    // endregion

    private fun csvReader(content: String): CSVReader {
        return CSVReader(StringReader(content.trimIndent()))
    }

    private fun getOnHandFieldMapping(csvReader: CSVReader): GetProductInventoryCsvMappingResponse.FieldMapping {
        return parser.extractMappings(csvReader).fieldMappings
            .single { it.mappedFieldName == ON_HAND_UNITS }
    }
}
