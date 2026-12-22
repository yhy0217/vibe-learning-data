package com.faire.layout.actions.seo

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.catalogs.products.createProductTranslation
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_DESCRIPTION_KEY
import com.faire.core.home.OpenGraphMetadataClass.Companion.DEFAULT_TITLE_KEY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.FORWARDED_PATH_HEADER
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.localization.Translation
import com.faire.proto.data.Product.LifecycleState
import com.faire.seo.support.CoreSeoSettings.HREF_LANGS_LOCALES
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoProductMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `public viewer and published product returns metadata`() {
        val brand = testSetupHelper.createBrand()
        val productName = "Wholesale Soy Candle"
        val description =
            "Handmade ceramic mug with unique glaze pattern. Each piece is one-of-a-kind. " +
                "Dishwasher and microwave safe. Holds 12oz of your favorite beverage. " +
                "Made by local artisans using sustainable practices."
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = productName,
            description = description,
        )

        val response = anonymousUserTester.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to productName)),
        )
        assertThat(response.description).isEqualTo(
            "Handmade ceramic mug with unique glaze pattern. Each piece is one-of-a-kind. " +
                "Dishwasher and microwave safe. Holds 12oz of your favorite beverage.",
        )
        assertThat(response.alternate?.canonical).isEqualTo(
            "https://www.faire.com/product/${product.token.id}",
        )
    }

    @Test
    fun `public viewer and unpublished product returns forbidden`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.UNPUBLISHED,
        )

        assertThatThrownBy {
            anonymousUserTester.getProductMetaData(product.token)
        }.isForbidden()
    }

    @Test
    fun `public viewer and draft product returns forbidden`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.DRAFT,
        )

        assertThatThrownBy {
            anonymousUserTester.getProductMetaData(product.token)
        }.isForbidden()
    }

    @Test
    fun `public viewer and soft-deleted product returns notFound`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.SOFT_DELETED,
        )

        assertThatThrownBy {
            anonymousUserTester.getProductMetaData(product.token)
        }.isNotFound()
    }

    @Test
    fun `non-owner brand viewer and unpublished product is forbidden`() {
        val ownerBrand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = ownerBrand.token,
            lifecycleState = LifecycleState.UNPUBLISHED,
        )
        val otherBrandUser = brandUserTesterFactory.create(otherBrand.token)

        assertThatThrownBy {
            otherBrandUser.getProductMetaData(product.token)
        }.isForbidden()
    }

    @Test
    fun `non-owner brand viewer and draft product is forbidden`() {
        val ownerBrand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = ownerBrand.token,
            lifecycleState = LifecycleState.DRAFT,
        )
        val otherBrandUser = brandUserTesterFactory.create(otherBrand.token)

        assertThatThrownBy {
            otherBrandUser.getProductMetaData(product.token)
        }.isForbidden()
    }

    @Test
    fun `owning brand viewer and draft product returns metadata`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.DRAFT,
            name = "Draft Product",
        )
        val brandUser = brandUserTesterFactory.create(brand.token)

        val response = brandUser.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to "Draft Product")),
        )
        assertThat(response.alternate?.canonical).isEqualTo(
            "https://www.faire.com/product/${product.token.id}",
        )
    }

    @Test
    fun `owning brand viewer and unpublished product returns metadata`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.UNPUBLISHED,
            name = "Unpublished Product",
        )
        val brandUser = brandUserTesterFactory.create(brand.token)

        val response = brandUser.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to "Unpublished Product")),
        )
        assertThat(response.alternate?.canonical).isEqualTo(
            "https://www.faire.com/product/${product.token.id}",
        )
    }

    @Test
    fun `uses the translated name and description for the request locale`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "Ceramic Mug",
            description = "Handmade ceramic mug.",
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation(text = "Tasse en céramique", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(
                text = "Tasse en céramique faite à la main.",
                state = Translation.State.TRANSLATED,
            ),
        )

        val response = anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/fr"),
        ) {
            anonymousUserTester.getProductMetaData(product.token)
        }

        assertThat(response.title).contains("Tasse en céramique")
        assertThat(response.description).isEqualTo("Tasse en céramique faite à la main.")
        assertThat(response.openGraphMetaData?.title).contains("Tasse en céramique")
        assertThat(response.openGraphMetaData?.description).contains("Tasse en céramique")
    }

    @Test
    fun `uses the English translation over the machine-translated name`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "Machine Translated Name",
            description = "Machine translated description.",
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation(text = "Human Curated Name", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(
                text = "Human curated description.",
                state = Translation.State.TRANSLATED,
            ),
        )

        val response = anonymousUserTester.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to "Human Curated Name")),
        )
        assertThat(response.description).isEqualTo("Human curated description.")
        assertThat(response.openGraphMetaData?.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.og_title", mapOf("productName" to "Human Curated Name")),
        )
    }

    @Test
    fun `falls back to the machine-translated description when the translation has no description`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "Ceramic Mug",
            description = "Machine translated description.",
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation(text = "Human Curated Name", state = Translation.State.TRANSLATED),
            descriptionTranslation = null,
        )

        val response = anonymousUserTester.getProductMetaData(product.token)

        assertThat(response.description).isEqualTo("Machine translated description.")
    }

    @Test
    fun `returns localized hreflangs for a robot session`() {
        settingsMutator.writeSingleValue(HREF_LANGS_LOCALES, setOf(LocaleKey.FRENCH, LocaleKey.ENGLISH_GB))
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "Wholesale Soy Candle",
        )
        val canonicalUrl = "https://www.faire.com/product/${product.token.id}"

        val response = anonymousUserTester.withRequestInformationOverride(
            userAgent = UserAgent.from("GoogleBot"),
            currentUrl = canonicalUrl.toHttpUrl(),
        ) {
            anonymousUserTester.getProductMetaData(product.token)
        }

        assertThat(response.alternate?.canonical).isEqualTo(canonicalUrl)
        assertThat(response.alternate?.languages).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "x-default" to canonicalUrl,
                "fr" to "https://www.faire.com/fr/product/${product.token.id}",
                "en-gb" to "https://www.faire.com/en-gb/product/${product.token.id}",
            ),
        )
    }

    @Test
    fun `english locale without localized data falls back to machine-translated english name and description`() {
        val brand = testSetupHelper.createBrand()
        val machineTranslatedName = "Machine Translated English Name"
        val machineTranslatedDescription = "Machine translated english description."
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "",
            description = null,
            machineTranslatedEnglishName = machineTranslatedName,
            machineTranslatedEnglishDescription = machineTranslatedDescription,
        )

        val response = anonymousUserTester.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.title", mapOf("productName" to machineTranslatedName)),
        )
        assertThat(response.description).isEqualTo(machineTranslatedDescription)
        assertThat(response.openGraphMetaData?.title).isEqualTo(
            stringTranslator.get("meta_tags.product_page.og_title", mapOf("productName" to machineTranslatedName)),
        )
        assertThat(response.openGraphMetaData?.description).isEqualTo(
            stringTranslator.get(
                "meta_tags.product_page.og_description",
                mapOf("productName" to machineTranslatedName),
            ),
        )
    }

    @Test
    fun `italian locale without localized product data falls back to italian default og title and description`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "Wholesale Soy Candle",
            description = "Step up your home barista game with this premium espresso set.",
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation(text = "Wholesale Soy Candle", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(
                text = "Step up your home barista game with this premium espresso set.",
                state = Translation.State.TRANSLATED,
            ),
        )

        val response = anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/it"),
        ) {
            anonymousUserTester.getProductMetaData(product.token)
        }

        assertThat(response.title).isEqualTo(stringTranslator.get(LocaleKey.ITALIAN, DEFAULT_TITLE_KEY))
        assertThat(response.description).isEqualTo(stringTranslator.get(LocaleKey.ITALIAN, DEFAULT_DESCRIPTION_KEY))
        assertThat(response.openGraphMetaData?.title).isEqualTo(stringTranslator.get(LocaleKey.ITALIAN, DEFAULT_TITLE_KEY))
        assertThat(response.openGraphMetaData?.description).isEqualTo(
            stringTranslator.get(LocaleKey.ITALIAN, DEFAULT_DESCRIPTION_KEY),
        )
    }

    @Test
    fun `non-whitelisted country locale subfolder returns english metadata when localized translation exists`() {
        val englishName = "Round Sunglasses Black Beige Lens"
        val englishDescription =
            "Round sunglasses in black color with beige lenses, designed with sun protection for outdoors."
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "",
            description = null,
            machineTranslatedEnglishName = englishName,
            machineTranslatedEnglishDescription = englishDescription,
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.DUTCH,
            nameTranslation = Translation(
                text = "Ronde Zonnebril Zwart Beige Lens",
                state = Translation.State.TRANSLATED,
            ),
            descriptionTranslation = Translation(
                text = "Ronde zonnebril in zwarte kleur met beige lenzen, ontworpen met zonbescherming voor buiten.",
                state = Translation.State.TRANSLATED,
            ),
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            nameTranslation = Translation(text = englishName, state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = englishDescription, state = Translation.State.TRANSLATED),
        )

        val response = anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(FORWARDED_PATH_HEADER to "/en-nl"),
        ) {
            anonymousUserTester.getProductMetaData(product.token)
        }

        with(response) {
            assertThat(title).isEqualTo("Wholesale Round Sunglasses Black Beige Lens for your store - Faire")
            assertThat(description).isEqualTo(englishDescription)
            assertThat(openGraphMetaData?.title).isEqualTo("Round Sunglasses Black Beige Lens - Faire")
            assertThat(openGraphMetaData?.description)
                .isEqualTo("Buy wholesale Round Sunglasses Black Beige Lens for your store.")
            assertThat(title).doesNotContain("Ronde Zonnebril")
            assertThat(description).doesNotContain("Ronde zonnebril")
        }
    }

    @Test
    fun `published product without name falls back to default title`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = LifecycleState.PUBLISHED,
            name = "",
            machineTranslatedEnglishName = "",
        )

        val response = anonymousUserTester.getProductMetaData(product.token)

        assertThat(response.title).isEqualTo(stringTranslator.get(DEFAULT_TITLE_KEY))
    }
}
