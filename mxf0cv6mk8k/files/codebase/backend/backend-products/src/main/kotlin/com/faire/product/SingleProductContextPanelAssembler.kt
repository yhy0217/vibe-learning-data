// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.MESSENGER_CONTEXT_PANEL)

package com.faire.product

import com.faire.address.Country
import com.faire.common.mapNotNullToSet
import com.faire.core.context_panel.SingleProductSection
import com.faire.core.context_panel.SingleProductSection.ProductDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isDefaultOption
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product.BackendProductImageSelector.selectProductImage
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import com.faire.taxonomy.TaxonomyCoreSettings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SINGLE_UNIQUE_PRICE_COUNT = 1

@Singleton
internal class SingleProductContextPanelAssembler @Inject constructor(
    private val moneyFormatter: MoneyFormatter,
    private val measurementFormatter: MeasurementFormatter,
    private val productOptionPriceProvider: BackendProductOptionPriceProvider,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) {
    fun assemble(
        product: Product,
        prePacks: List<ProductCollection>,
        defaultOptionAvailableQuantity: InventoryQuantity?,
        retailerCountry: Country?,
        productPageUrl: String,
    ): SingleProductSection {
        val optionSpecificData = if (product.options.singleOrNull()?.isDefaultOption() == true) {
            getDataForProductWithoutOptions(
                product = product,
                availableQuantity = defaultOptionAvailableQuantity,
                retailerCountry = retailerCountry,
            )
        } else {
            getDataForProductWithOptions(product, prePacks, retailerCountry)
        }

        return optionSpecificData.copy(
            token = product.token,
            title = product.name,
            description = product.description,
            imageUrl = selectProductImage(product)?.url,
            productPageUrl = productPageUrl,
        )
    }

    private fun getDataForProductWithoutOptions(
        product: Product,
        availableQuantity: InventoryQuantity?,
        retailerCountry: Country?,
    ): SingleProductSection {
        val productOption = product.options.single()

        val prices = productOptionPriceProvider.get(productOption, retailerCountry)
        val retailPrice = prices?.retailPrice?.let { moneyFormatter.format(it) }
        val retailPriceWithLabel = formatRetailPriceWithLabel(retailPrice)
        val wholesalePrice = prices?.wholesalePrice?.let { moneyFormatter.format(it) }

        val sku = productOption.brandCode
        val gtin = productOption.gtin

        return SingleProductSection(
            retailPrice = retailPriceWithLabel,
            wholesalePrice = wholesalePrice,
            subsections = listOfNotNull(maybeGetIngredientsSubsection(product)),
            details = listOfNotNull(
                maybeGetMadeInProductDetails(product),
                maybeGetWeightProductDetails(productOption),
                sku?.let { ProductDetails(stringTranslator.get("context_panel.single_product.product_details.sku"), sku) },
                gtin?.let { gtin ->
                    ProductDetails(stringTranslator.get("context_panel.single_product.product_details.gtin"), gtin)
                },
            ),
            inventoryStatusText = getInventoryText(availableQuantity),
        )
    }

    private fun maybeGetIngredientsSubsection(product: Product): SingleProductSection.Subsection? {
        val ingredientsAttributeToken = settings.get(TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN)

        val productAttributeValue = product.attributeValues.firstOrNull { productAttributeValue ->
            productAttributeValue.attribute?.token == ingredientsAttributeToken.id
        }
        val ingredientsAttributeName = productAttributeValue?.attribute?.name
        val ingredientsValue = productAttributeValue?.values?.singleOrNull()?.strValue

        return if (ingredientsAttributeName != null && ingredientsValue != null) {
            SingleProductSection.Subsection(
                title = ingredientsAttributeName,
                content = ingredientsValue,
            )
        } else {
            return null
        }
    }

    private fun getInventoryText(availableQuantity: InventoryQuantity?): String? {
        val availableUnits = availableQuantity?.getQuantityOrNull()
        return if (availableUnits != null) {
            "$availableUnits available"
        } else {
            null
        }
    }

    private fun getDataForProductWithOptions(
        product: Product,
        prePacks: List<ProductCollection>,
        retailerCountry: Country?,
    ): SingleProductSection {
        val productOptions = product.options
        val prices = product.options.mapNotNullToSet { productOptionPriceProvider.get(it, retailerCountry) }
        val retailPrices = prices.mapNotNullToSet { it.retailPrice }
        val wholesalePrices = prices.mapNotNullToSet { it.wholesalePrice }

        val retailPriceText = getFormattedPriceText(retailPrices)
        val retailPriceWithLabel = formatRetailPriceWithLabel(retailPriceText)
        val wholesalePriceText = getFormattedPriceText(wholesalePrices)

        val skus = productOptions.mapNotNullToSet { it.brandCode }
        val skuText = when {
            skus.isEmpty() -> null
            skus.size == 1 -> skus.single()
            else -> stringTranslator.get("context_panel.single_product.product_details.multiple")
        }

        return SingleProductSection(
            retailPrice = retailPriceWithLabel,
            wholesalePrice = wholesalePriceText,
            subsections = getSubsectionsForProductWithOptions(productOptions, prePacks),
            details = listOfNotNull(
                maybeGetMadeInProductDetails(product),
                skuText?.let {
                    ProductDetails(stringTranslator.get("context_panel.single_product.product_details.sku"), skuText)
                },
            ),
        )
    }

    private fun getSubsectionsForProductWithOptions(
        productOptions: List<ProductOption>,
        prePacks: List<ProductCollection>,
    ): List<SingleProductSection.Subsection> {
        val prePackSection = if (prePacks.isNotEmpty()) {
            SingleProductSection.Subsection(
                title = stringTranslator.get("context_panel.single_product.subsection.prepacks"),
                content = prePacks.joinToString { it.description!! },
            )
        } else {
            null
        }
        val variantSections = productOptions.generateVariationMap().entries.map { entry ->
            SingleProductSection.Subsection(
                title = entry.name,
                content = entry.entryValues.joinToString { it.value_!! },
            )
        }
        return listOfNotNull(prePackSection) + variantSections
    }

    private fun formatRetailPriceWithLabel(retailPrice: String?): String? =
        retailPrice?.let { stringTranslator.get("context_panel.single_product.wholesale_price", it) }

    private fun getFormattedPriceText(uniquePrices: Set<FaireMoney>): String? = when {
        uniquePrices.isEmpty() -> null
        uniquePrices.size == SINGLE_UNIQUE_PRICE_COUNT -> moneyFormatter.format(uniquePrices.single())
        else -> {
            val minPrice = moneyFormatter.format(uniquePrices.minBy { it.amountCents!! })
            val maxPrice = moneyFormatter.format(uniquePrices.maxBy { it.amountCents!! })
            stringTranslator.get("context_panel.single_product.product_details.price_range", minPrice, maxPrice)
        }
    }

    private fun maybeGetMadeInProductDetails(product: Product): ProductDetails? {
        return Country.from(product.madeInCountry)?.let { madeIn ->
            ProductDetails(
                name = stringTranslator.get("context_panel.single_product.product_details.made_in"),
                value_ = stringTranslator.get(madeIn.localizationKey),
            )
        }
    }

    private fun maybeGetWeightProductDetails(productOption: ProductOption): ProductDetails? {
        val weight = productOption.measurements?.weight
        val massUnit = productOption.measurements?.massUnit
        return if (weight != null && massUnit != null) {
            ProductDetails(
                name = stringTranslator.get("context_panel.single_product.product_details.weight"),
                value_ = measurementFormatter.formatWeightValue(weight, massUnit),
            )
        } else {
            null
        }
    }
}
