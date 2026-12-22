package com.faire.test.shop_integration.brands_shopify

import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariationOrdering
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlan
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroup
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroupProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanCategory
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanFulfillmentTrigger
import jakarta.inject.Inject
import java.time.Instant
import java.util.UUID

private const val VARIATION_NAME = "Color"
private const val OPTION_PRICE_MINOR = 1_000L

internal class PreorderProductSeeder @Inject internal constructor(
    private val clock: Clock,
    private val posProductOptionFactory: DbPosProductOption.Factory,
    private val sellingPlanGroupFactory: DbShopifySellingPlanGroup.Factory,
    private val sellingPlanFactory: DbShopifySellingPlan.Factory,
    private val sellingPlanGroupProductOptionFactory: DbShopifySellingPlanGroupProductOption.Factory,
) {
    fun seed(
        session: WriteSession,
        dbPosLink: DbPosLink,
        name: String,
        currencyCode: String,
        description: String? = null,
        tags: Set<String> = setOf(),
        optionValues: List<String> = listOf("Blue"),
        preorderPlanExactTime: Instant? = null,
    ): DbPosProduct {
        val dbPosProduct = DbPosProduct(dbPosLink, "product-${UUID.randomUUID()}")
        dbPosProduct.name = name
        dbPosProduct.description = description
        dbPosProduct.external_updated_at = clock.currentInstant()
        dbPosProduct.transientJson = "{}"
        session.save(dbPosProduct)
        dbPosProduct.setTagsV2(session, tags)
        session.save(DbPosVariationOrdering(VARIATION_NAME, optionValues, dbPosProduct, 0))
        val dbPreorderGroup = preorderPlanExactTime?.let { exactTime ->
            seedPreorderGroup(session = session, dbPosLink = dbPosLink, exactTime = exactTime)
        }
        for ((index, optionValue) in optionValues.withIndex()) {
            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = "option-${dbPosProduct.id}-$index",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            )
            session.save(dbPosProductOption)
            session.save(
                DbPosVariation(
                    name = VARIATION_NAME,
                    value = optionValue,
                    posProductOption = dbPosProductOption,
                    index = 0,
                ),
            )
            session.save(
                DbPosProductOptionPrice(
                    posLinkId = dbPosLink.id,
                    dbPosProductOption = dbPosProductOption,
                    currencyCode = currencyCode,
                    priceMinor = OPTION_PRICE_MINOR,
                ),
            )
            if (dbPreorderGroup != null) {
                sellingPlanGroupProductOptionFactory.create(session, dbPreorderGroup, dbPosProductOption)
            }
        }
        return dbPosProduct
    }

    private fun seedPreorderGroup(
        session: WriteSession,
        dbPosLink: DbPosLink,
        exactTime: Instant,
    ): DbShopifySellingPlanGroup {
        val dbGroup = sellingPlanGroupFactory.create(
            session = session,
            dbPosLink = dbPosLink,
            externalId = "preorder-group",
            name = "Pre-order",
            merchantCode = "pre-order",
            appId = null,
        )
        sellingPlanFactory.create(
            session = session,
            dbPosLink = dbPosLink,
            dbSellingPlanGroup = dbGroup,
            externalId = "preorder-plan",
            name = "Pre-order",
            category = ShopifySellingPlanCategory.PRE_ORDER,
            fulfillmentTrigger = ShopifySellingPlanFulfillmentTrigger.EXACT_TIME,
            fulfillmentExactTime = exactTime,
        )
        return dbGroup
    }
}
