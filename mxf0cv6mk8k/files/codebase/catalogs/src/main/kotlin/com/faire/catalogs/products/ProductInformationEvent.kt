package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.proto.data.ProductInformation

/**
 * Event Class for replicating Product Information
 */
@EventStreamName("product-informations")
data class ProductInformationEvent(
    override val version: Long,
    val fieldName: ProductInformation.FieldName,
    val fieldContent: String,
    val productToken: Token<PRODUCT>,
    val localizedData: List<LocalizedData> = listOf(),
    val brandToken: Token<BRAND>,
    val fieldContentLocalizableStringId: LocalizableStringIdentifier? = null,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id

    /**
     * Localized data for [ProductInformationEvent].
     */
    data class LocalizedData(
        val localeKey: LocaleKey,
        val fieldContentTranslation: Translation,
    )
}
