package com.faire.catalogs.products.validation.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.product.BrandProductOptionUpdate

data class ValidatedProductOptionData(
    /**
     * The unvalidated option
     * TODO: eventually remove this
     */
    val option: BrandProductOptionUpdate,
    val prices: Map<PriceGeoConstraint, ValidatedOptionPrice>,
    val globalTradeItemNumber: GlobalTradeItemNumber?,
    val updateMask: FieldMaskTree<BrandProductOptionUpdate>,
) {
    class Builder(
        private val option: BrandProductOptionUpdate,
        private val updateMask: FieldMaskTree<BrandProductOptionUpdate>,
    ) {
        private var prices: Map<PriceGeoConstraint, ValidatedOptionPrice> = mapOf()
        private var globalTradeItemNumber: GlobalTradeItemNumber? = null

        fun prices(prices: Map<PriceGeoConstraint, ValidatedOptionPrice>): Builder {
            this.prices = prices
            return this
        }

        fun globalTradeItemNumber(globalTradeItemNumber: GlobalTradeItemNumber?): Builder {
            this.globalTradeItemNumber = globalTradeItemNumber
            return this
        }

        fun build(): ValidatedProductOptionData {
            return ValidatedProductOptionData(
                option = option,
                prices = prices,
                globalTradeItemNumber = globalTradeItemNumber,
                updateMask = updateMask,
            )
        }
    }
}

/**
 * Wraps [BrandProductOptionUpdate] inside [ValidatedProductOptionData] for cases where
 * the required validated fields have not yet been moved from the proto to the validated
 * class
 */
fun List<BrandProductOptionUpdate>.wrapInValidatedProductOptionData(): List<ValidatedProductOptionData> {
    return map { ValidatedProductOptionData(it, mapOf(), null, FieldMaskTree.allFields<BrandProductOptionUpdate>()) }
}

/**
 * Function for converting well-formed [BrandProductOptionUpdate]s to [ValidatedProductOptionData]
 */
fun List<BrandProductOptionUpdate>.asValidatedOptionData(): List<ValidatedProductOptionData> {
    return map { it.asValidatedOptionData() }
}

/**
 * Function for converting well-formed [BrandProductOptionUpdate]s to [ValidatedProductOptionData]
 */
fun BrandProductOptionUpdate.asValidatedOptionData(): ValidatedProductOptionData {
    return ValidatedProductOptionData(
        option = this,
        prices = prices.map { it.toValidated() }.associateBy { it.priceGeoConstraint },
        globalTradeItemNumber = this.gtin?.let { GlobalTradeItemNumber.createOrThrow(it) },
        updateMask = FieldMaskTree.create<BrandProductOptionUpdate>(this.updateMask),
    )
}

fun Map<Token<PRODUCT_OPTION>, FieldMaskTree<BrandProductOptionUpdate>>.getMaskForOption(
    option: BrandProductOptionUpdate,
): FieldMaskTree<BrandProductOptionUpdate> {
    // null option token indicates "create" in which case all fields are considered "in" the update
    return if (option.token == null) {
        FieldMaskTree.allFields<BrandProductOptionUpdate>()
    } else {
        get(option.token!!.toToken()) ?: FieldMaskTree.allFields<BrandProductOptionUpdate>()
    }
}

fun BrandProductOptionUpdate.getMask(): FieldMaskTree<BrandProductOptionUpdate> {
    return if (token == null) {
        FieldMaskTree.allFields()
    } else {
        FieldMaskTree.create(updateMask)
    }
}
