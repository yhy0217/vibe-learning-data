package com.faire.brand.about

import com.faire.brand.seams.BrandPageBrandDescriptionFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.data.UserTranslatedString
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandDescriptionProducerTest {
    private val brandToken: Token<BRAND> = Token.generate()
    private val description = UserTranslatedString(translated = "A description")

    @Test
    fun `delegates to the fetcher with the brand token and current locale`() {
        val fetcher = StubBrandPageBrandDescriptionFetcher(description)
        val producer = BrandDescriptionProducer(
            brandDescriptionFetcher = fetcher,
            localeKeyProvider = FakeLocaleKeyProvider(LocaleKey.FRENCH),
        )

        val result = producer.produce(brandToken)

        assertThat(result).isEqualTo(description)
        with(fetcher) {
            assertThat(receivedBrandToken).isEqualTo(brandToken)
            assertThat(receivedLocaleKey).isEqualTo(LocaleKey.FRENCH)
        }
    }

    @Test
    fun `returns null when the fetcher returns null`() {
        val producer = BrandDescriptionProducer(
            brandDescriptionFetcher = StubBrandPageBrandDescriptionFetcher(description = null),
            localeKeyProvider = FakeLocaleKeyProvider(LocaleKey.ENGLISH),
        )

        assertThat(producer.produce(brandToken)).isNull()
    }
}

private class StubBrandPageBrandDescriptionFetcher(
    private val description: UserTranslatedString?,
) : BrandPageBrandDescriptionFetcher {
    var receivedBrandToken: Token<BRAND>? = null
    var receivedLocaleKey: LocaleKey? = null

    override fun getUserTranslatedDescription(brandToken: Token<BRAND>, localeKey: LocaleKey): UserTranslatedString? {
        receivedBrandToken = brandToken
        receivedLocaleKey = localeKey
        return description
    }
}

private class FakeLocaleKeyProvider(private val localeKey: LocaleKey) : ActionScoped<LocaleKey> {
    override fun get(): LocaleKey = localeKey
}
