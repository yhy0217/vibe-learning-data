package com.faire.product_detail_page.producers

import com.faire.common.Descriptions
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.UserTranslatedString
import com.faire.translations.OnDemandTranslator
import com.faire.translations.metrics.TranslationPurpose
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class OnDemandTranslatedDescriptionProducer @Inject constructor(
    private val onDemandTranslator: OnDemandTranslator,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produces(
        baseProductData: BaseProductProducer.BaseProductData,
    ): OnDemandTranslatedDescription {
        val resolved = onDemandTranslator.translate(
            translatable = baseProductData.description,
            viewerLocale = localeKeyProvider.get(),
            purpose = TranslationPurpose.PRODUCT_DETAILS_PAGE,
        )
        return OnDemandTranslatedDescription(
            resolved?.copy(
                translated = resolved.translated?.let { Descriptions.truncate(it, MAX_PRODUCT_DESCRIPTION_LENGTH) },
            ),
        )
    }

    data class OnDemandTranslatedDescription(val description: UserTranslatedString?)
}
