package com.faire.catalogs.product_templates

import com.faire.api.isBadRequest
import com.faire.catalogs.product_templates.service.ProductTemplateFieldValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TemplateField.ATTRIBUTES
import com.faire.proto.data.TemplateField.OPTIONS
import com.faire.proto.data.TemplateField.PRODUCT_TYPE
import com.faire.proto.data.TemplateField.SELLING_METHOD
import com.faire.proto.data.TemplateField.TEMPLATE_PRICE
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductTemplateFieldValidatorTest {
    @Test
    fun `rejects an empty field list`() {
        assertThatThrownBy {
            ProductTemplateFieldValidator.validate(listOf())
        }.isBadRequest("A template must include at least one field")
    }

    @Test
    fun `rejects product type without attributes`() {
        assertThatThrownBy {
            ProductTemplateFieldValidator.validate(listOf(PRODUCT_TYPE, SELLING_METHOD))
        }.isBadRequest("A template that includes product type must also include attributes")
    }

    @Test
    fun `accepts product type together with attributes`() {
        assertThatCode {
            ProductTemplateFieldValidator.validate(listOf(PRODUCT_TYPE, ATTRIBUTES))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts attributes without product type`() {
        assertThatCode {
            ProductTemplateFieldValidator.validate(listOf(ATTRIBUTES))
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts every other single v1 field on its own`() {
        assertThatCode {
            ProductTemplateFieldValidator.validate(listOf(OPTIONS))
            ProductTemplateFieldValidator.validate(listOf(SELLING_METHOD))
            ProductTemplateFieldValidator.validate(listOf(TEMPLATE_PRICE))
        }.doesNotThrowAnyException()
    }
}
