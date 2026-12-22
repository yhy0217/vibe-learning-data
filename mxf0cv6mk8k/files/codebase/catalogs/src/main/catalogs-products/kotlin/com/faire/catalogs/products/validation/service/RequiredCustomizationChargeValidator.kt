@file:TagProductArea(ProductArea.PRODUCT_EDITOR)

package com.faire.catalogs.products.validation.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isNonZero
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationsV2

/**
 * Detects products that put a fee on a required customization. Required customizations must be
 * free, since cart and checkout assume they add no cost.
 */
internal object RequiredCustomizationChargeValidator {
    /**
     * Returns true if a legacy customization field is required, active, and charges a non-zero fee.
     */
    fun hasChargeOnRequiredCustomization(customization: ProductCustomization): Boolean =
        customization.required == true &&
            customization.active != false &&
            customization.additionalCharges.any { it.additionalCharge?.isNonZero() == true }

    /**
     * Returns true if V2 customizations are marked required, have at least one active field, and
     * charge a non-zero product-level fee.
     */
    fun hasChargeOnRequiredCustomizationV2(customizationsV2: ProductCustomizationsV2): Boolean =
        customizationsV2.required == true &&
            customizationsV2.customizations.any { it.active != false } &&
            customizationsV2.additionalCharges.any { it.additionalCharge?.isNonZero() == true }
}
