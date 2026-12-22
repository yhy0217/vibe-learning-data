package com.faire.catalogs.localization.service

import com.faire.catalogs.localization.service.CatalogsDedupeTranslationResolver.TranslationProjection
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.translator.client.LocalTranslationAvailable
import com.faire.translator.client.MachineTranslationRequest
import com.faire.translator.client.NoLocalTranslationAvailable
import com.faire.translator.client.util.FieldIdentifier
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_abc"
private val CREATED_AT = DateTime.parse("2026-01-01T00:00:00Z")

@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsDedupeTranslationResolverTest {

    @BeforeEach
    fun setUp() {
        Logger.setInstances(
            env = null,
            clock = Clock(),
            gson = GsonBuilder().create(),
            externalLoggerFactories = setOf(
                TestErrorAppender.getFactory(),
                TestWarningAppender.getFactory(),
            ),
            logMetadataEnhancer = null,
        )
        TestErrorAppender.reset()
        TestWarningAppender.reset()
    }

    // region match()

    @Test
    fun `match returns NoLocal when no sibling is in the target locale`() {
        val siblings = listOf(
            projection(locale = LocaleKey.GERMAN),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.AMAZON,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(NoLocalTranslationAvailable)
    }

    @Test
    fun `match returns LocalAvailable when sibling is TRANSLATED in target locale`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.AMAZON,
                text = "fr:hello",
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.AMAZON,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("fr:hello", TranslationSource.AMAZON))
    }

    @Test
    fun `match returns NoLocal when requested source is segregated and sibling source differs`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.AMAZON,
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.FAKE,
            segregatedTranslationSources = setOf(TranslationSource.FAKE),
        )

        assertThat(result).isEqualTo(NoLocalTranslationAvailable)
    }

    @Test
    fun `match returns LocalAvailable when requested source is segregated and sibling source matches`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.FAKE,
                text = "fr:hi",
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.FAKE,
            segregatedTranslationSources = setOf(TranslationSource.FAKE),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("fr:hi", TranslationSource.FAKE))
    }

    @Test
    fun `match reuses across sources when not segregated preserving duplicate source`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.AMAZON,
                text = "fr:hi",
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.FAKE,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("fr:hi", TranslationSource.AMAZON))
    }

    @Test
    fun `match preserves duplicate machine translation source when reusing`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.GPT41_MINI,
                text = "fr:hi",
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.GPT5_MINI,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("fr:hi", TranslationSource.GPT41_MINI))
    }

    @Test
    fun `match preserves human OVERRIDE source when reusing`() {
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.OVERRIDE,
                text = "fr:hi",
            ),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.GPT5_MINI,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("fr:hi", TranslationSource.OVERRIDE))
    }

    @Test
    fun `match reuses the first TRANSLATED sibling when several candidates have one`() {
        val siblings = listOf(
            projection(locale = LocaleKey.FRENCH, text = "a"),
            projection(locale = LocaleKey.FRENCH, text = "b"),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.AMAZON,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("a", TranslationSource.AMAZON))
    }

    @Test
    fun `match reuses the most recently created translation when candidates disagree`() {
        val siblings = listOf(
            projection(text = "older", createdAt = CREATED_AT),
            projection(text = "newest", createdAt = CREATED_AT.plusMonths(5)),
            projection(text = "middle", createdAt = CREATED_AT.plusMonths(2)),
        )

        val result = CatalogsDedupeTranslationResolver.match(
            siblings = siblings,
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.AMAZON,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(LocalTranslationAvailable("newest", TranslationSource.AMAZON))
    }

    @Test
    fun `match returns NoLocal when siblings is empty`() {
        val result = CatalogsDedupeTranslationResolver.match(
            siblings = listOf(),
            targetLocaleKey = LocaleKey.FRENCH,
            requestedSource = TranslationSource.AMAZON,
            segregatedTranslationSources = setOf(),
        )

        assertThat(result).isEqualTo(NoLocalTranslationAvailable)
    }

    // endregion

    // region resolve() — orchestration

    @Test
    fun `resolve returns empty map for empty request set`() {
        val result = CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, _, _ -> error("should not be called") },
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `resolve returns NoLocal and logs error without calling loader when fieldIdentifier is unparseable`() {
        val request = request(fieldIdentifier = "productsname.$PRODUCT_TOKEN")
        var loaderCalls = 0

        val result = CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(request),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, _, _ ->
                loaderCalls++
                listOf()
            },
        )

        assertThat(result).isEqualTo(
            mapOf(request.toMachineTranslationIdentifier() to NoLocalTranslationAvailable),
        )
        assertThat(loaderCalls).isEqualTo(0)
        assertThat(TestErrorAppender.takeLastMessageContaining("No backend field identifier")).isNotNull()
    }

    @Test
    fun `resolve returns NoLocal and logs warning when loader returns null for user-source translation`() {
        val request = request()

        val result = CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(request),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, _, _ -> null },
        )

        assertThat(result).isEqualTo(
            mapOf(request.toMachineTranslationIdentifier() to NoLocalTranslationAvailable),
        )
        assertThat(TestWarningAppender.takeLastMessageContaining("No source=USER")).isNotNull()
    }

    @Test
    fun `resolve loads siblings once per fieldIdentifier across target locales`() {
        val requestFrench = request(targetLocale = LocaleKey.FRENCH)
        val requestSpanish = request(targetLocale = LocaleKey.SPANISH)
        val siblings = listOf(
            projection(
                locale = LocaleKey.FRENCH,
                source = TranslationSource.AMAZON,
                text = "fr:hi",
            ),
        )
        var loaderCalls = 0

        val result = CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(requestFrench, requestSpanish),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, _, _ ->
                loaderCalls++
                siblings
            },
        )

        assertThat(loaderCalls).isEqualTo(1)
        assertThat(result).isEqualTo(
            mapOf(
                requestFrench.toMachineTranslationIdentifier() to
                    LocalTranslationAvailable("fr:hi", TranslationSource.AMAZON),
                requestSpanish.toMachineTranslationIdentifier() to NoLocalTranslationAvailable,
            ),
        )
    }

    @Test
    fun `resolve loads siblings per fieldIdentifier for distinct products`() {
        val request1 = request(fieldIdentifier = "products.name.p_one")
        val request2 = request(fieldIdentifier = "products.name.p_two")
        val loadedIdentifiers = mutableListOf<FieldIdentifier>()

        val result = CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(request1, request2),
            segregatedTranslationSources = setOf(),
            loadSiblings = { fieldIdentifier, _, _ ->
                loadedIdentifiers += fieldIdentifier
                listOf(
                    projection(
                        locale = LocaleKey.FRENCH,
                        source = TranslationSource.AMAZON,
                        text = "fr:${fieldIdentifier.localizableEntityIdentifier}",
                    ),
                )
            },
        )

        assertThat(loadedIdentifiers).containsExactlyInAnyOrder(
            FieldIdentifier.from("products.name.p_one")!!,
            FieldIdentifier.from("products.name.p_two")!!,
        )
        assertThat(result).hasSize(2)
        assertThat(result[request1.toMachineTranslationIdentifier()])
            .isEqualTo(
                LocalTranslationAvailable(
                    "fr:${FieldIdentifier.from("products.name.p_one")!!.localizableEntityIdentifier}",
                    TranslationSource.AMAZON,
                ),
            )
        assertThat(result[request2.toMachineTranslationIdentifier()])
            .isEqualTo(
                LocalTranslationAvailable(
                    "fr:${FieldIdentifier.from("products.name.p_two")!!.localizableEntityIdentifier}",
                    TranslationSource.AMAZON,
                ),
            )
    }

    @Test
    fun `resolve asks the loader for every target locale requested for a field`() {
        val requestFrench = request(targetLocale = LocaleKey.FRENCH)
        val requestSpanish = request(targetLocale = LocaleKey.SPANISH)
        val capturedTargets = mutableListOf<Set<LocaleKey>>()

        CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(requestFrench, requestSpanish),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, _, targetLocaleKeys ->
                capturedTargets += targetLocaleKeys
                listOf()
            },
        )

        assertThat(capturedTargets).containsExactly(setOf(LocaleKey.FRENCH, LocaleKey.SPANISH))
    }

    @Test
    fun `resolve passes the request's sourceLocaleKey to the loader`() {
        val request = request(sourceLocale = LocaleKey.ENGLISH)
        val capturedLocales = mutableListOf<LocaleKey>()

        CatalogsDedupeTranslationResolver.resolve(
            requests = setOf(request),
            segregatedTranslationSources = setOf(),
            loadSiblings = { _, sourceLocaleKey, _ ->
                capturedLocales += sourceLocaleKey
                listOf()
            },
        )

        assertThat(capturedLocales).containsExactly(LocaleKey.ENGLISH)
    }

    // endregion

    private fun projection(
        locale: LocaleKey = LocaleKey.FRENCH,
        source: TranslationSource = TranslationSource.AMAZON,
        text: String = "fr:hello",
        createdAt: DateTime = CREATED_AT,
    ): TranslationProjection = TranslationProjection(
        localeKey = locale,
        source = source,
        text = text,
        createdAt = createdAt,
    )

    private fun request(
        sourceLocale: LocaleKey = LocaleKey.ENGLISH,
        targetLocale: LocaleKey = LocaleKey.FRENCH,
        fieldIdentifier: String = "products.name.$PRODUCT_TOKEN",
        source: TranslationSource = TranslationSource.AMAZON,
    ): MachineTranslationRequest = MachineTranslationRequest(
        sourceLocaleKey = sourceLocale,
        targetLocaleKey = targetLocale,
        sourceContent = "hello",
        fieldIdentifier = fieldIdentifier,
        translationVersion = 0L,
        translationSourceToUse = source,
    )
}
