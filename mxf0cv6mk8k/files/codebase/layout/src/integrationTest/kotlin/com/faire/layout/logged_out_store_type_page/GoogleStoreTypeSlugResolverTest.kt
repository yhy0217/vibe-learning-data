package com.faire.layout.logged_out_store_type_page

import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.retailers.style_quiz.GoogleStoreTypeLocalizedDataEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class GoogleStoreTypeSlugResolverTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var resolver: GoogleStoreTypeSlugResolver

    @BeforeEach
    fun setUp() {
        resolver.invalidate()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `resolves slug to canonical google store type`() {
        publishStoreType(googleStoreType = "Clothing store")

        assertThat(resolver.resolveSlug("clothing-store")).isEqualTo("Clothing store")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `slugifies store types containing punctuation and apostrophes`() {
        publishStoreType(googleStoreType = "Children's clothing store")

        assertThat(resolver.resolveSlug("childrens-clothing-store")).isEqualTo("Children's clothing store")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns null for unknown slug`() {
        publishStoreType(googleStoreType = "Bakery")

        assertThat(resolver.resolveSlug("unknown-store")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `excludes inactive store types`() {
        publishStoreType(googleStoreType = "Bakery", active = false)

        assertThat(resolver.resolveSlug("bakery")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `resolveSlug tolerates mixed-case and whitespace`() {
        // The cache keys are built from `toKebabCaseIdentifier` which lowercases, so the resolver normalizes
        // the input on the way in. Without this normalization, both setAdditionalContext on the layout
        // compiler and the carousel recommender would silently miss for any non-lowercase URL slug.
        publishStoreType(googleStoreType = "Coffee shop")

        assertThat(resolver.resolveSlug("Coffee-Shop")).isEqualTo("Coffee shop")
        assertThat(resolver.resolveSlug("  COFFEE-SHOP  ")).isEqualTo("Coffee shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `resolves multiple store types`() {
        publishStoreType(googleStoreType = "Bakery")
        publishStoreType(googleStoreType = "Coffee shop")
        publishStoreType(googleStoreType = "Gift shop")

        assertThat(resolver.resolveSlug("bakery")).isEqualTo("Bakery")
        assertThat(resolver.resolveSlug("coffee-shop")).isEqualTo("Coffee shop")
        assertThat(resolver.resolveSlug("gift-shop")).isEqualTo("Gift shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `keys the map by the persisted slug when it differs from the derived value`() {
        publishStoreType(googleStoreType = "Clothing store", slug = "legacy-clothing-slug")

        assertThat(resolver.resolveSlug("legacy-clothing-slug")).isEqualTo("Clothing store")
        assertThat(resolver.resolveSlug("clothing-store")).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `resolves a slug collision to the alphabetically-first canonical name`() {
        publishStoreType(googleStoreType = "Coffee shop")
        publishStoreType(googleStoreType = "Coffee Shop")

        assertThat(resolver.resolveSlug("coffee-shop")).isEqualTo("Coffee Shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findLocalizedDisplayName returns the translation for the requested locale`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        publishStoreType(token = token, googleStoreType = "Bakery")
        publishTranslation(parentToken = token, localeKey = LocaleKey.FRENCH, translation = "Boulangerie")
        publishTranslation(parentToken = token, localeKey = LocaleKey.GERMAN, translation = "Bäckerei")

        assertThat(resolver.findLocalizedDisplayName("bakery", LocaleKey.FRENCH)).isEqualTo("Boulangerie")
        assertThat(resolver.findLocalizedDisplayName("bakery", LocaleKey.GERMAN)).isEqualTo("Bäckerei")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findLocalizedDisplayName falls back to canonical name when no translation exists for the locale`() {
        publishStoreType(googleStoreType = "Bakery")

        // No French translation registered → falls back to canonical English.
        assertThat(resolver.findLocalizedDisplayName("bakery", LocaleKey.FRENCH)).isEqualTo("Bakery")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findLocalizedDisplayName falls back to broadened locale before canonical`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        publishStoreType(token = token, googleStoreType = "Bakery")
        // Only register the international English translation; a UK English shopper should still see it
        // because (GBR, ENG) broadens to (null, ENG) which equals LocaleKey.ENGLISH.
        publishTranslation(parentToken = token, localeKey = LocaleKey.ENGLISH, translation = "International Bakery")

        assertThat(resolver.findLocalizedDisplayName("bakery", LocaleKey.ENGLISH_GB))
            .isEqualTo("International Bakery")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `findLocalizedDisplayName returns null for an unknown slug`() {
        publishStoreType(googleStoreType = "Bakery")

        assertThat(resolver.findLocalizedDisplayName("unknown-store", LocaleKey.ENGLISH)).isNull()
    }

    private fun publishStoreType(
        googleStoreType: String,
        active: Boolean = true,
        token: Token<GOOGLE_STORE_TYPE> = Token.generate(),
        slug: String? = null,
    ) {
        eventBus.simulatePublish(
            GoogleStoreTypeEvent(
                version = 1L,
                token = token,
                googleStoreType = googleStoreType,
                slug = slug,
                googleStoreTypePluralForm = null,
                active = active,
                activeInContinents = listOf("NA"),
                globalRetailerCount = 100L,
            ),
        )
    }

    private fun publishTranslation(
        parentToken: Token<GOOGLE_STORE_TYPE>,
        localeKey: LocaleKey,
        translation: String,
    ) {
        eventBus.simulatePublish(
            GoogleStoreTypeLocalizedDataEvent(
                version = 1L,
                localeKey = localeKey,
                parentToken = parentToken,
                googleStoreTypeTranslation = Translation(text = translation, state = TRANSLATED),
                googleStoreTypePluralFormTranslation = null,
            ),
        )
    }
}
