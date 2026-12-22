package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccAttributeEntry
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRow
import com.faire.catalogs.products.tax.classification.service.SftpFileGenerator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.Instant

@TagProductArea(ProductArea.TAXES)
internal class SftpFileGeneratorTest {

    private val generator = SftpFileGenerator()

    @Test
    fun `generateProductOptionsCsv produces correct filename`() {
        val result = generator.generateProductOptionsCsv(
            rows = listOf(sampleRow()),
            batchId = "batch-1",
            timestamp = Instant.ofEpochSecond(1_700_000_000L),
        )
        assertThat(result.filename).isEqualTo("faire_products_batch_batch-1_1700000000.csv")
    }

    @Test
    fun `generateProductOptionsCsv includes header row with attribute columns`() {
        val result = generator.generateProductOptionsCsv(
            rows = listOf(sampleRow()),
            batchId = "b",
            timestamp = Instant.EPOCH,
        )
        val firstLine = result.content.lines().first()
        assertThat(firstLine).contains(
            "taxonomy_type_name",
            "product_token",
            "product_option_token",
            "global_trade_item_number",
            "tariff_code",
            "attribute_slug_1",
            "attribute_name_1",
            "language_1",
            "attribute_value_1",
            "attribute_slug_30",
        )
    }

    @Test
    fun `generateProductOptionsCsv includes data rows`() {
        val row = sampleRow()
        val result = generator.generateProductOptionsCsv(
            rows = listOf(row),
            batchId = "b",
            timestamp = Instant.EPOCH,
        )
        val lines = result.content.lines()
        assertThat(lines).hasSizeGreaterThanOrEqualTo(2)
        assertThat(lines[1]).contains(
            row.taxonomyTypeName,
            row.productToken,
            row.productOptionToken,
            row.productName,
        )
    }

    @Test
    fun `generateProductOptionsCsv includes attribute values in data row`() {
        val row = sampleRow().copy(
            attributes = listOf(
                AmtccAttributeEntry(slug = "ta-diet", name = "Diet", language = "ENG", value = "Kosher"),
                AmtccAttributeEntry(slug = "ta-ingredients", name = "Ingredients", language = "ENG", value = "Semisweet"),
            ),
        )
        val result = generator.generateProductOptionsCsv(
            rows = listOf(row),
            batchId = "b",
            timestamp = Instant.EPOCH,
        )
        val dataLine = result.content.lines()[1]
        assertThat(dataLine).contains("ta-diet", "Diet", "Kosher", "ta-ingredients", "Ingredients", "Semisweet")
    }

    @Test
    fun `generateProductOptionsCsv handles empty rows`() {
        val result = generator.generateProductOptionsCsv(
            rows = listOf(),
            batchId = "empty",
            timestamp = Instant.EPOCH,
        )
        val nonBlankLines = result.content.lines().filter { it.isNotBlank() }
        assertThat(nonBlankLines).hasSize(1)
        assertThat(nonBlankLines.first()).contains("taxonomy_type_name")
    }

    @Test
    fun `generateProductOptionsCsv throws when required field is missing`() {
        val rowWithMissingProductName = sampleRow().copy(productName = "")
        assertThatThrownBy {
            generator.generateProductOptionsCsv(
                rows = listOf(rowWithMissingProductName),
                batchId = "b",
                timestamp = Instant.EPOCH,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("missing required AMTCC fields")
            .hasMessageContaining("product_name")
    }

    @Test
    fun `generateProductOptionsCsv throws when file exceeds size limit`() {
        val limitedGenerator = SftpFileGenerator(maxFileSizeBytes = 1_000)
        val largeRow = sampleRow().copy(
            productDescription = "x".repeat(2_000),
        )
        assertThatThrownBy {
            limitedGenerator.generateProductOptionsCsv(
                rows = listOf(largeRow),
                batchId = "b",
                timestamp = Instant.EPOCH,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("exceeds size limit")
    }

    @Test
    fun `writeToTempFile and cleanupTempFile work correctly`() {
        val content = "test,csv,content"
        val path = generator.writeToTempFile("test.csv", content)
        try {
            assertThat(Files.exists(path)).isTrue()
            assertThat(Files.readString(path)).isEqualTo(content)
        } finally {
            generator.cleanupTempFile(path)
        }
        assertThat(Files.exists(path)).isFalse()
    }

    private fun sampleRow(): AmtccProductOptionRow = AmtccProductOptionRow(
        taxonomyTypeName = "Acne/Hydrocolloid Patch",
        productToken = "p_abc123",
        brandToken = "b_brand1",
        productOptionToken = "po_opt1",
        productOptionName = "default",
        globalTradeItemNumber = "012345678901",
        tariffCode = "2106.90",
        sku = "CH026",
        productName = "Chorus Target",
        productDescription = "Targets blemishes and trouble spots.",
        shortDescriptionEnglish = "Organic Calendula, Organic Echinacea",
        attributes = listOf(
            AmtccAttributeEntry(slug = "ta-diet", name = "Diet", language = "ENG", value = "Kosher"),
        ),
    )
}
