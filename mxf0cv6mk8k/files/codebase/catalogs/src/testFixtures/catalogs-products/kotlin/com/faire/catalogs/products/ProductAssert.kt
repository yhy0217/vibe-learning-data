package com.faire.catalogs.products

import com.faire.localization.LocaleKey
import com.faire.proto.data.Product
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.ProductTaxonomyAttributeValues
import org.assertj.core.api.AbstractObjectAssert
import org.assertj.core.api.Assertions.assertThat

/**
 * ProductAssert is used to assert details of the Product proto
 */
class ProductAssert(
    private val actual: Product,
) : AbstractObjectAssert<ProductAssert, Product>(actual, ProductAssert::class.java) {
    fun hasProductNameOverride(
        expectedName: String,
        expectedLocale: LocaleKey,
    ): ProductAssert {
        with(actual.translationOverrides.single { it.fieldName == NAME.name }) {
            assertThat(fieldValue).isEqualTo(expectedName)
            assertThat(locale).isEqualTo(expectedLocale.toProto())
        }

        return this
    }

    fun hasProductDescriptionOverride(
        expectedDescription: String,
        expectedLocale: LocaleKey,
    ): ProductAssert {
        with(actual.translationOverrides.single { it.fieldName == DESCRIPTION.name }) {
            assertThat(fieldValue).isEqualTo(expectedDescription)
            assertThat(locale).isEqualTo(expectedLocale.toProto())
        }

        return this
    }

    fun hasProductShortDescriptionOverride(
        expectedShortDescription: String,
        expectedLocale: LocaleKey,
    ): ProductAssert {
        with(actual.translationOverrides.single { it.fieldName == DESCRIPTION.name }) {
            assertThat(fieldValue).isEqualTo(expectedShortDescription)
            assertThat(locale).isEqualTo(expectedLocale.toProto())
        }

        return this
    }

    fun hasProductTaxonomyAttributeValues(
        attributeValues: List<ProductTaxonomyAttributeValues>,
    ): ProductAssert {
        val actualAttributeValues = actual.attributeValues
        assertThat(actualAttributeValues).hasSameSizeAs(attributeValues)
        for (actualAttributeValue in actualAttributeValues) {
            val attributeValue = attributeValues.single { it.attribute!! == actualAttributeValue.attribute!! }
            assertThat(attributeValue.values).containsExactlyInAnyOrderElementsOf(actualAttributeValue.values)
        }

        return this
    }

    companion object {
        fun assertProduct(actual: Product): ProductAssert {
            return ProductAssert(actual)
        }
    }
}
