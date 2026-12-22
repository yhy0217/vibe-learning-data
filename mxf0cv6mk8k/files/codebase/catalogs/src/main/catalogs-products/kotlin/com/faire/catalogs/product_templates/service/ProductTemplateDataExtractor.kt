@file:TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)

package com.faire.catalogs.product_templates.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductTemplateData
import com.faire.proto.data.TemplateField
import com.faire.proto.data.TemplateField.ATTRIBUTES
import com.faire.proto.data.TemplateField.OPTIONS
import com.faire.proto.data.TemplateField.PRODUCT_TYPE
import com.faire.proto.data.TemplateField.SELLING_METHOD
import com.faire.proto.data.TemplateField.TEMPLATE_PRICE
import com.faire.proto.product.BrandProductUpdate

internal object ProductTemplateDataExtractor {
    fun extract(product: BrandProductUpdate, includedFields: List<TemplateField>): ProductTemplateData {
        return applyFieldMask(
            data = ProductTemplateData(
                taxonomyType = product.taxonomyType,
                attributeValues = product.attributeValues,
                variationMap = product.variationMap,
                unitMultiplier = product.unitMultiplier,
                minOrderQuantity = product.minOrderQuantity,
                perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
                prices = product.options.firstOrNull()?.prices.orEmpty(),
            ),
            includedFields = includedFields,
        )
    }

    fun applyFieldMask(data: ProductTemplateData, includedFields: List<TemplateField>): ProductTemplateData {
        val fields = includedFields.toSet()
        return data.copy(
            includedFields = includedFields,
            taxonomyType = data.taxonomyType.takeIf { PRODUCT_TYPE in fields },
            attributeValues = if (ATTRIBUTES in fields) data.attributeValues else listOf(),
            variationMap = data.variationMap.takeIf { OPTIONS in fields },
            unitMultiplier = data.unitMultiplier.takeIf { SELLING_METHOD in fields },
            minOrderQuantity = data.minOrderQuantity.takeIf { SELLING_METHOD in fields },
            perStyleMinOrderQuantity = data.perStyleMinOrderQuantity.takeIf { SELLING_METHOD in fields },
            prices = if (TEMPLATE_PRICE in fields) data.prices else listOf(),
        )
    }
}
