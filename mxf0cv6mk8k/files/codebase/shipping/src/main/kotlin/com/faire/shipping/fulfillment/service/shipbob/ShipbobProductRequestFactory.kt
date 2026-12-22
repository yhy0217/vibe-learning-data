package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.money.MoneyUtils
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.product.ProductOptionDatabaseConstraints.DEFAULT_PRODUCT_OPTION_NAME
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentUpdateProductRequest
import com.faire.shipping.fulfillment.service.shipbob.ShipbobTesterNameResolver.TESTER_SKU_PREFIX
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.models.ShipbobCreateProductRequest
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.BOX_PACKAGING_MATERIAL_TYPE_ID
import com.faire.vendor.shipbob.models.ShipbobCreateProductVariantRequest.Companion.NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID
import com.faire.vendor.shipbob.models.ShipbobCustomsInfo
import com.faire.vendor.shipbob.models.ShipbobCustomsInfoFactory
import com.faire.vendor.shipbob.models.ShipbobProductResponse
import com.faire.vendor.shipbob.models.ShipbobUpdateProductRequest
import com.faire.vendor.shipbob.models.ShipbobUpdateProductVariantRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShipbobProductRequestFactory @Inject constructor(
    private val settings: Settings,
    private val shipbobCustomsDescriptionAiSummarizer: ShipbobCustomsDescriptionAiSummarizer,
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun buildUpdateProductRequest(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
    ): ShipbobUpdateProductRequest {
        // ShipBob's "update product" API uses the JSON Merge Patch format. So, we need to determine which fields are being updated.
        // For each product option, we include ShipBob's ID if we have it, otherwise we omit it to indicate a new variant.
        val customsDescription = shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
            brandToken = brandToken,
            productTokenId = product.productToken.id,
            productName = product.name,
            description = product.description,
        )
        val (shipbobProductId, shipbobProductOptionIds) = transactor.callReplicaReadOnly { session ->
            val vendorProductId = FulfillmentProductVendorMatchesQueries.findVendorProductIdByTokenAndVendor(
                session = session,
                productToken = product.productToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            ) ?: throw IllegalStateException("No ShipBob vendor product ID found for product ${product.productToken}")
            val vendorOptionIds = FulfillmentProductVendorMatchesQueries.findVendorIdsByProductOptionTokensAndVendor(
                session = session,
                productOptionTokens = product.options.mapToSet { it.productOptionToken },
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )

            vendorProductId to vendorOptionIds
        }

        val shouldSendBarcodes = shouldSendBarcodes(brandToken)

        return ShipbobUpdateProductRequest(
            id = shipbobProductId.toLong(),
            name = transformToShipbobName(product.name, product.unitMultiplier),
            variants = product.options.map { option ->
                val shipbobProductOptionId = shipbobProductOptionIds[option.productOptionToken]
                val shouldSetDefaultPackaging = shouldSetDefaultPackagingForUpdateVariant(shipbobProductOptionId)
                ShipbobUpdateProductVariantRequest(
                    id = shipbobProductOptionId?.toLong(),
                    name = transformToShipbobName(getVariantName(product.name, option.name, option.sku), product.unitMultiplier),
                    barcodes = ShipbobBarcodeResolver.getBarcodesForUpdate(
                        shouldSendBarcodes = shouldSendBarcodes,
                        optionFulfillmentBarcodes = option.fulfillmentBarcodes,
                    ),
                    customs = buildShipbobCustomsInfo(
                        countryCodeOfOrigin = product.madeInCountry?.iso3166alpha2?.name,
                        description = customsDescription,
                        hsTariffCode = option.tariffCode,
                        wholesalePriceCents = resolveShipbobCustomsWholesalePriceCents(
                            wholesalePriceCents = option.wholesalePriceCents,
                            unitMultiplier = product.unitMultiplier,
                        ),
                    ),
                    fulfillmentSettings = null,
                    lotInformation = null,
                    gtin = option.gtin,
                    // NOTE: We use the product option token as the SKU since it's guaranteed to be unique and non-null
                    sku = option.productOptionToken.id,
                    packagingRequirementId = getDefaultPackagingRequirementId(shouldSetDefaultPackaging),
                    packagingMaterialTypeId = getDefaultPackagingMaterialTypeId(shouldSetDefaultPackaging),
                )
            },
        )
    }

    fun buildCreateProductRequest(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
    ): ShipbobCreateProductRequest {
        val customsDescription = shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
            brandToken = brandToken,
            productTokenId = product.productToken.id,
            productName = product.name,
            description = product.description,
        )
        return ShipbobCreateProductRequest(
            name = transformToShipbobName(product.name, product.unitMultiplier),
            variants = product.options.map { option ->
                ShipbobCreateProductVariantRequest(
                    name = transformToShipbobName(getVariantName(product.name, option.name, option.sku), product.unitMultiplier),
                    barcodes = ShipbobBarcodeResolver.getBarcodes(
                        shouldSendBarcodes = shouldSendBarcodes(brandToken),
                        optionFulfillmentBarcodes = option.fulfillmentBarcodes,
                    ),
                    customs = buildShipbobCustomsInfo(
                        countryCodeOfOrigin = product.madeInCountry?.iso3166alpha2?.name,
                        description = customsDescription,
                        hsTariffCode = option.tariffCode,
                        wholesalePriceCents = resolveShipbobCustomsWholesalePriceCents(
                            wholesalePriceCents = option.wholesalePriceCents,
                            unitMultiplier = product.unitMultiplier,
                        ),
                    ),
                    fulfillmentSettings = null,
                    lotInformation = null,
                    gtin = option.gtin,
                    // NOTE: We use the product option token as the SKU since it's guaranteed to be unique and non-null
                    sku = option.productOptionToken.id,
                    packagingRequirementId = NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID,
                    packagingMaterialTypeId = BOX_PACKAGING_MATERIAL_TYPE_ID,
                )
            },
        )
    }

    fun buildCreatePrepackProductRequest(
        brandToken: Token<BRAND>,
        prepack: FulfillmentCreatePrepackProductRequest,
    ): ShipbobCreateProductRequest {
        val customsDescription = shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
            brandToken = brandToken,
            productTokenId = prepack.productToken.id,
            productName = prepack.productName,
            description = prepack.description,
        )
        val prepackName = ShipbobPrepackProductResolver.buildPrepackName(
            productToken = prepack.productToken,
            productName = prepack.productName,
            sharedVariationLabel = prepack.sharedVariationLabel,
            sharedSku = prepack.sharedSku,
            options = prepack.options,
        )
        return ShipbobCreateProductRequest(
            name = prepackName,
            variants = listOf(
                ShipbobCreateProductVariantRequest(
                    name = prepackName,
                    barcodes = listOf(),
                    customs = buildShipbobCustomsInfo(
                        countryCodeOfOrigin = prepack.madeInCountry?.iso3166alpha2?.name,
                        description = customsDescription,
                        hsTariffCode = ShipbobPrepackProductResolver.resolveHsTariffCode(prepack.options),
                        wholesalePriceCents = ShipbobPrepackProductResolver.resolveCustomsWholesalePriceCents(
                            prepack.options,
                        ),
                    ),
                    fulfillmentSettings = null,
                    lotInformation = null,
                    gtin = null,
                    sku = ShipbobPrepackProductResolver.buildPrepackSku(prepack.vendorMatchToken),
                    packagingRequirementId = NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID,
                    packagingMaterialTypeId = BOX_PACKAGING_MATERIAL_TYPE_ID,
                ),
            ),
        )
    }

    /**
     * ShipBob requires specific naming conventions:
     * - For "each picks" (unitMultiplier == 1): "Each | {name}"
     * - For "case picks" (unitMultiplier > 1): "Case of {unitMultiplier} {name}"
     */
    private fun transformToShipbobName(
        baseName: String,
        unitMultiplier: Long,
    ): String {
        return if (unitMultiplier > 1) {
            "Case of $unitMultiplier $baseName"
        } else {
            "Each | $baseName"
        }
    }

    /**
     * Builds the variant name in the format: "<Option Name> | <Product Name> | <SKU>"
     * This format allows brands to easily see the option first under a product, and search by SKU when making a WRO.
     */
    private fun getVariantName(productName: String, optionName: String, sku: String?): String {
        val meaningfulOptionName = optionName.takeIf { it.isNotBlank() && it != DEFAULT_PRODUCT_OPTION_NAME }
        val parts = listOfNotNull(
            meaningfulOptionName,
            productName,
            sku?.takeIf { it.isNotBlank() },
        )
        return parts.joinToString(" | ")
    }

    fun buildTesterProductRequest(
        brandToken: Token<BRAND>,
        product: FulfillmentCreateProductRequest,
    ): ShipbobCreateProductRequest {
        val testerOptions = product.options.filter { it.hasTesters }
        return buildTesterProductRequest(
            brandToken = brandToken,
            productTokenId = product.productToken.id,
            productName = product.name,
            description = product.description,
            countryOfOrigin = product.madeInCountry?.iso3166alpha2?.name,
            testerOptions = testerOptions.map { option ->
                TesterOptionFields(
                    name = option.name,
                    gtin = option.gtin,
                    fulfillmentBarcodes = option.fulfillmentBarcodes,
                    tariffCode = option.tariffCode,
                    wholesalePriceCents = option.wholesalePriceCents,
                    productOptionToken = option.productOptionToken,
                )
            },
        )
    }

    fun buildTesterProductRequest(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
    ): ShipbobCreateProductRequest {
        val testerOptions = product.options.filter { it.hasTesters }
        return buildTesterProductRequest(
            brandToken = brandToken,
            productTokenId = product.productToken.id,
            productName = product.name,
            description = product.description,
            countryOfOrigin = product.madeInCountry?.iso3166alpha2?.name,
            testerOptions = testerOptions.map { option ->
                TesterOptionFields(
                    name = option.name,
                    gtin = option.gtin,
                    fulfillmentBarcodes = option.fulfillmentBarcodes,
                    tariffCode = option.tariffCode,
                    wholesalePriceCents = option.wholesalePriceCents,
                    productOptionToken = option.productOptionToken,
                )
            },
        )
    }

    private fun buildTesterProductRequest(
        brandToken: Token<BRAND>,
        productTokenId: String,
        productName: String,
        description: String?,
        countryOfOrigin: String?,
        testerOptions: List<TesterOptionFields>,
    ): ShipbobCreateProductRequest {
        val customsDescription = shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
            brandToken = brandToken,
            productTokenId = productTokenId,
            productName = productName,
            description = description,
        )
        val variantNames = ShipbobTesterNameResolver.buildTesterVariantNames(
            productName = productName,
            optionNamesByToken = testerOptions.associate { it.productOptionToken to it.name },
        )
        return ShipbobCreateProductRequest(
            name = "$productName - Tester",
            variants = testerOptions.map { option ->
                ShipbobCreateProductVariantRequest(
                    name = variantNames.getValue(option.productOptionToken),
                    barcodes = ShipbobBarcodeResolver.getTesterBarcodes(
                        shouldSendBarcodes = shouldSendTesterBarcodes(brandToken),
                        optionFulfillmentBarcodes = option.fulfillmentBarcodes,
                    ),
                    customs = buildShipbobCustomsInfo(
                        countryCodeOfOrigin = countryOfOrigin,
                        description = customsDescription,
                        hsTariffCode = option.tariffCode,
                        wholesalePriceCents = option.wholesalePriceCents,
                    ),
                    fulfillmentSettings = null,
                    lotInformation = null,
                    gtin = option.gtin?.let { "$TESTER_SKU_PREFIX$it" },
                    sku = ShipbobTesterNameResolver.buildTesterSku(option.productOptionToken),
                    packagingRequirementId = NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID,
                    packagingMaterialTypeId = BOX_PACKAGING_MATERIAL_TYPE_ID,
                )
            },
        )
    }

    fun buildTesterUpdateProductRequest(
        brandToken: Token<BRAND>,
        product: FulfillmentUpdateProductRequest,
        existingTesterProduct: ShipbobProductResponse,
        testerOptions: List<FulfillmentUpdateProductOption>,
    ): ShipbobUpdateProductRequest {
        val customsDescription = shipbobCustomsDescriptionAiSummarizer.toShipbobCustomsDescription(
            brandToken = brandToken,
            productTokenId = product.productToken.id,
            productName = product.name,
            description = product.description,
        )
        val existingVariantsBySku = existingTesterProduct.variants.associateBy { it.sku }
        val countryOfOrigin = product.madeInCountry?.iso3166alpha2?.name
        val variantNames = ShipbobTesterNameResolver.buildTesterVariantNames(
            productName = product.name,
            optionNamesByToken = testerOptions.associate { it.productOptionToken to it.name },
        )
        val shouldSendTesterBarcodes = shouldSendTesterBarcodes(brandToken)

        return ShipbobUpdateProductRequest(
            id = existingTesterProduct.id,
            name = "${product.name} - Tester",
            variants = testerOptions.map { option ->
                val testerSku = ShipbobTesterNameResolver.buildTesterSku(option.productOptionToken)
                val existingVariantId = existingVariantsBySku[testerSku]?.id
                val shouldSetDefaultPackaging = shouldSetDefaultPackagingForUpdateVariant(existingVariantId?.toString())

                ShipbobUpdateProductVariantRequest(
                    id = existingVariantId,
                    name = variantNames.getValue(option.productOptionToken),
                    barcodes = ShipbobBarcodeResolver.getTesterBarcodesForUpdate(
                        shouldSendBarcodes = shouldSendTesterBarcodes,
                        optionFulfillmentBarcodes = option.fulfillmentBarcodes,
                    ),
                    customs = buildShipbobCustomsInfo(
                        countryCodeOfOrigin = countryOfOrigin,
                        description = customsDescription,
                        hsTariffCode = option.tariffCode,
                        wholesalePriceCents = option.wholesalePriceCents,
                    ),
                    fulfillmentSettings = null,
                    lotInformation = null,
                    gtin = option.gtin?.let { "$TESTER_SKU_PREFIX$it" },
                    sku = testerSku,
                    packagingRequirementId = getDefaultPackagingRequirementId(shouldSetDefaultPackaging),
                    packagingMaterialTypeId = getDefaultPackagingMaterialTypeId(shouldSetDefaultPackaging),
                )
            },
        )
    }

    /**
     * ShipBob case picks are named "Case of N …" and priced per case. Faire wholesale prices are per-each,
     * so multiply by [unitMultiplier] when syncing case-pick SKUs.
     */
    private fun resolveShipbobCustomsWholesalePriceCents(
        wholesalePriceCents: Long?,
        unitMultiplier: Long,
    ): Long? {
        if (wholesalePriceCents == null) {
            return null
        }
        return if (unitMultiplier > 1) {
            wholesalePriceCents * unitMultiplier
        } else {
            wholesalePriceCents
        }
    }

    private fun buildShipbobCustomsInfo(
        countryCodeOfOrigin: String?,
        description: String?,
        hsTariffCode: String?,
        wholesalePriceCents: Long?,
    ): ShipbobCustomsInfo = ShipbobCustomsInfoFactory.build(
        countryCodeOfOrigin = countryCodeOfOrigin,
        description = description,
        hsTariffCode = hsTariffCode,
        wholesalePriceCents = wholesalePriceCents,
        wholesalePriceCentsToWholeDollars = MoneyUtils::convertCentsToWholeDollars,
    )

    private data class TesterOptionFields(
        val name: String,
        val gtin: String?,
        val fulfillmentBarcodes: List<String>,
        val tariffCode: String?,
        val wholesalePriceCents: Long?,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )

    private fun shouldSendBarcodes(brandToken: Token<BRAND>): Boolean {
        return !settings.get(brandToken, DISABLE_SHIPBOB_BARCODE_SYNC_260410)
    }

    private fun shouldSendTesterBarcodes(brandToken: Token<BRAND>): Boolean {
        return shouldSendBarcodes(brandToken) &&
            !settings.get(brandToken, DISABLE_SHIPBOB_TESTER_BARCODE_SYNC_260817)
    }

    private fun shouldSetDefaultPackagingForUpdateVariant(shipbobProductOptionId: String?): Boolean =
        shipbobProductOptionId == null

    private fun getDefaultPackagingRequirementId(shouldSetDefaultPackaging: Boolean): Int? =
        NO_REQUIREMENTS_PACKAGING_REQUIREMENT_ID.takeIf { shouldSetDefaultPackaging }

    private fun getDefaultPackagingMaterialTypeId(shouldSetDefaultPackaging: Boolean): Int? =
        BOX_PACKAGING_MATERIAL_TYPE_ID.takeIf { shouldSetDefaultPackaging }
}
