package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.ProductNameValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.NAME_CONTAINS_HTML
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductNameValidatorTest {

    private val brandToken = Token.generate<BRAND>()
    private val validator = ProductNameValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `validate good name`() {
        val productUpdate = BrandProductUpdate(name = "good name", brandToken = brandToken.id)

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `validate missing name`() {
        val productUpdate = BrandProductUpdate(name = null, brandToken = brandToken.id)

        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("name")
            assertThat(error.type).isEqualTo(NAME_IS_MISSING)
            assertThat(error.debugMessage).isEqualTo(NAME_IS_MISSING.localizationKey)
        }
    }

    @Test
    fun `validate long name`() {
        val productUpdate =
            BrandProductUpdate(name = "long name" + "n".repeat(NAME_MAX_LENGTH), brandToken = brandToken.id)

        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("name")
            assertThat(error.type).isEqualTo(NAME_TOO_LONG)
            assertThat(error.debugMessage).isEqualTo(NAME_TOO_LONG.localizationKey)
        }
    }

    @Test
    fun `accepts plain text name`() {
        val productUpdate = BrandProductUpdate(name = "Tom & Jerry Co.", brandToken = brandToken.id)

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `rejects HTML name`() {
        val productUpdate = BrandProductUpdate(name = "\"><img src=qw>", brandToken = brandToken.id)

        val errors = validator.validate(productUpdate, FieldMaskTree.allFields())

        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("name")
            assertThat(error.type).isEqualTo(NAME_CONTAINS_HTML)
            assertThat(error.debugMessage).isEqualTo(NAME_CONTAINS_HTML.localizationKey)
        }
    }

    @Test
    fun `ignores HTML name when brandToken is null`() {
        val productUpdate = BrandProductUpdate(name = "<script>alert(1)</script>", brandToken = null)

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `skips HTML check when update mask omits name`() {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::brandToken).withValue(brandToken.id)
            .addProperty(BrandProductUpdate::description).withValue("changed description")
            .build()
        val productUpdateWithDirtyName = productUpdate.copy(name = "<script>alert(1)</script>")

        assertThat(validator.validate(productUpdateWithDirtyName, FieldMaskTree.create(updateMask))).isEmpty()
    }
}
