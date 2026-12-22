package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.preorder_sync.ProductPreorderSignalFields
import com.faire.shop_integration.link.brand.preorder_sync.VariantPreorderSignalFields
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import java.time.LocalDate

/**
 * The current preorder dates of a Faire option that is a preorder there. [shipWindow] is null for a preorder with no
 * ship date yet, which catalogs allows on draft products.
 */
internal data class FaireOptionPreorderDates(
    val shipWindow: DateInterval?,
    val orderDeadline: LocalDate?,
)

/**
 * Every preorder signal field of one product option, from its product and from the option itself, whether or not that
 * field's source matched, together with the Faire option's current preorder dates. [faireOptionPreorderDates] is null
 * when the option is not on Faire or is not a preorder there; an option that is already a preorder on Faire keeps its
 * preorder fields unless its product or option has a usable Shopify ship date.
 */
internal data class ProductOptionDateSourceFields(
    val productSignalFields: ProductPreorderSignalFields,
    val productOptionSignalFields: VariantPreorderSignalFields,
    val faireOptionPreorderDates: FaireOptionPreorderDates?,
) {
    val posProductOptionId: Id<DbPosProductOption>
        get() = productOptionSignalFields.posProductOptionId
}
