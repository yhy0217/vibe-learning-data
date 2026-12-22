package com.faire.layout.replication

import com.faire.brand.upsertBrandLocalizedData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.LocalizedBrandDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LocalizedBrandDataProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var localizedBrandDataProvider: LocalizedBrandDataProvider

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `returns the description for the requested locale of every brand that has one`() {
        val frenchBrandToken = Token.generate<BRAND>()
        val otherFrenchBrandToken = Token.generate<BRAND>()
        val germanOnlyBrandToken = Token.generate<BRAND>()
        upsertDescription(frenchBrandToken, LocaleKey.FRENCH, "Première marque")
        upsertDescription(otherFrenchBrandToken, LocaleKey.FRENCH, "Deuxième marque")
        upsertDescription(germanOnlyBrandToken, LocaleKey.GERMAN, "Deutsche Marke")

        val descriptions = localizedBrandDataProvider.getLocalizedDescriptions(
            brandTokens = listOf(frenchBrandToken, otherFrenchBrandToken, germanOnlyBrandToken, Token.generate()),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(descriptions).containsOnly(
            entry(frenchBrandToken, "Première marque"),
            entry(otherFrenchBrandToken, "Deuxième marque"),
        )
    }

    @Test
    fun `falls back to the broadened locale and prefers the exact locale`() {
        val englishOnlyBrandToken = Token.generate<BRAND>()
        val britishBrandToken = Token.generate<BRAND>()
        upsertDescription(englishOnlyBrandToken, LocaleKey.ENGLISH, "English description")
        upsertDescription(britishBrandToken, LocaleKey.ENGLISH, "American description")
        upsertDescription(britishBrandToken, LocaleKey.ENGLISH_GB, "British description")

        val descriptions = localizedBrandDataProvider.getLocalizedDescriptions(
            brandTokens = listOf(englishOnlyBrandToken, britishBrandToken),
            localeKey = LocaleKey.ENGLISH_GB,
        )

        assertThat(descriptions).containsOnly(
            entry(englishOnlyBrandToken, "English description"),
            entry(britishBrandToken, "British description"),
        )
    }

    @Test
    fun `falls back to english when the requested locale has no translation`() {
        val brandToken = Token.generate<BRAND>()
        upsertDescription(brandToken, LocaleKey.ENGLISH, "English description")

        val descriptions = localizedBrandDataProvider.getLocalizedDescriptions(
            brandTokens = listOf(brandToken),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(descriptions).containsOnly(entry(brandToken, "English description"))
    }

    @Test
    fun `does not fall back to english when the requested locale has localized data without a description`() {
        val brandToken = Token.generate<BRAND>()
        upsertDescription(brandToken, LocaleKey.ENGLISH, "English description")
        upsertDescription(brandToken, LocaleKey.FRENCH, null)

        val descriptions = localizedBrandDataProvider.getLocalizedDescriptions(
            brandTokens = listOf(brandToken),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(descriptions).isEmpty()
    }

    @Test
    fun `a cached description is replaced after the brand localized data event updates it`() {
        val brandToken = Token.generate<BRAND>()
        val brandTokens = listOf(brandToken)
        assertThat(localizedBrandDataProvider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH)).isEmpty()

        upsertDescription(brandToken, LocaleKey.FRENCH, "Ancienne description")
        assertThat(localizedBrandDataProvider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Ancienne description"))

        upsertDescription(brandToken, LocaleKey.FRENCH, "Nouvelle description")
        assertThat(localizedBrandDataProvider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Nouvelle description"))
    }

    @Test
    fun `a cache miss loads the description from the primary`() {
        val brandToken = Token.generate<BRAND>()
        upsertDescription(brandToken, LocaleKey.FRENCH, "Nouvelle description")

        assertThat(primaryOnlyProvider().getLocalizedDescriptions(listOf(brandToken), LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Nouvelle description"))
    }

    @Test
    fun `invalidating a cached description reloads the committed one from the primary`() {
        val brandToken = Token.generate<BRAND>()
        val brandTokens = listOf(brandToken)
        val provider = primaryOnlyProvider()
        upsertDescription(brandToken, LocaleKey.FRENCH, "Ancienne description")
        assertThat(provider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Ancienne description"))
        upsertDescription(brandToken, LocaleKey.FRENCH, "Nouvelle description")
        assertThat(provider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Ancienne description"))

        provider.invalidate(brandToken, LocaleKey.FRENCH)

        assertThat(provider.getLocalizedDescriptions(brandTokens, LocaleKey.FRENCH))
            .containsOnly(entry(brandToken, "Nouvelle description"))
    }

    private fun primaryOnlyProvider(): LocalizedBrandDataProvider = LocalizedBrandDataProvider(
        transactor = ReplicaUnavailableTransactor(transactor),
        redisOnlyCacheProvider = FakeRedisOnlyCacheProvider(),
    )

    private fun upsertDescription(brandToken: Token<BRAND>, localeKey: LocaleKey, description: String?) {
        testSetupHelper.serviceEventFixture.upsertBrandLocalizedData(
            brandToken = brandToken,
            localeKey = localeKey,
            description = description,
        )
    }
}

private class ReplicaUnavailableTransactor(private val delegate: Transactor) : Transactor by delegate {
    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T =
        throw IllegalStateException("replica reads are unavailable")
}
