package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.localization.LocaleKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursStoreTypeLabelResolverTest {
    private val slugResolver = mockk<GoogleStoreTypeSlugResolver> {
        every { findLocalizedDisplayName("gift-shop", LocaleKey.ENGLISH) } returns "Gift Shop"
        every { findLocalizedDisplayName("gift-shop", LocaleKey.GERMAN) } returns "Geschenkeladen"
        every { findLocalizedDisplayName("not-a-store-type", LocaleKey.ENGLISH) } returns null
    }
    private val resolver = StoresLikeYoursStoreTypeLabelResolver(slugResolver)

    @Test
    fun `looks the store type up by its slug and lowercases the name`() {
        assertThat(resolver.resolve("gift_shop", LocaleKey.ENGLISH)).isEqualTo("gift shop")
    }

    @Test
    fun `keeps German nouns capitalized`() {
        assertThat(resolver.resolve("gift_shop", LocaleKey.GERMAN)).isEqualTo("Geschenkeladen")
    }

    @Test
    fun `returns null for a store type that is not active`() {
        assertThat(resolver.resolve("not_a_store_type", LocaleKey.ENGLISH)).isNull()
    }
}
