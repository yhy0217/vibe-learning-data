@file:TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)

package com.faire.catalogs.product_templates.service

import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TemplateField
import com.faire.proto.data.TemplateField.ATTRIBUTES
import com.faire.proto.data.TemplateField.PRODUCT_TYPE

internal object ProductTemplateFieldValidator {
    fun validate(includedFields: List<TemplateField>) {
        requireRequest(includedFields.isNotEmpty()) {
            "A template must include at least one field"
        }

        requireRequest(PRODUCT_TYPE !in includedFields || ATTRIBUTES in includedFields) {
            "A template that includes product type must also include attributes"
        }
    }
}
