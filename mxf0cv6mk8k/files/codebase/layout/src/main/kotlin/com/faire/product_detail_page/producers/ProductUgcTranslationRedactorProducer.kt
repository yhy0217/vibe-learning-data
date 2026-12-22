package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.UnredactedProductPageResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.InternationalSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class ProductUgcTranslationRedactorProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produce(
        @UnredactedProductPageResponse response: ProductPageResponse,
        sessionData: SessionData,
    ): ProductPageResponse {
        val product = response.product ?: return response
        if (showOriginalStrings(sessionData)) return response

        return response.copy(
            product = product.copy(
                name = product.name?.withoutOriginal(),
                details = product.details?.let { details ->
                    details.copy(
                        description = details.description?.withoutOriginal(),
                        madeIn = details.madeIn?.withoutOriginal(),
                    )
                },
            ),
        )
    }

    private fun showOriginalStrings(sessionData: SessionData): Boolean {
        return settings.get(
            RetailerOrBrandOrSessionToken.forSessionData(sessionData),
            InternationalSetting.ENABLE_UGC_TRANSLATIONS,
        )
    }

    private fun UserTranslatedString.withoutOriginal(): UserTranslatedString {
        return copy(
            original = null,
            originalLocaleId = null,
            originalLocaleKey = null,
        )
    }
}
