package com.faire.brand.about

import com.faire.brand.seams.BrandPageBrandDescriptionFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.UserTranslatedString
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
class BrandDescriptionProducer @Inject internal constructor(
    private val brandDescriptionFetcher: BrandPageBrandDescriptionFetcher,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : Producer {
    @Produces
    fun produce(brandToken: Token<BRAND>): UserTranslatedString? =
        brandDescriptionFetcher.getUserTranslatedDescription(brandToken, localeKeyProvider.get())
}
