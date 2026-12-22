package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Properties

private const val BULK_PRODUCTS_STRINGS = "catalogs_brand_bulk_products_migrating/strings_en.properties"
private val PLACEHOLDER_PATTERN = Regex("\\{(\\w+)\\s*[,}]")

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class SharedErrorKeyOverrideTest {
    @Test
    fun `every bulk upload copy uses exactly the argument and sheet argument names of its override`() {
        val properties = Properties()
        checkNotNull(javaClass.classLoader.getResourceAsStream(BULK_PRODUCTS_STRINGS)).use { properties.load(it) }

        for (override in SharedErrorKeyOverride.entries) {
            val copy = properties.getProperty(override.bulkKey)

            assertThat(copy).describedAs(override.bulkKey).isNotNull()
            assertThat(PLACEHOLDER_PATTERN.findAll(copy).mapToSet { it.groupValues[1] })
                .describedAs(override.bulkKey)
                .isEqualTo(override.argNames.toSet() + override.sheetArg?.argNames.orEmpty())
        }
    }

    @Test
    fun `shared key override needs the arguments its copy uses`() {
        val validDate = SharedErrorKeyOverride.CSV_VALID_DATE

        assertThat(SharedErrorKeyOverride.forSharedKey(validDate.sharedKey, listOf("2026-13-01", "Ship By Date")))
            .isEqualTo(validDate)
        assertThat(SharedErrorKeyOverride.forSharedKey(validDate.sharedKey, listOf("2026-13-01"))).isNull()
        assertThat(SharedErrorKeyOverride.forSharedKey("product.validation.prohibited_product", listOf())).isNull()
    }

    @Test
    fun `service error code override only applies when its arguments are known without the exception`() {
        assertThat(
            SharedErrorKeyOverride.forServiceErrorCode(
                ProductValidationException(ProductValidationException.Type.NAME_IS_MISSING).errorCode,
            ),
        ).isEqualTo(SharedErrorKeyOverride.NAME_IS_MISSING)
        assertThat(
            SharedErrorKeyOverride.forServiceErrorCode(
                ProductValidationException(EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE).errorCode,
            ),
        ).isEqualTo(SharedErrorKeyOverride.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE)
        assertThat(
            SharedErrorKeyOverride.forServiceErrorCode(
                ProductValidationException(CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS).errorCode,
            ),
        ).isNull()
    }
}
