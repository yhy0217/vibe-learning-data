package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.product.ProductPriceCountryGroup
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

/**
 * Represents an update to the product customizations entity.
 */
@EventStreamName("product-customizations")
data class ProductCustomizationEvent(
    override val token: Token<PRODUCT_CUSTOMIZATION>,
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val type: CustomizationType,
    val required: Boolean,
    val minOrderQuantity: InventoryQuantity.Quantity,
    val instructions: String,
    val retailerInputMaxChars: Long,
    val active: Boolean,
    val localizedData: List<LocalizedData>,
    val additionalChargeAmount: List<AdditionalChargeAmount>,
    val instructionsLocalizableStringId: LocalizableStringIdentifier? = null,
    val fieldName: String? = null,
    val fieldNameLocalizableStringId: LocalizableStringIdentifier? = null,
    val acceptedFileTypes: List<String>? = null,
    val allowedValues: List<AllowedValue>? = null,
    val orderIndex: Int? = null,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT_CUSTOMIZATION>, CatalogsEvent {
    override fun shardingKey(): String = token.id

    data class LocalizedData(
        val localeKey: LocaleKey,
        val instructionsTranslation: Translation,
        val fieldNameTranslation: Translation? = null,
    )

    data class AllowedValue(
        val token: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>,
        val value: String,
        val orderIndex: Int,
        val active: Boolean,
        val valueLocalizableStringId: LocalizableStringIdentifier? = null,
        val localizedData: List<AllowedValueLocalizedData> = listOf(),
    )

    data class AllowedValueLocalizedData(
        val localeKey: LocaleKey,
        val valueTranslation: Translation,
    )

    data class AdditionalChargeAmount(
        val country: Country?,
        val countryGroup: ProductPriceCountryGroup?,
        val chargeAmount: FaireMoney,
        val deleted: Boolean,
    )
}
