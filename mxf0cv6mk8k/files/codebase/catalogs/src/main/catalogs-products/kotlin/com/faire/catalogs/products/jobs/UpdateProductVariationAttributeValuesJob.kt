package com.faire.catalogs.products.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.google.inject.Key

/**
 * A job that triggers the update of product variation attribute values. It will only update the variant attributes
 * if there are none specified by the brand, and will not override existing mappings.
 *
 * This job is just a trigger, and does not encode the attribute values to be assigned to the product variations.
 * Those are computed by the job handler based on the variation names, values, and attribute names and values.
 *
 * This runs at a delay after every product update, and will only run if the brand has not updated the variant
 * attributes in the intervening time.
 *
 * [productToken]: The target
 * [brandToken]: The brand that owns the product
 * [attributeSetVersion]: The optimistic lock version when this job was generated. Used to avoid clobbering brand
 * actions.
 * [localeKey]: The brand's locale key
 */
internal data class UpdateProductVariationAttributeValuesJob(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val attributeSetVersion: Long,
    val localeKey: LocaleKey,
) : MqJob {
    override fun seedMap(): Map<Key<*>, Any> {
        return localeKey.seedMap()
    }
}
