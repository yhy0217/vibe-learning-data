@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.toKebabCaseIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.localization.LocaleKey
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Turns a Google store type such as `gift_shop` into the localized name used inside a sentence, such as "gift shop",
 * or null when it isn't an active store type.
 */
@Singleton
internal class StoresLikeYoursStoreTypeLabelResolver @Inject constructor(
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
) {
    fun resolve(googleStoreType: String, localeKey: LocaleKey): String? {
        return googleStoreTypeSlugResolver
            .findLocalizedDisplayName(googleStoreType.toKebabCaseIdentifier(), localeKey)
            ?.lowercaseWhenNotGerman(localeKey)
    }
}
