package com.faire.layout.actions.seo

import com.faire.api.BadRequestException
import com.faire.api.NotFoundException
import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.FORWARDED_PATH_HEADER
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.retailers.style_quiz.GoogleStoreTypeLocalizedDataEvent
import com.faire.seo.support.CoreSeoSettings.ENABLE_STORE_TYPE_PAGES_260428
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoStoreTypeMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var slugResolver: GoogleStoreTypeSlugResolver

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
        slugResolver.invalidate()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns title and description built from the store type display name`() {
        publishStoreType(googleStoreType = "Gift shop")

        val response = anonymousUserTester.getStoreTypeMetaData("gift-shop")

        assertThat(response.title).isEqualTo("Wholesale products for your gift shop")
        assertThat(response.description).contains("gift shop")
        assertThat(response.alternate?.canonical).isEqualTo("https://www.faire.com/store-type/gift-shop")
        assertThat(response.openGraphMetaData?.title).isEqualTo(response.title)
        assertThat(response.openGraphMetaData?.description).isEqualTo(response.description)
        assertThat(response.openGraphMetaData?.url).isEqualTo("https://www.faire.com/store-type/gift-shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `store type pages should be indexable`() {
        publishStoreType(googleStoreType = "Gift shop")

        val response = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getStoreTypeMetaData("gift-shop")
        }

        assertThat(response.robotMetaTag?.index).isTrue()
        assertThat(response.robotMetaTag?.follow).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `parameterized store type pages are not indexable`() {
        publishStoreType(googleStoreType = "Gift shop")

        val response = anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("filters" to "category:home_living"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getStoreTypeMetaData("gift-shop")
        }

        assertThat(response.robotMetaTag?.index).isFalse()
        // The canonical still points at the bare, indexable store-type URL.
        assertThat(response.alternate?.canonical).isEqualTo("https://www.faire.com/store-type/gift-shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `utm query params do not block indexing`() {
        publishStoreType(googleStoreType = "Gift shop")

        val response = anonymousUserTester.withRequestInformationOverride(
            queryParams = mapOf("utm_source" to "google"),
            userAgent = UserAgent.from("GoogleBot"),
        ) {
            anonymousUserTester.getStoreTypeMetaData("gift-shop")
        }

        assertThat(response.robotMetaTag?.index).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `normalizes mixed-case slugs before resolving and building the canonical url`() {
        publishStoreType(googleStoreType = "Gift shop")

        val response = anonymousUserTester.getStoreTypeMetaData("Gift-Shop")

        assertThat(response.title).isEqualTo("Wholesale products for your gift shop")
        assertThat(response.alternate?.canonical).isEqualTo("https://www.faire.com/store-type/gift-shop")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `uses the translated store type name for the request locale`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()
        publishStoreType(token = token, googleStoreType = "Bakery")
        publishTranslation(parentToken = token, localeKey = LocaleKey.FRENCH, translation = "Boulangerie")

        val response = anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/fr"),
        ) {
            anonymousUserTester.getStoreTypeMetaData("bakery")
        }

        assertThat(response.title).isEqualTo("Produits\u00A0B2B pour votre boulangerie")
        assertThat(response.alternate?.canonical).isEqualTo("https://www.faire.com/fr/store-type/bakery")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws NotFoundException when the store type pages feature is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_STORE_TYPE_PAGES_260428, false)
        publishStoreType(googleStoreType = "Gift shop")

        assertThatThrownBy {
            anonymousUserTester.getStoreTypeMetaData("gift-shop")
        }
            .isInstanceOf(NotFoundException::class.java)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws NotFoundException for an unknown slug`() {
        publishStoreType(googleStoreType = "Gift shop")

        assertThatThrownBy {
            anonymousUserTester.getStoreTypeMetaData("unknown-store")
        }
            .isInstanceOf(NotFoundException::class.java)
            .hasMessageContaining("unknown-store")
    }

    @Test
    fun `rejects slugs exceeding the maximum length`() {
        assertThatThrownBy {
            anonymousUserTester.getStoreTypeMetaData("a".repeat(129))
        }
            .isInstanceOf(BadRequestException::class.java)
            .hasMessageContaining("storeTypeSlug exceeds maximum length")
    }

    private fun publishStoreType(
        googleStoreType: String,
        token: Token<GOOGLE_STORE_TYPE> = Token.generate(),
    ) {
        eventBus.simulatePublish(
            GoogleStoreTypeEvent(
                version = 1L,
                token = token,
                googleStoreType = googleStoreType,
                googleStoreTypePluralForm = null,
                active = true,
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
