package com.faire.shop_integration.faire.brand.sync.product.status

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal object PosProductStatusSyncEligibilityEvaluator {
    private val RELEVANT_PROPERTIES_WHEN_PRODUCT_IS_ACTIVE = setOf(
        DbPosProduct::imagesV2,
        DbPosProduct::options,
    )

    fun isEligibleForStatusSync(
        posProductChangeSet: ChangeSet,
        posProductStatus: String?,
        posProductDeleted: Boolean,
        log: (String) -> Unit,
    ): Boolean {
        if (hasProductBeenUndeleted(posProductChangeSet, log)) {
            return true
        }

        if (!isPosProductActive(posProductStatus, posProductDeleted, log)) {
            return false
        }

        return hasRelevantPropertyChanged(posProductChangeSet, log)
    }

    private fun hasProductBeenUndeleted(
        posProductChangeSet: ChangeSet,
        log: (String) -> Unit,
    ): Boolean {
        val deletedChangedTo = posProductChangeSet[DbPosProduct::deleted]?.newValue
        log("`deleted` value in the change set $deletedChangedTo")
        return deletedChangedTo == false
    }

    private fun isPosProductActive(
        status: String?,
        deleted: Boolean,
        log: (String) -> Unit,
    ): Boolean {
        val isActive = status?.let { it == ShopifyProduct.Status.active.name } ?: deleted

        if (!isActive) {
            log("Product is not in active state")
        }

        return isActive
    }

    private fun hasRelevantPropertyChanged(
        posProductChangeSet: ChangeSet,
        log: (String) -> Unit,
    ): Boolean {
        return RELEVANT_PROPERTIES_WHEN_PRODUCT_IS_ACTIVE.any { property ->
            val propertyChanged = when {
                property == DbPosProduct::imagesV2 -> {
                    val imageChangeSet = posProductChangeSet[property] as? PropertyChange.Collection<Id<DbPosImageV2>>
                    imageChangeSet?.added?.isNotEmpty() == true
                }
                posProductChangeSet.containsProperty(property) -> true
                else -> false
            }
            if (propertyChanged) {
                log("Property $property changed")
            }
            propertyChanged
        }
    }
}
