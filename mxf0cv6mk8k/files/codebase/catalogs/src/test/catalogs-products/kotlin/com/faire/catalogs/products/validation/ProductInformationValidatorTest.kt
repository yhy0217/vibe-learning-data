package com.faire.catalogs.products.validation

import com.faire.api.isBadRequest
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation.Companion.MAX_CONTENT_LENGTH
import com.faire.catalogs.products.validation.service.ProductInformationValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductInformationValidatorTest {
    private val validator = ProductInformationValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `empty result if update mask does not contain product information`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `badRequest thrown if any product information is longer than max content length`() {
        // given
        val productInformation = listOf(
            ProductInformation(fieldContent = "a".repeat(MAX_CONTENT_LENGTH + 1)),
            ProductInformation(fieldContent = "b".repeat(MAX_CONTENT_LENGTH)),
            ProductInformation(fieldContent = "c".repeat(MAX_CONTENT_LENGTH - 1)),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::productInformation).withValue(productInformation)
            .build()
        val productUpdate = BrandProductUpdate(productInformation = productInformation)

        // then
        assertThatThrownBy {
            validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))
        }.isBadRequest("Product information cannot be longer than $MAX_CONTENT_LENGTH characters")

        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.allFields())
        }.isBadRequest("Product information cannot be longer than $MAX_CONTENT_LENGTH characters")
    }

    @Test
    fun `empty result if all product information is within max content length`() {
        // given
        val productInformation = listOf(
            ProductInformation(fieldContent = "a".repeat(MAX_CONTENT_LENGTH)),
            ProductInformation(fieldContent = "b".repeat(MAX_CONTENT_LENGTH)),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::productInformation).withValue(productInformation)
            .build()
        val productUpdate = BrandProductUpdate(productInformation = productInformation)

        // then
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `badRequest thrown if there's ingredient product information but no taxonomy type`() {
        // given
        val productInformation = listOf(
            ProductInformation(fieldContent = "unrelated"),
            ProductInformation(
                fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                fieldContent = "sugar, syrup, dextrose, fructose, glucose",
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::productInformation).withValue(productInformation)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(null)
            .build()
        val productUpdate = BrandProductUpdate(productInformation = productInformation)

        // then
        assertThatThrownBy {
            validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))
        }.isBadRequest()

        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.allFields())
        }.isBadRequest()
    }

    @Test
    fun `empty result if ingredient product information and a taxonomy type`() {
        // given
        val productInformation = listOf(
            ProductInformation(fieldContent = "unrelated"),
            ProductInformation(
                fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                fieldContent = "sugar, syrup, dextrose, fructose, glucose",
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::productInformation).withValue(productInformation)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(token = "tt_token"))
            .build()
        val productUpdate = BrandProductUpdate(
            productInformation = productInformation,
            taxonomyType = TaxonomyType(token = "tt_token"),
        )

        // then
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `empty result if ingredient product information and no change for taxonomy type`() {
        // given
        val productInformation = listOf(
            ProductInformation(fieldContent = "unrelated"),
            ProductInformation(
                fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                fieldContent = "sugar, syrup, dextrose, fructose, glucose",
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::productInformation).withValue(productInformation)
            .build()

        // then
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
    }
}
