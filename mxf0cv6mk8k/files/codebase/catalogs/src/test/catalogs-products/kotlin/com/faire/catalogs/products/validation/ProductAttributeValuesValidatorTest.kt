package com.faire.catalogs.products.validation

import com.faire.api.isBadRequest
import com.faire.catalogs.products.validation.service.ProductAttributeValuesValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.BLANK_STRING_ATTRIBUTE_VALUE
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType.SELECT_CONSTRAINED_STRING
import com.faire.proto.data.TaxonomyAttributeType.TEXT
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val validTaxonomyAttributeToken = "ta_valid"
private const val validTaxonomyAttributeValueToken = "tv_valid"

private val validConstrainedStringAttribute = ProductTaxonomyAttribute(
    token = validTaxonomyAttributeToken,
    type = SELECT_CONSTRAINED_STRING,
)

private val validTextAttribute = ProductTaxonomyAttribute(
    token = validTaxonomyAttributeToken,
    type = TEXT,
)

@TagProductArea(ProductArea.TAXONOMY)
internal class ProductAttributeValuesValidatorTest {
    private val validator = ProductAttributeValuesValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `specific mask - empty result if attributes are not being updated`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `badRequest is thrown when an invalid attribute token is used for SELECT_CONSTRAINED_STRING`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(token = "invalid", type = SELECT_CONSTRAINED_STRING),
                values = listOf(ProductTaxonomyAttributeValue(token = validTaxonomyAttributeValueToken)),
            ),
        )

        // then
        assertBadRequest(attributeValues) { "Attributes must have attribute tokens." }
        assertBadRequestWithMask(attributeValues) { "Attributes must have attribute tokens." }
    }

    @Test
    fun `badRequest is thrown when empty attribute values is used for SELECT_CONSTRAINED_STRING`() {
        // given
        val attributeValues1 = listOf(
            ProductTaxonomyAttributeValues(attribute = validConstrainedStringAttribute, values = listOf()),
        )
        val attributeValues2 = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validConstrainedStringAttribute,
                values = listOf(ProductTaxonomyAttributeValue(token = validTaxonomyAttributeValueToken)),
            ),
            ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(token = "ta_valid2"),
                values = listOf(),
            ),
        )

        // then
        assertBadRequest(attributeValues1) { "There must be at least one attribute value." }
        assertBadRequest(attributeValues2) { "There must be at least one attribute value." }
        assertBadRequestWithMask(attributeValues1) { "There must be at least one attribute value." }
        assertBadRequestWithMask(attributeValues2) { "There must be at least one attribute value." }
    }

    @Test
    fun `badRequest is thrown when an invalid attribute value token is used for SELECT_CONSTRAINED_STRING`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validConstrainedStringAttribute,
                values = listOf(ProductTaxonomyAttributeValue(token = "invalid")),
            ),
        )

        // then
        assertBadRequest(attributeValues) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
        assertBadRequestWithMask(attributeValues) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
    }

    @Test
    fun `badRequest is thrown when both a valid attribute value token and TEXT value type is used`() {
        // given
        // Request contains an attribute value with a valid token and a intValue
        val attributeValues1 = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validConstrainedStringAttribute,
                values = listOf(
                    ProductTaxonomyAttributeValue(token = validTaxonomyAttributeValueToken, intValue = 100),
                ),
            ),
        )
        // Request contains an attribute value with a valid token and a strValue
        val attributeValues2 = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validConstrainedStringAttribute,
                values = listOf(
                    ProductTaxonomyAttributeValue(token = validTaxonomyAttributeValueToken, strValue = "text"),
                ),
            ),
        )

        // then
        assertBadRequest(attributeValues1) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
        assertBadRequest(attributeValues2) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
        assertBadRequestWithMask(attributeValues1) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
        assertBadRequestWithMask(attributeValues2) {
            "Attribute values must have attribute value tokens or either integer or string values."
        }
    }

    @Test
    fun `empty result if a valid attribute value token is used for SELECT_CONSTRAINED_STRING`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validConstrainedStringAttribute,
                values = listOf(ProductTaxonomyAttributeValue(token = validTaxonomyAttributeValueToken)),
            ),
        )

        // then
        assertNoErrors(attributeValues)
        assertNoErrorsWithMask(attributeValues)
    }

    @Test
    fun `empty result if valid TEXT attribute value is used`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validTextAttribute,
                values = listOf(ProductTaxonomyAttributeValue(strValue = "text")),
            ),
        )

        // then
        assertNoErrors(attributeValues)
        assertNoErrorsWithMask(attributeValues)
    }

    @Test
    fun `badRequest is thrown if multiple values are provided for a TEXT type attribute`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validTextAttribute,
                values = listOf(
                    ProductTaxonomyAttributeValue(strValue = "text1"),
                    ProductTaxonomyAttributeValue(strValue = "text2"),
                ),
            ),
        )

        // then
        assertBadRequest(attributeValues) {
            "String attributes must have a single value. AttributeValue: ${attributeValues[0]} for  Product: null"
        }
        assertBadRequestWithMask(attributeValues) {
            "String attributes must have a single value. AttributeValue: ${attributeValues[0]} for  Product: null"
        }
    }

    @Test
    fun `badRequest is thrown if TEXT attribute value contains both a token and strValue`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validTextAttribute,
                values = listOf(ProductTaxonomyAttributeValue(token = "someToken", strValue = "text")),
            ),
        )

        // then
        assertBadRequest(attributeValues) { "String attributes can't link to a taxonomy attribute value." }
        assertBadRequestWithMask(attributeValues) { "String attributes can't link to a taxonomy attribute value." }
    }

    @Test
    fun `error is returned if TEXT attribute type contains blank attribute value`() {
        // given
        val productUpdate = BrandProductUpdate(
            attributeValues = listOf(
                ProductTaxonomyAttributeValues(
                    attribute = validTextAttribute,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "  ")),
                ),
            ),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).singleElement()
            .satisfies(::assertError)
    }

    @Test
    fun `specific mask - error is returned if TEXT attribute type contains null or blank attribute value`() {
        // given
        val attributeValues = listOf(
            ProductTaxonomyAttributeValues(
                attribute = validTextAttribute,
                values = listOf(ProductTaxonomyAttributeValue(strValue = "  ")),
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::attributeValues).withValue(attributeValues)
            .build()

        // then
        assertThat(
            validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask)),
        ).singleElement().satisfies(::assertError)
    }

    private fun assertError(error: ProductValidationException) {
        assertThat(error.type).isEqualTo(BLANK_STRING_ATTRIBUTE_VALUE)
        assertThat(error.debugMessage).isEqualTo(BLANK_STRING_ATTRIBUTE_VALUE.localizationKey)
    }

    private fun assertBadRequest(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        errorMessageProvider: () -> String,
    ) {
        val productUpdate = BrandProductUpdate(attributeValues = attributeValues)
        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.allFields())
        }.isBadRequest().hasMessage(errorMessageProvider())
    }

    private fun assertBadRequestWithMask(
        attributeValues: List<ProductTaxonomyAttributeValues>,
        errorMessageProvider: () -> String,
    ) {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::attributeValues).withValue(attributeValues)
            .build()
        assertThatThrownBy {
            validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))
        }.isBadRequest().hasMessage(errorMessageProvider())
    }

    private fun assertNoErrors(attributeValues: List<ProductTaxonomyAttributeValues>) {
        val productUpdate = BrandProductUpdate(attributeValues = attributeValues)
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    private fun assertNoErrorsWithMask(attributeValues: List<ProductTaxonomyAttributeValues>) {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::attributeValues).withValue(attributeValues)
            .build()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))).isEmpty()
    }
}
