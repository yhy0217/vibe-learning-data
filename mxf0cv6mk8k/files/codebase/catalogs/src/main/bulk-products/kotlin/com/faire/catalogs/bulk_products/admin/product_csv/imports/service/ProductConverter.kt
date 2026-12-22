package com.faire.catalogs.bulk_products.admin.product_csv.imports.service

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ConvertResult.Failure
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ConvertResult.Success
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Slug
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.money.moneyOf
import com.faire.core.protos.findPrice
import com.faire.core.protos.getPriceGeoConstraint
import com.faire.core.protos.isDefaultOption
import com.faire.csv.rows.IRow
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ApparelAttributeSlugs.CARE_INSTRUCTIONS
import com.faire.product.ApparelAttributeSlugs.SEASON
import com.faire.product.ProductVariationHelper
import com.faire.product.generateVariationMap
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD

private val editableAttributeSlugs = listOf(
    CARE_INSTRUCTIONS.id,
    SEASON.id,
)

@Singleton
internal class ProductConverter @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productVariationHelper: ProductVariationHelper,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val productOptionSorter: ProductOptionSorter,
) {
    fun convert(
        group: ProductRowGroup,
        brandToken: Token<BRAND>,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
    ): ConvertResult {
        val productData = getProductData(group)
        val optionsData = getOptionsData(group)

        val productToken = productData.token
        return if (productToken != null) {
            val oldProduct = getProduct(productToken) ?: return Failure(Errors.notFoundError(group.productRow))
            if (oldProduct.brandToken != brandToken.id) {
                return Failure(Errors.notFoundError(group.productRow))
            }
            if (oldProduct.lifecycleState == Product.LifecycleState.SOFT_DELETED) {
                throw notFound(productToken)
            }

            baseProductForUpdate(
                productRow = group.productRow,
                brandToken = brandToken,
                productData = productData,
                optionsData = optionsData,
                oldProduct = oldProduct,
                apparelAttributeValues = apparelAttributeValues,
            )
                .map { baseProduct ->
                    baseProduct.mergeAttributeValuesWithCurrentProduct(oldProduct)
                        .mergeUSDPricingWithCurrentProduct(oldProduct)
                }
                .map { baseProduct ->
                    val variationMap = generateVariationMapFromOptions(baseProduct, oldProduct.variationMap)
                    baseProduct.copy(variationMap = variationMap)
                }
        } else {
            baseProductForCreate(
                productRow = group.productRow,
                brandToken = brandToken,
                productData = productData,
                optionsData = optionsData,
                apparelAttributeValues = apparelAttributeValues,
            )
                .map { productWithoutVariationMap ->
                    val variationMap = generateVariationMapFromOptions(
                        productWithoutVariationMap,
                        existingVariationMap = null,
                    )
                    productWithoutVariationMap.copy(variationMap = variationMap)
                }
        }
    }

    private fun getProduct(token: String): Product? {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByTokenOrNull(session, token.toToken())
            dbProduct?.let { wireAdapter.toWire(it) }
        }
    }

    private fun baseProductForUpdate(
        productRow: IRow,
        brandToken: Token<BRAND>,
        productData: ProductRowParseData,
        optionsData: List<ProductRowParseData>,
        oldProduct: Product,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
    ): ConvertResult {
        return if (isStandaloneProduct(oldProduct)) {
            if (optionsData.isEmpty()) {
                // Updating a standalone product.
                standaloneProduct(
                    productRow,
                    brandToken,
                    productData,
                    defaultOptionToken = oldProduct.options.single().token,
                    apparelAttributeValues = apparelAttributeValues,
                    oldProduct = oldProduct,
                )
            } else {
                // Adding options to a standalone product.
                variantProduct(
                    productRow,
                    brandToken,
                    productData,
                    optionsData,
                    defaultOptionToken = oldProduct.options.single().token,
                    apparelAttributeValues = apparelAttributeValues,
                    oldProduct = oldProduct,
                )
            }
        } else {
            variantProduct(
                productRow,
                brandToken,
                productData,
                optionsData,
                apparelAttributeValues = apparelAttributeValues,
                oldProduct = oldProduct,
            )
        }
    }

    private fun isStandaloneProduct(product: Product): Boolean {
        return product.options.size == 1 && product.options.single().isDefaultOption()
    }

    private fun baseProductForCreate(
        productRow: IRow,
        brandToken: Token<BRAND>,
        productData: ProductRowParseData,
        optionsData: List<ProductRowParseData>,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
    ): ConvertResult {
        return if (optionsData.isEmpty()) {
            standaloneProduct(productRow, brandToken, productData, apparelAttributeValues = apparelAttributeValues)
        } else {
            variantProduct(productRow, brandToken, productData, optionsData, apparelAttributeValues = apparelAttributeValues)
        }
    }

    private fun getProductData(group: ProductRowGroup): ProductRowParseData {
        return group.productRow.data
    }

    private fun getOptionsData(group: ProductRowGroup): List<ProductRowParseData> {
        return group.optionRows.map { it.data }
    }

    private fun standaloneProduct(
        productRow: IRow,
        brandToken: Token<BRAND>,
        data: ProductRowParseData,
        defaultOptionToken: String? = null,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
        oldProduct: Product? = null,
    ): ConvertResult {
        val productInformation = mutableListOf<ProductInformation>()
        val attributeValues = mutableListOf<ProductTaxonomyAttributeValues?>()
        if (data.fabricContent != null) {
            productInformation.add(
                ProductInformation(
                    fieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
                    fieldContent = data.fabricContent,
                ),
            )
        }
        if (data.careInstructions != null) {
            attributeValues.add(apparelAttributeValues.findAttributeAndValues(CARE_INSTRUCTIONS, data.careInstructions))
        }
        if (data.apparelSeason != null) {
            attributeValues.add(apparelAttributeValues.findAttributeAndValues(SEASON, data.apparelSeason))
        }

        val prices = listOfNotNull(
            buildRegionalPrice(
                currency = USD,
                country = ISO3166Alpha3.USA,
                hasPrice = true,
                wholesalePriceCents = data.wholesalePriceCents,
                retailPriceCents = data.retailPriceCents,
            ),
            buildRegionalPrice(
                currency = CAD,
                country = ISO3166Alpha3.CAN,
                hasPrice = data.hasCADPrices,
                wholesalePriceCents = data.canWholesalePriceCentsCad,
                retailPriceCents = data.canRetailPriceCentsCad,
            ),
            buildRegionalPrice(
                currency = GBP,
                country = ISO3166Alpha3.GBR,
                hasPrice = data.hasGBPPrices,
                wholesalePriceCents = data.gbrWholesalePriceCentsGbp,
                retailPriceCents = data.gbrRetailPriceCentsGbp,
            ),
            buildRegionalPrice(
                currency = EUR,
                countryGroup = EUROPEAN_UNION,
                hasPrice = data.hasEURPrices,
                wholesalePriceCents = data.euWholesalePriceCentsEur,
                retailPriceCents = data.euRetailPriceCentsEur,
            ),
        )

        val lifecycleState = if (data.active!!) {
            Product.LifecycleState.PUBLISHED
        } else {
            Product.LifecycleState.UNPUBLISHED
        }

        // Clear per-style MOQ if we're setting MOQ
        val clearPerStyleMOQ = (data.minOrderQuantity != null && data.minOrderQuantity != 1L)
            || (data.unitMultiplier != null && data.unitMultiplier != 0L)
        val perStyleMOQ = if (clearPerStyleMOQ) 0L else null
        val (expectedShipWindowDays, keepActivePastOrderByDate) = getPreorderFieldsKeptFromOldProduct(
            oldProduct = oldProduct,
            parsedData = data,
        )

        val testerPriceCents = data.testerPriceCents
        val testerPrice = testerPriceCents?.let { moneyOf(it, USD) }
        val testerPrices = if (testerPrice != null) {
            listOf(ProductTesterPrice(USA_GEOCONSTRAINT, testerPrice))
        } else {
            listOf()
        }

        val product = Product(
            token = data.token,
            brandToken = brandToken.id,
            name = data.name,
            description = data.description,
            preorderable = data.preorderable,
            expectedShipDate = data.expectedShipDate?.millis,
            orderByDate = data.orderByDate?.millis,
            lifecycleState = lifecycleState,
            backorderedUntilDate = data.backorderedUntil?.millis,
            unitMultiplier = data.unitMultiplier,
            minOrderQuantity = data.minOrderQuantity,
            perStyleMinOrderQuantity = perStyleMOQ,
            makerRelativePosition = data.makerRelativePosition,
            testerPriceCents = testerPriceCents,
            testerPrice = testerPrice,
            testerPrices = testerPrices,
            options = listOf(
                ProductOption(
                    token = defaultOptionToken,
                    brandCode = data.brandCode,
                    tariffCode = data.tariffCode,
                    wholesalePriceCents = data.wholesalePriceCents,
                    retailPriceCents = data.retailPriceCents,
                    prices = prices,
                    lifecycleState = lifecycleState,
                    state = if (data.backorderedUntil != null) Product.State.SALES_PAUSED else null,
                    backorderedUntilDate = data.backorderedUntil?.millis,
                    measurements = measurements(productData = data),
                    hasTesters = data.hasTesters == true,
                    availableUnits = data.availableUnits,
                ),
            ),
            images = productImagesList(data.images.filterNotNull()),
            productInformation = productInformation,
            attributeValues = attributeValues.filterNotNull(),
            madeInCountry = data.madeInCountry,
            allowSalesWhenOutOfStock = data.allowSalesWhenOutOfStock,
            expectedShipWindowDays = expectedShipWindowDays,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
        )

        return Success(product).flatMap { product ->
            if (data.productType != null) {
                buildTaxonomyType(productRow, product, data.productType)
            } else {
                Success(product)
            }
        }
    }

    private fun measurements(
        productData: ProductRowParseData,
        optionData: ProductRowParseData? = null,
    ): Measurements {
        val length = productData.length ?: optionData?.length
        val width = productData.width ?: optionData?.width
        val height = productData.height ?: optionData?.height
        val weight = productData.weight ?: optionData?.weight
        val massUnit = if (weight != null) MassUnit.POUNDS else null
        val distanceUnit = if (width != null || height != null || weight != null) DistanceUnit.INCHES else null
        return Measurements(
            length = length,
            width = width,
            height = height,
            weight = weight,
            massUnit = massUnit,
            distanceUnit = distanceUnit,
        )
    }

    private fun variantProduct(
        productRow: IRow,
        brandToken: Token<BRAND>,
        productData: ProductRowParseData,
        optionsData: List<ProductRowParseData>,
        defaultOptionToken: String? = null,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
        oldProduct: Product? = null,
    ): ConvertResult {
        val productInformation = mutableListOf<ProductInformation>()
        val attributeValues = mutableListOf<ProductTaxonomyAttributeValues?>()
        if (productData.fabricContent != null) {
            productInformation.add(
                ProductInformation(
                    fieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
                    fieldContent = productData.fabricContent,
                ),
            )
        }
        if (productData.careInstructions != null) {
            attributeValues.add(
                apparelAttributeValues.findAttributeAndValues(CARE_INSTRUCTIONS, productData.careInstructions),
            )
        }
        if (productData.apparelSeason != null) {
            attributeValues.add(apparelAttributeValues.findAttributeAndValues(SEASON, productData.apparelSeason))
        }

        val lifecycleState = if (productData.active!!) {
            Product.LifecycleState.PUBLISHED
        } else {
            Product.LifecycleState.UNPUBLISHED
        }

        // Clear per-style MOQ if we're setting MOQ
        val clearPerStyleMOQ = (productData.minOrderQuantity != null && productData.minOrderQuantity != 0L) ||
            (productData.unitMultiplier != null && productData.unitMultiplier != 1L)
        val perStyleMOQ = if (clearPerStyleMOQ) 0L else null
        val (expectedShipWindowDays, keepActivePastOrderByDate) = getPreorderFieldsKeptFromOldProduct(
            oldProduct = oldProduct,
            parsedData = productData,
        )

        val testerPriceCents = productData.testerPriceCents
        val testerPrice = testerPriceCents?.let { moneyOf(it, USD) }
        val testerPrices = if (testerPrice != null) {
            listOf(ProductTesterPrice(USA_GEOCONSTRAINT, testerPrice))
        } else {
            listOf()
        }

        val product = Product(
            brandToken = brandToken.id,
            token = productData.token,
            name = productData.name,
            description = productData.description,
            preorderable = productData.preorderable,
            expectedShipDate = productData.expectedShipDate?.millis,
            orderByDate = productData.orderByDate?.millis,
            lifecycleState = lifecycleState,
            backorderedUntilDate = productData.backorderedUntil?.millis,
            unitMultiplier = productData.unitMultiplier,
            minOrderQuantity = productData.minOrderQuantity,
            perStyleMinOrderQuantity = perStyleMOQ,
            makerRelativePosition = productData.makerRelativePosition,
            testerPriceCents = testerPriceCents,
            testerPrice = testerPrice,
            testerPrices = testerPrices,
            options = variantProductOptions(
                productData = productData,
                optionsData = optionsData,
                defaultOptionToken = defaultOptionToken,
            ),
            images = productImagesList(productData.images.filterNotNull()),
            productInformation = productInformation,
            attributeValues = attributeValues.filterNotNull(),
            madeInCountry = productData.madeInCountry,
            allowSalesWhenOutOfStock = productData.allowSalesWhenOutOfStock,
            expectedShipWindowDays = expectedShipWindowDays,
            keepActivePastOrderByDate = keepActivePastOrderByDate,
        )

        return Success(product).flatMap { product ->
            if (productData.productType != null) {
                buildTaxonomyType(productRow, product, productData.productType)
            } else {
                Success(product)
            }
        }
    }

    private fun variantProductOptions(
        productData: ProductRowParseData,
        optionsData: List<ProductRowParseData>,
        defaultOptionToken: String?,
    ): List<ProductOption> {
        val createdOrUpdatedOptions = optionsData.map { productOption(productData = productData, optionData = it) }

        val deletedDefaultOption = defaultOptionToken?.let { token ->
            ProductOption(
                token = token,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
            )
        }
        return createdOrUpdatedOptions + listOfNotNull(deletedDefaultOption)
    }

    private fun productOption(productData: ProductRowParseData, optionData: ProductRowParseData): ProductOption {
        val active = optionData.active
        val lifecycleState = if (active == true) {
            Product.LifecycleState.PUBLISHED
        } else {
            Product.LifecycleState.UNPUBLISHED
        }
        val wholesalePriceCents = optionData.wholesalePriceCents ?: productData.wholesalePriceCents
        val retailPriceCents = optionData.retailPriceCents ?: productData.retailPriceCents
        val option1Name = optionData.option1Name ?: productData.option1Name
        val option1Value = optionData.option1Value
        val option2Name = optionData.option2Name ?: productData.option2Name
        val option2Value = optionData.option2Value
        val option3Name = optionData.option3Name ?: productData.option3Name
        val option3Value = optionData.option3Value
        val brandCode = optionData.brandCode ?: productData.brandCode
        val tariffCode = optionData.tariffCode ?: productData.tariffCode
        val measurements = measurements(productData = productData, optionData = optionData)
        val backorderedUntil = optionData.backorderedUntil ?: productData.backorderedUntil
        val hasTesters = optionData.hasTesters ?: productData.hasTesters
        val testerPriceCents = optionData.testerPriceCents ?: productData.testerPriceCents
        val canWholesalePriceCentsCad = optionData.canWholesalePriceCentsCad ?: productData.canWholesalePriceCentsCad
        val canRetailPriceCentsCad = optionData.canRetailPriceCentsCad ?: productData.canRetailPriceCentsCad
        val availableUnits = optionData.availableUnits ?: productData.availableUnits
        val hasCadPrices = optionData.hasCADPrices ?: productData.hasCADPrices

        val hasGbpPrices = optionData.hasGBPPrices ?: productData.hasGBPPrices
        val gbrWholesalePriceCentsGbp = optionData.gbrWholesalePriceCentsGbp ?: productData.gbrWholesalePriceCentsGbp
        val gbrRetailPriceCentsGbp = optionData.gbrRetailPriceCentsGbp ?: productData.gbrRetailPriceCentsGbp

        val hasEurPrices = optionData.hasEURPrices ?: productData.hasEURPrices
        val euWholesalePriceCentsEur = optionData.euWholesalePriceCentsEur ?: productData.euWholesalePriceCentsEur
        val euRetailPriceCentsEur = optionData.euRetailPriceCentsEur ?: productData.euRetailPriceCentsEur

        val variations = listOf(
            ProductVariation(option1Name, option1Value),
            ProductVariation(option2Name, option2Value),
            ProductVariation(option3Name, option3Value),
        ).filter { it.name != null && it.value_ != null }

        val prices = listOfNotNull(
            buildRegionalPrice(
                currency = USD,
                country = ISO3166Alpha3.USA,
                hasPrice = true,
                wholesalePriceCents = wholesalePriceCents,
                retailPriceCents = retailPriceCents,
            ),
            buildRegionalPrice(
                currency = CAD,
                country = ISO3166Alpha3.CAN,
                hasPrice = hasCadPrices,
                wholesalePriceCents = canWholesalePriceCentsCad,
                retailPriceCents = canRetailPriceCentsCad,
            ),
            buildRegionalPrice(
                currency = GBP,
                country = ISO3166Alpha3.GBR,
                hasPrice = hasGbpPrices,
                wholesalePriceCents = gbrWholesalePriceCentsGbp,
                retailPriceCents = gbrRetailPriceCentsGbp,
            ),
            buildRegionalPrice(
                currency = EUR,
                countryGroup = EUROPEAN_UNION,
                hasPrice = hasEurPrices,
                wholesalePriceCents = euWholesalePriceCentsEur,
                retailPriceCents = euRetailPriceCentsEur,
            ),
        )

        return ProductOption(
            token = optionData.token,
            measurements = measurements,
            lifecycleState = lifecycleState,
            state = if (backorderedUntil != null) Product.State.SALES_PAUSED else null,
            variations = variations,
            wholesalePriceCents = wholesalePriceCents,
            retailPriceCents = retailPriceCents,
            prices = prices,
            images = optionImagesList(optionData.images.filterNotNull()),
            brandCode = brandCode,
            tariffCode = tariffCode,
            backorderedUntilDate = backorderedUntil?.millis,
            hasTesters = hasTesters == true,
            testerPriceCents = testerPriceCents,
            testerPrice = testerPriceCents?.let { moneyOf(it, USD) },
            availableUnits = availableUnits,
        )
    }

    private fun buildTaxonomyType(productRow: IRow, product: Product, typeName: String): ConvertResult {
        val taxonomyType = taxonomyLoader.getFullyQualifiedTaxonomyTypeOrNull(
            taxonomyType = TaxonomyType(name = typeName),
            // CSV bulk uploader only supports English.
            localeKey = LocaleKey.ENGLISH,
        )

        return if (taxonomyType != null) {
            Success(product.copy(taxonomyType = taxonomyType))
        } else {
            Failure(Errors.invalidProductError(productRow, "Taxonomy type not found: $typeName"))
        }
    }

    private fun productImagesList(imageUrls: List<HttpUrl>): List<Image> {
        if (imageUrls.isEmpty()) return listOf()
        val heroImageUrl = imageUrls.first()
        val productImageUrls = imageUrls.drop(1)
        val heroImage = Image(type = Image.Type.HERO, url = heroImageUrl.toString(), sequence = 1)
        val productImages = productImageUrls.withIndex()
            .map { (index, imageUrl) ->
                val sequence = 2 + index
                Image(type = Image.Type.PRODUCT, url = imageUrl.toString(), sequence = sequence.toLong())
            }
        return listOf(heroImage) + productImages
    }

    private fun optionImagesList(imageUrls: List<HttpUrl>): List<Image> {
        if (imageUrls.isEmpty()) return listOf()
        val imageUrl = imageUrls.first()
        return listOf(
            Image(type = Image.Type.PRODUCT, url = imageUrl.toString()),
        )
    }

    /**
     * Special code to generate variations from options
     */
    private fun generateVariationMapFromOptions(
        product: Product,
        existingVariationMap: ProductVariationMap?,
    ): ProductVariationMap {
        require(product.variationMap == null) { "VariationMap already present!" }
        val variationMap = productOptionSorter.sortedOptionsByVariationMapOrderIfEnabled(product).generateVariationMap()
        if (existingVariationMap == null) return variationMap

        return productVariationHelper.patchProductVariationMapEntryImages(existingVariationMap, variationMap)
    }

    /**
     * The CSV sheet doesn't have fields for keepActivePastOrderByDate or expectedShipWindowDays.
     * Update operations must therefore carry these over from the existing Product, when applicable.
     */
    private fun getPreorderFieldsKeptFromOldProduct(
        oldProduct: Product?,
        parsedData: ProductRowParseData,
    ): Pair<Long?, Boolean?> {
        val isPreorderabilityUnchanged = oldProduct?.preorderable == parsedData.preorderable
        val expectedShipWindowDays = if (isPreorderabilityUnchanged) {
            oldProduct?.expectedShipWindowDays
        } else {
            null // the CSV sheet doesn't have a field to change this value - keep consistent
        }

        val keepActivePastOrderByDate = if (isPreorderabilityUnchanged) {
            oldProduct?.keepActivePastOrderByDate // the CSV sheet doesn't have a field to change this value - keep consistent
        } else {
            null
        }

        return Pair(expectedShipWindowDays, keepActivePastOrderByDate)
    }
}

/**
 * Most product attributes & values cannot be edited through this CSV uploader right now
 * However, a couple of apparel-specific attributes that were migrated from product_information
 * (namely, Season & Care Instructions) can. We do not want to override any values that are not supported in the CSV.
 */
private fun Product.mergeAttributeValuesWithCurrentProduct(product: Product): Product {
    return this.copy(
        attributeValues =
        attributeValues + product.attributeValues.filter { it.attribute!!.slug !in editableAttributeSlugs },
    )
}

private fun Product.mergeUSDPricingWithCurrentProduct(currentProduct: Product): Product {
    val updatedOptions = this.options.map { option ->
        if (option.wholesalePriceCents != null || option.retailPriceCents != null) {
            val existingOption = currentProduct.options.firstOrNull { it.token == option.token }
            val existingUSAPrice = existingOption?.findPrice(USA_PRICE_GEOCONSTRAINT)

            val wholesalePriceCents = option.wholesalePriceCents
                ?: existingUSAPrice?.wholesalePrice?.amountCents
                ?: existingOption?.wholesalePriceCents
                ?: 0L
            val retailPriceCents = option.retailPriceCents
                ?: existingUSAPrice?.retailPrice?.amountCents
                ?: existingOption?.retailPriceCents
                ?: 0L
            val wholesalePrice = moneyOf(wholesalePriceCents, USD)
            val retailPrice = moneyOf(retailPriceCents, USD)
            val usaPrice = ProductOption.Price(
                geoConstraint = USA_GEOCONSTRAINT,
                wholesalePrice = wholesalePrice,
                retailPrice = retailPrice,
            )
            // Replace USA price with the one we just created
            val prices = mutableListOf(usaPrice)
            prices.addAll(option.prices.filterNot { it.getPriceGeoConstraint() == USA_PRICE_GEOCONSTRAINT })

            option.copy(
                wholesalePriceCents = wholesalePriceCents,
                retailPriceCents = retailPriceCents,
                prices = prices,
            )
        } else {
            // If all USD price fields are null, let product manager perform the no-op
            option
        }
    }

    return this.copy(options = updatedOptions)
}

private fun buildRegionalPrice(
    currency: CurrencyUnit,
    country: ISO3166Alpha3? = null,
    countryGroup: CountryGroup? = null,
    hasPrice: Boolean?,
    wholesalePriceCents: Long?,
    retailPriceCents: Long?,
): ProductOption.Price? {
    return if (hasPrice == false) {
        ProductOption.Price(
            geoConstraint = GeoConstraint(country = country, countryGroup = countryGroup),
            wholesalePrice = null,
            retailPrice = null,
        )
    } else if (wholesalePriceCents != null && retailPriceCents != null) {
        ProductOption.Price(
            geoConstraint = GeoConstraint(country = country, countryGroup = countryGroup),
            wholesalePrice = moneyOf(wholesalePriceCents, currency),
            retailPrice = moneyOf(retailPriceCents, currency),
        )
    } else {
        null
    }
}

internal sealed interface ConvertResult {
    fun flatMap(f: (Product) -> ConvertResult): ConvertResult

    fun map(f: (Product) -> Product): ConvertResult {
        return flatMap { Success(f(it)) }
    }

    class Success(val product: Product) : ConvertResult {
        override fun flatMap(f: (Product) -> ConvertResult): ConvertResult {
            return f(product)
        }
    }

    class Failure(val error: ProductCsvError) : ConvertResult {
        override fun flatMap(f: (Product) -> ConvertResult): ConvertResult {
            return this
        }
    }
}

private fun List<ProductTaxonomyAttributeValues>.findAttributeAndValues(
    attributeSlug: Slug<TaxonomyAttribute>,
    attributeValue: String,
): ProductTaxonomyAttributeValues? {
    val matched = this.singleOrNull { attributeAndValues ->
        attributeAndValues.attribute?.slug == attributeSlug.id &&
            attributeAndValues.values.singleOrNull { it.value_.equals(attributeValue, ignoreCase = true) } != null
    } ?: return null

    return ProductTaxonomyAttributeValues(
        attribute = matched.attribute,
        // Filter down the values to the one that matches
        values = matched.values.filter { it.value_.equals(attributeValue, ignoreCase = true) },
    )
}
