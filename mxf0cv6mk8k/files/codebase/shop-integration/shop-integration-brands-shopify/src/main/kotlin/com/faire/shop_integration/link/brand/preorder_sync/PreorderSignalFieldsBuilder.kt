package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.castAs
import com.faire.persistence.get
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreorderSignalFieldsBuilder @Inject constructor() {
    /**
     * Call in the session that already loaded [dbPosProduct]'s options and their variations. In a fresh session the
     * options' lazy one-to-one extensions cost about three extra queries per option.
     */
    fun build(session: ReadSession, dbPosProduct: DbPosProduct): ProductPreorderSignalFields {
        val dbOptions = dbPosProduct.undeletedOptions
        val preorderSellingPlansByOptionId = PreorderSellingPlanLoader.loadSellingPlansByOptionId(
            session = session,
            posProductOptionIds = dbOptions.mapToSet { it.id },
        )
        return ProductPreorderSignalFields(
            title = dbPosProduct.name,
            descriptionHtml = dbPosProduct.description,
            tags = dbPosProduct.tags_v2.mapToSet { it.tag },
            templateSuffix = session.get<DbShopifyPosProductTemplateSuffix>(dbPosProduct.id.castAs())?.templateSuffix,
            variants = dbOptions.map { dbOption ->
                VariantPreorderSignalFields(
                    posProductOptionId = dbOption.id,
                    optionValues = dbOption.variations.map { it.value },
                    preorderSellingPlans = preorderSellingPlansByOptionId[dbOption.id].orEmpty(),
                )
            },
        )
    }
}
