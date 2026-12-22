package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.catalogs.proto.WebBridgeRelevancePriority
import com.faire.common.HtmlCleaner
import com.faire.common.getDateTime
import com.faire.money.MoneyUtils
import com.faire.proto.data.FaireMoney
import com.faire.vendor.amazon.dynamodb.DynamoDBItem

internal object WebBridgeParserProductDataDynamoConverter {
    fun fromItem(item: DynamoDBItem): WebBridgeParserProductData? {
        val title = item.getString(PRODUCT_TITLE) ?: return null
        val description = HtmlCleaner.htmlToText(item.getString(PRODUCT_DESCRIPTION))
        val categories = item.get<List<String>>(PRODUCT_CATEGORY) ?: listOf()
        val imageUrls = item.get<List<String>>(IMAGES) ?: listOf()
        val price = item.convertToFaireMoney()
        val inStock = item.getBoolean(IN_STOCK)
        val sku = item.getStringOrNumber(SKU)
        val options = item.buildOptionsList()
        val sortKey = item.primaryKey.sort?.second as? String ?: return null
        val pageUrl = item.getString(PAGE_URL) ?: ""
        val url = item.getString(URL) ?: ""
        val canonicalCrawlToken = item.getString(CANONICAL_CRAWL_TOKEN)
        val bestSellerOrNewProduct = item.getBoolean(BEST_SELLER_OR_NEW_PRODUCT)
        val isCanonical = item.getBoolean(IS_CANONICAL) ?: true
        val isActive = item.getBoolean(IS_ACTIVE) ?: true
        val isEligibleProductListing = item.getBoolean(IS_ELIGIBLE_PRODUCT_LISTING) ?: true
        val heroImageUrl = item.getString(HERO_IMAGE)
        val productOptionOrder = item.get<Number>(PRODUCT_OPTION_ORDER)?.toInt()
        val rtlShouldBeVisible = item.getBoolean(RTL_SHOULD_BE_VISIBLE)
        val rtlRanking = item.get<Number>(RTL_RANKING)?.toInt()
        val rtlIsInitialRtl = item.getBoolean(RTL_IS_INITIAL_RTL)
        val rtlCrawlSequenceNumber = item.get<Number>(RTL_CRAWL_SEQUENCE_NUMBER)?.toInt()
        val rtlIsFinalized = item.getBoolean(RTL_IS_FINALIZED)
        val rtlFreezeAt = item.parseTimestamp(RTL_FREEZE_AT)
        // The DS-side parser writes lowercase values (e.g. "low", "medium", "top"); the BE-side write
        // path uses the enum's uppercase name. Normalize to upper-case before resolving so both
        // sources round-trip cleanly.
        val relevancePriority = item.getString(RELEVANCE_PRIORITY)?.let {
            runCatching { WebBridgeRelevancePriority.valueOf(it.uppercase()) }.getOrNull()
        }
        val relevanceCluster = item.getString(RELEVANCE_CLUSTER)
        val runToken = item.getString(RUN_TOKEN)
        val firstScrapedAt = item.parseTimestamp(FIRST_SCRAPED_AT)

        return WebBridgeParserProductData(
            pageUrl = pageUrl,
            url = url,
            title = title,
            description = description,
            categories = categories,
            imageUrls = imageUrls,
            price = price,
            inStock = inStock,
            sku = sku,
            options = options,
            sortKey = sortKey,
            canonicalCrawlToken = canonicalCrawlToken,
            bestSellerOrNewProduct = bestSellerOrNewProduct,
            isCanonical = isCanonical,
            isActive = isActive,
            isEligibleProductListing = isEligibleProductListing,
            heroImageUrl = heroImageUrl,
            productOptionOrder = productOptionOrder,
            rtlShouldBeVisible = rtlShouldBeVisible,
            rtlRanking = rtlRanking,
            rtlIsInitialRtl = rtlIsInitialRtl,
            rtlCrawlSequenceNumber = rtlCrawlSequenceNumber,
            rtlIsFinalized = rtlIsFinalized,
            rtlFreezeAt = rtlFreezeAt,
            relevancePriority = relevancePriority,
            relevanceCluster = relevanceCluster,
            runToken = runToken,
            firstScrapedAt = firstScrapedAt,
        )
    }

    fun toAttributes(value: WebBridgeParserProductData): Map<String, Any> {
        return buildMap {
            put(PAGE_URL, value.pageUrl)
            put(URL, value.url)
            put(PRODUCT_TITLE, value.title)
            value.description?.let { put(PRODUCT_DESCRIPTION, it) }
            put(PRODUCT_CATEGORY, value.categories)
            put(IMAGES, value.imageUrls)
            value.inStock?.let { put(IN_STOCK, it) }
            value.sku?.let { put(SKU, it) }
            value.canonicalCrawlToken?.let { put(CANONICAL_CRAWL_TOKEN, it) }

            val price = value.price
            if (price != null) {
                val amountCents = price.amountCents
                val currency = price.currency
                if (amountCents != null && currency != null) {
                    put(PRICE, MoneyUtils.convertCentsToDollars(amountCents))
                    put(CURRENCY, currency)
                }
            }

            putAll(mapOptionsToAttributes(value.options))
            value.bestSellerOrNewProduct?.let { put(BEST_SELLER_OR_NEW_PRODUCT, it) }
            put(IS_CANONICAL, value.isCanonical)
            put(IS_ACTIVE, value.isActive)
            put(IS_ELIGIBLE_PRODUCT_LISTING, value.isEligibleProductListing)
            value.heroImageUrl?.let { put(HERO_IMAGE, it) }
            value.productOptionOrder?.let { put(PRODUCT_OPTION_ORDER, it) }
            value.rtlShouldBeVisible?.let { put(RTL_SHOULD_BE_VISIBLE, it) }
            value.rtlRanking?.let { put(RTL_RANKING, it) }
            value.rtlIsInitialRtl?.let { put(RTL_IS_INITIAL_RTL, it) }
            value.rtlCrawlSequenceNumber?.let { put(RTL_CRAWL_SEQUENCE_NUMBER, it) }
            value.rtlIsFinalized?.let { put(RTL_IS_FINALIZED, it) }
            value.rtlFreezeAt?.let { put(RTL_FREEZE_AT, it.getDateTime()) }
            value.relevancePriority?.let { put(RELEVANCE_PRIORITY, it.name) }
            value.relevanceCluster?.let { put(RELEVANCE_CLUSTER, it) }
            value.runToken?.let { put(RUN_TOKEN, it) }
            value.firstScrapedAt?.let { put(FIRST_SCRAPED_AT, it.getDateTime()) }
        }
    }

    private fun DynamoDBItem.getStringOrNumber(attributeName: String): String? {
        val value = get<Any>(attributeName) ?: return null
        return when (value) {
            is String -> value
            is Number -> value.toString()
            else -> null
        }
    }

    private fun DynamoDBItem.convertToFaireMoney(): FaireMoney? {
        val amount = getDouble(PRICE) ?: return null
        val currency = getString(CURRENCY) ?: return null
        val amountCents = MoneyUtils.convertDollarsToCents(amount)

        return FaireMoney(
            amountCents = amountCents,
            currency = currency,
        )
    }

    private fun DynamoDBItem.buildOptionsList(): List<WebBridgeParserProductOptionData> {
        val optionVariant = get<Map<String, String>>(OPTION_VARIANT) ?: return listOf()

        return optionVariant.map { (name, value) ->
            WebBridgeParserProductOptionData(name = name, value = value)
        }
    }

    private fun mapOptionsToAttributes(options: List<WebBridgeParserProductOptionData>?): Map<String, Any> {
        return if (options == null) {
            mapOf()
        } else {
            mapOf(OPTION_VARIANT to options.associate { it.name to it.value })
        }
    }

    private const val PAGE_URL = "page_url"
    private const val URL = "url"
    private const val PRODUCT_TITLE = "product_title"
    private const val PRODUCT_DESCRIPTION = "product_description"
    private const val PRODUCT_CATEGORY = "product_category"
    private const val PRICE = "price"
    private const val CURRENCY = "currency"
    private const val IN_STOCK = "in_stock"
    private const val SKU = "sku"
    private const val IMAGES = "images"
    private const val OPTION_VARIANT = "option_variant"
    private const val CANONICAL_CRAWL_TOKEN = "canonical_crawl_token"
    private const val BEST_SELLER_OR_NEW_PRODUCT = "best_seller_or_new_product"
    private const val IS_CANONICAL = "is_canonical"
    private const val IS_ACTIVE = "is_active"
    private const val IS_ELIGIBLE_PRODUCT_LISTING = "is_eligible_product_listing"
    private const val HERO_IMAGE = "hero_image"
    private const val PRODUCT_OPTION_ORDER = "product_option_order"
    private const val RTL_SHOULD_BE_VISIBLE = "rtl_should_be_visible"
    private const val RTL_RANKING = "rtl_ranking"
    private const val RTL_IS_INITIAL_RTL = "rtl_is_initial_rtl"
    private const val RTL_CRAWL_SEQUENCE_NUMBER = "rtl_crawl_sequence_number"
    private const val RTL_IS_FINALIZED = "rtl_is_finalized"
    private const val RTL_FREEZE_AT = "rtl_freeze_at"
    private const val RELEVANCE_PRIORITY = "relevance_priority"
    private const val RELEVANCE_CLUSTER = "relevance_cluster"
    private const val RUN_TOKEN = "run_token"
    private const val FIRST_SCRAPED_AT = "first_scraped_at"
}
