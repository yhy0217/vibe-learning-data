package com.faire.catalogs.product_change_history.recording

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.product_change_history.service.recording.EnrichedProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryValidationException
import com.faire.catalogs.product_change_history.service.recording.RealProductChangeHistoryValidator
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryValidatorTest {
    private lateinit var validator: RealProductChangeHistoryValidator

    @BeforeEach
    fun setUp() {
        validator = RealProductChangeHistoryValidator(dbEntities = setOf(DbCatalogProduct::class.java))
    }

    @Test
    fun `should pass validation for valid entry`() {
        val entry = createValidEntry()

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation when entityName is blank`() {
        val entry = createValidEntry(entityName = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("entityName cannot be blank")
            }
    }

    @Test
    fun `should fail validation when entityName is not registered as a database entity`() {
        val entry = createValidEntry(entityName = "non_existent_table")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("entityName is not registered as a database entity")
            }
    }

    @Test
    fun `should fail validation when entityIdentifier is blank`() {
        val entry = createValidEntry(entityIdentifier = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("entityIdentifier cannot be blank")
            }
    }

    @Test
    fun `should fail validation when fieldName is blank`() {
        val entry = createValidEntry(fieldName = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("fieldName cannot be blank")
            }
    }

    @Test
    fun `should fail validation when versionId is blank`() {
        val entry = createValidEntry(versionId = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("versionId cannot be blank")
            }
    }

    @Test
    fun `should fail validation when mdcOp is blank`() {
        val entry = createValidEntry(mdcOp = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("mdcOp cannot be blank")
            }
    }

    @Test
    fun `should pass validation when mdcOp is null`() {
        val entry = createValidEntry(mdcOp = null)

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation when mdcRop is blank`() {
        val entry = createValidEntry(mdcRop = "")

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("mdcRop cannot be blank")
            }
    }

    @Test
    fun `should pass validation when mdcRop is null`() {
        val entry = createValidEntry(mdcRop = null)

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation for ADDED operation when beforeValue is not null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            beforeValue = "old value",
            afterValue = "new value",
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).anyMatch { it.contains("ADDED operation should have null beforeValue") }
            }
    }

    @Test
    fun `should fail validation for ADDED operation when afterValue is null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            beforeValue = null,
            afterValue = null,
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("ADDED operation must have afterValue")
            }
    }

    @Test
    fun `should pass validation for ADDED operation with null beforeValue and non-null afterValue`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            beforeValue = null,
            afterValue = "new value",
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation for REMOVED operation when afterValue is not null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.REMOVED,
            beforeValue = "old value",
            afterValue = "new value",
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).anyMatch { it.contains("REMOVED operation should have null afterValue") }
            }
    }

    @Test
    fun `should fail validation for REMOVED operation when beforeValue is null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.REMOVED,
            beforeValue = null,
            afterValue = null,
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("REMOVED operation must have beforeValue")
            }
    }

    @Test
    fun `should pass validation for REMOVED operation with non-null beforeValue and null afterValue`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.REMOVED,
            beforeValue = "old value",
            afterValue = null,
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation for MODIFIED operation when beforeValue is null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            beforeValue = null,
            afterValue = "new value",
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("MODIFIED operation must have beforeValue")
            }
    }

    @Test
    fun `should fail validation for MODIFIED operation when afterValue is null`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            beforeValue = "old value",
            afterValue = null,
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("MODIFIED operation must have afterValue")
            }
    }

    @Test
    fun `should pass validation for MODIFIED operation with both beforeValue and afterValue`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
            beforeValue = "old value",
            afterValue = "new value",
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation for unknown change operation`() {
        val entry = createValidEntry(
            changeOperation = ProductFieldChange.ChangeOperation.CHANGE_OPERATION_UNKNOWN,
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).anyMatch { it.contains("Unknown change operation") }
            }
    }

    @Test
    fun `should fail validation when fieldName exceeds 255 characters`() {
        val longFieldName = "a".repeat(256)
        val entry = createValidEntry(fieldName = longFieldName)

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).anyMatch { it.contains("fieldName exceeds maximum length of 255 characters") }
            }
    }

    @Test
    fun `should pass validation when fieldName is exactly 255 characters`() {
        val fieldName = "a".repeat(255)
        val entry = createValidEntry(fieldName = fieldName)

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation when both changeUserToken and changeApiPartnerToken are present`() {
        val entry = createValidEntry(
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("Change has both user and API partner tokens")
            }
    }

    @Test
    fun `should pass validation when an External API V2 change has both user and API partner tokens`() {
        val entry = createValidEntry(
            changeSource = Product.CreatedWith.EXTERNAL_API_V2,
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should pass validation when a Brand MCP change has both user and API partner tokens`() {
        val entry = createValidEntry(
            changeSource = Product.CreatedWith.BRAND_MCP,
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should fail validation when a non External API change has both user and API partner tokens`() {
        val entry = createValidEntry(
            changeSource = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).contains("Change has both user and API partner tokens")
            }
    }

    @Test
    fun `should pass validation when only changeUserToken is present`() {
        val entry = createValidEntry(
            changeUserToken = Token.generate<USER>(),
            changeApiPartnerToken = null,
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should pass validation when only changeApiPartnerToken is present`() {
        val entry = createValidEntry(
            changeUserToken = null,
            changeApiPartnerToken = Token.generate<API_PARTNER>(),
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should pass validation when both changeUserToken and changeApiPartnerToken are null`() {
        val entry = createValidEntry(
            changeUserToken = null,
            changeApiPartnerToken = null,
        )

        assertThatNoException().isThrownBy { validator.validate(entry) }
    }

    @Test
    fun `should collect multiple validation errors`() {
        val entry = createValidEntry(
            entityName = "",
            fieldName = "",
            fieldType = ProductFieldChange.FieldType.LIFECYCLE_STATE,
            changeOperation = ProductFieldChange.ChangeOperation.ADDED,
            beforeValue = "should be null",
            afterValue = null,
        )

        assertThatThrownBy { validator.validate(entry) }
            .isInstanceOf(ProductChangeHistoryEntryValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductChangeHistoryEntryValidationException
                assertThat(validationException.errors).hasSizeGreaterThan(1)
                assertThat(validationException.errors).contains("entityName cannot be blank")
                assertThat(validationException.errors).contains("fieldName cannot be blank")
            }
    }

    private fun createValidEntry(
        token: Token<PRODUCT_CHANGE_HISTORY_ENTRY> = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
        productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
        versionId: String = "version-1",
        changedAt: DateTime = TestClock().currentDateTime(),
        entityName: String = "products",
        entityIdentifier: String = "123",
        changeOperation: ProductFieldChange.ChangeOperation = ProductFieldChange.ChangeOperation.ADDED,
        changeSource: Product.CreatedWith? = null,
        changeUserToken: Token<USER>? = null,
        changeApiPartnerToken: Token<API_PARTNER>? = null,
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
        fieldName: String = "lifecycleState",
        fieldType: ProductFieldChange.FieldType = ProductFieldChange.FieldType.LIFECYCLE_STATE,
        beforeValue: String? = null,
        afterValue: String? = "new value",
        mdcOp: String? = "op-123",
        mdcRop: String? = "rop-456",
    ): EnrichedProductChangeHistoryEntry {
        return EnrichedProductChangeHistoryEntry(
            token = token,
            productToken = productToken,
            versionId = versionId,
            changedAt = changedAt,
            entityTableName = entityName,
            entityIdentifier = entityIdentifier,
            changeOperation = changeOperation,
            changeSource = changeSource,
            changeUserToken = changeUserToken,
            changeApiPartnerToken = changeApiPartnerToken,
            productOptionToken = productOptionToken,
            productOptionName = productOptionName,
            fieldName = fieldName,
            fieldType = fieldType,
            beforeValue = beforeValue,
            afterValue = afterValue,
            mdcOp = mdcOp,
            mdcRop = mdcRop,
            inventoryLocationToken = null,
        )
    }
}
