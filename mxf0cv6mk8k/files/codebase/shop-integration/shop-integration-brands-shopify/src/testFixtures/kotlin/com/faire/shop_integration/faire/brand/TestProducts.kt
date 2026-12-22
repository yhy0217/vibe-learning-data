package com.faire.shop_integration.faire.brand

import com.faire.common.SecureRandomString
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.proto.shopify.ShopifyProductVariant.PresentmentPrice
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatchTable
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.graphql.client.shopify.generated.CreateProduct
import com.graphql.client.shopify.generated.CreateProductVariant
import com.graphql.client.shopify.generated.enums.ProductStatus
import com.graphql.client.shopify.generated.enums.WeightUnit
import com.graphql.client.shopify.generated.inputs.InventoryItemInput
import com.graphql.client.shopify.generated.inputs.InventoryItemMeasurementInput
import com.graphql.client.shopify.generated.inputs.OptionSetInput
import com.graphql.client.shopify.generated.inputs.OptionValueSetInput
import com.graphql.client.shopify.generated.inputs.ProductSetInput
import com.graphql.client.shopify.generated.inputs.ProductVariantSetInput
import com.graphql.client.shopify.generated.inputs.ProductVariantsBulkInput
import com.graphql.client.shopify.generated.inputs.VariantOptionValueInput
import com.graphql.client.shopify.generated.inputs.WeightInput
import org.joda.money.CurrencyUnit
import com.graphql.client.shopify.generated.createproduct.Product as CreateProductGraphQLProduct

internal object TestBrandOrderMatches {
    fun getAllOrderMatches(session: ReadSession): List<DbFaireBrandOrderMatch> {
        return session.withoutIndexChecking {
            session.createYawnCriteria(DbFaireBrandOrderMatchTable).list()
        }
    }

    fun getSingleOrderMatch(session: ReadSession): DbFaireBrandOrderMatch {
        return session.withoutIndexChecking {
            session.createYawnCriteria(DbFaireBrandOrderMatchTable).uniqueResult()!!
        }
    }
}

internal fun buildShopifyImages(productId: Long, numImages: Int): List<ShopifyImage> {
    return (1..numImages).map { idx ->
        ShopifyImage(
            id = idx.toLong(),
            productId = productId,
            src = "http://www.example.com/$idx",
        )
    }
}

internal fun buildShopifyProductVariantsForOptions(
    productId: Long,
    options: List<Pair<String, List<String>>>,
): List<ShopifyProductVariant> {
    require(options.isNotEmpty()) { "Must have at least one option" }
    require(options.size <= 3) { "Cannot have more than 3 options" }
    require(options.all { it.second.isNotEmpty() }) { "All options must have at least one value" }

    val option1Values = options[0].second
    val option2Values = options.getOrNull(1)?.second ?: listOf<String?>(null)
    val option3Values = options.getOrNull(2)?.second ?: listOf<String?>(null)
    var variantIndex = 0L

    return option1Values.flatMap { option1Value ->
        option2Values.flatMap { option2Value ->
            option3Values.map { option3Value ->
                TestShopifyProducts.buildValidShopifyProductVariant(
                    productId = productId,
                    index = variantIndex++,
                    option1Value = option1Value,
                    option2Value = option2Value,
                    option3Value = option3Value,
                )
            }
        }
    }
}

internal fun ShopifyProduct.replaceVariantPresentmentPrices(presentmentPrices: List<PresentmentPrice>): ShopifyProduct {
    return this.copy(
        variants = this.variants.map { variant ->
            variant.copy(
                presentmentPrices = presentmentPrices,
            )
        },
    )
}

internal fun ShopifyProduct.addVariants(newVariants: List<ShopifyProductVariant>): ShopifyProduct {
    val option1 = options.first()
    val option2 = options.getOrNull(index = 1)
    val option3 = options.getOrNull(index = 2)

    return copy(
        variants = variants + newVariants,
        options = listOfNotNull(
            option1.copy(values = option1.values + newVariants.mapNotNull { it.option1 }),
            option2?.copy(values = option2.values + newVariants.mapNotNull { it.option2 }),
            option3?.copy(values = option3.values + newVariants.mapNotNull { it.option3 }),
        ),
    )
}

internal fun ShopifyProduct.removeVariants(variantIds: Collection<Long>): ShopifyProduct {
    var newState = this

    for (variantId in variantIds) {
        newState = newState.removeVariant(variantId)
    }

    return newState
}

internal fun ShopifyProduct.removeVariant(variantId: Long): ShopifyProduct {
    require(variants.size > 1) { "cannot remove the last variant" }
    val (variantToDeleteWrapped, remainingVariants) = variants.partition { it.id == variantId }
    val variantToDelete = variantToDeleteWrapped.singleOrNull() ?: return this

    val option1 = options.first()
    val option2 = options.getOrNull(index = 1)
    val option3 = options.getOrNull(index = 2)

    return this.copy(
        variants = remainingVariants,
        options = listOfNotNull(
            option1.removeValue(variantToDelete.option1),
            option2?.removeValue(variantToDelete.option2),
            option3?.removeValue(variantToDelete.option3),
        ),
    )
}

internal fun ShopifyProductOption.removeValue(value: String?): ShopifyProductOption {
    require(values.size > 1) { "cannot remove the last value" }
    return copy(
        values = values.filterNot { it == value },
    )
}

object TestShopifyProducts {
    fun buildShopifyImages(productId: Long): List<ShopifyImage> {
        return listOf(
            ShopifyImage(
                id = productId,
                productId = productId,
                src = "http://www.example.com/${SecureRandomString.random(6)}",
            ),
        )
    }

    /***
     * Specific option values: specify the option values that are created for the options
     */
    fun buildValidShopifyProduct(
        productId: Long,
        numberOfVariants: Long = 1,
        tags: String? = null,
        status: ShopifyProduct.Status = ShopifyProduct.Status.active,
        specificOptionValues: List<String> = listOf(),
    ): ShopifyProduct {
        require(specificOptionValues.isEmpty() || (numberOfVariants == specificOptionValues.size.toLong())) {
            "Number of variants $numberOfVariants does not match number of specificOptionValues $specificOptionValues"
        }

        val optionValues = mutableListOf<String>()
        val variants = mutableListOf<ShopifyProductVariant>()
        for (i in 1..numberOfVariants) {
            val optionValue = if (specificOptionValues.isNotEmpty()) specificOptionValues[(i - 1).toInt()] else "Color $productId - $i"
            optionValues.add(optionValue)
            variants.add(
                buildValidShopifyProductVariant(
                    productId = productId,
                    index = i,
                    option1Value = optionValue,
                ),
            )
        }

        return ShopifyProduct(
            id = productId,
            title = "Product Title $productId",
            bodyHtml = "Description",
            status = status,
            images = buildShopifyImages(productId),
            variants = variants,
            options = listOf(
                ShopifyProductOption(
                    id = 1,
                    position = 1,
                    name = "Color",
                    values = optionValues,
                ),
            ),
            tags = tags,
        )
    }

    fun buildValidShopifyProductWithOptions(
        productId: Long,
        tags: String? = null,
        options: List<Pair<String, List<String>>>,
    ): ShopifyProduct {
        return buildValidShopifyProduct(productId = productId, numberOfVariants = 0, tags = tags)
            .copy(
                options = options.map { ShopifyProductOption(name = it.first, values = it.second) },
                variants = buildShopifyProductVariantsForOptions(productId, options),
            )
    }

    fun buildValidShopifyProductVariant(
        productId: Long,
        index: Long,
        option1Value: String,
        option2Value: String? = null,
        option3Value: String? = null,
        sku: String? = "sku-$productId.$index",
    ): ShopifyProductVariant {
        return ShopifyProductVariant(
            // 1000 is a random number to avoid collision between variant ids from different products
            title = "Product Variant Title $productId - $index",
            id = productId * 1000 + index,
            productId = productId,
            sku = sku,
            option1 = option1Value,
            option2 = option2Value,
            option3 = option3Value,
            price = "100",
            presentmentPrices = listOf(
                PresentmentPrice(
                    price = PresentmentPrice.Price(
                        currencyCode = CurrencyUnit.USD.toString(),
                        amount = "10",
                    ),
                ),
            ),
            weight = 1.0,
            weightUnit = "lb",
            inventoryItemId = productId * 1000 + index,
        )
    }

    fun makeBrandCatalogImport(
        productCreationLifecycleState: ProductCreationLifecycleState,
        productSelectionType: ProductSelectionType,
        productTags: List<String> = listOf(),
        productIds: List<String> = listOf(),
        productVariantIds: List<String> = listOf(),
        defaultTaxonomyTypeToken: String? = null,
    ): BrandCatalogImport = BrandCatalogImport(
        user_token = "u_haha",
        productSelectionType = productSelectionType,
        productCreationLifecycleState = productCreationLifecycleState,
        product_tags = productTags,
        productIds = productIds,
        productVariantIds = productVariantIds,
        retail_price_conversion_setting = PriceConversionSetting(percentage = 420),
        wholesale_price_conversion_setting = PriceConversionSetting(percentage = 80),
        default_taxonomy_type_token = defaultTaxonomyTypeToken,
        default_case_size = 2,
    )

    fun buildShopifyCreateProductWithConditions(
        id: Long,
        tags: String = "",
        productDescriptionMissing: Boolean = false,
        pricesHaveNonPositiveValues: Boolean = false,
    ): CreateProduct {
        return CreateProduct(
            variables = CreateProduct.Variables(
                product = ProductSetInput(
                    tags = tags.split(",").ifEmpty { null },
                    title = "Product Title $id",
                    descriptionHtml = if (productDescriptionMissing) null else "Description",
                    status = ProductStatus.ACTIVE,
                    variants = listOf(
                        ProductVariantSetInput(
                            optionValues = listOf(
                                VariantOptionValueInput(
                                    name = "Variant Title $id",
                                    optionName = "Title",
                                ),
                            ),
                            price = if (pricesHaveNonPositiveValues) "-1000" else "10.0",
                        ),
                    ),
                    productOptions = listOf(
                        OptionSetInput(
                            name = "Title",
                            values = listOf(OptionValueSetInput(name = "Variant Title 1")),
                        ),
                    ),
                ),
            ),
        )
    }

    fun getNewVariantForProductQuery(shopifyProduct: CreateProductGraphQLProduct): CreateProductVariant {
        return CreateProductVariant(
            variables = CreateProductVariant.Variables(
                productId = shopifyProduct.id,
                variants = listOf(
                    ProductVariantsBulkInput(
                        id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT_VARIANT, 2),
                        optionValues = listOf(
                            VariantOptionValueInput(
                                name = "Variant Title 2",
                                optionName = "Title",
                            ),
                        ),
                        price = "10.0",
                        inventoryItem = InventoryItemInput(
                            measurement = InventoryItemMeasurementInput(
                                weight = WeightInput(WeightUnit.GRAMS, 100.0),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    fun buildShopifyProductWithConditions(
        id: Long,
        tags: String = "",
        productImageMissing: Boolean = false,
        productDescriptionMissing: Boolean = false,
        productOptionPricesMissing: Boolean = false,
        pricesHaveNonPositiveValues: Boolean = false,
        pricesMismatchBrandCurrency: Boolean = false,
        brandCurrency: CurrencyUnit = CurrencyUnit.USD,
        variantUpdatedAt: String = "2016-01-01T00:00:00Z",
    ): ShopifyProduct {
        return ShopifyProduct(
            id = id,
            title = "Product Title $id",
            bodyHtml = if (productDescriptionMissing) null else "Description",
            status = ShopifyProduct.Status.active,
            images = if (productImageMissing) {
                listOf()
            } else {
                buildShopifyImages(id)
            },
            variants = listOf(
                ShopifyProductVariant(
                    id = id,
                    productId = id,
                    option1 = "Variant Title $id",
                    inventoryItemId = id,
                    weight = 420.0,
                    weightUnit = "g",
                    updatedAt = variantUpdatedAt,
                    presentmentPrices = if (productOptionPricesMissing) {
                        listOf()
                    } else {
                        listOf(
                            PresentmentPrice(
                                price = PresentmentPrice.Price(
                                    currencyCode = if (pricesMismatchBrandCurrency) "AUD" else brandCurrency.toString(),
                                    amount = if (pricesHaveNonPositiveValues) "-1000" else "10",
                                ),
                            ),
                        )
                    },
                ),
            ),
            options = listOf(
                ShopifyProductOption(
                    id = 1,
                    position = 1,
                    name = "Title",
                    values = listOf("Variant Title $id"),
                ),
            ),
            tags = tags,
        )
    }

    fun buildShopifyProductWithNumOptions(
        productId: Long,
        numberOfOptions: Int = MAX_SUPPORTED_PRODUCT_VARIANTS,
    ): ShopifyProduct {
        val optionValues = List(numberOfOptions) { "Color $productId - $it" }

        // We only need one variant, even if the number of product options and variants do not match
        val variants = listOf(buildValidShopifyProductVariant(productId, index = 1, option1Value = optionValues.first()))

        return ShopifyProduct(
            id = productId,
            title = "Product Title $productId",
            bodyHtml = "Description",
            status = ShopifyProduct.Status.active,
            images = buildShopifyImages(productId),
            variants = variants,
            options = optionValues.mapIndexed { index, optionValue ->
                ShopifyProductOption(
                    id = index.toLong(),
                    position = index.toLong(),
                    name = "Color",
                    values = listOf(optionValue),
                )
            },
        )
    }
}
