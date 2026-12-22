package com.faire.catalogs.prepack

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.localization.LocaleKey
import com.faire.localization.getLanguageCodeForAmazonTranslate
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.ProductCollection
import com.faire.settings.LocalizationSetting.PENDING_LOCALES
import com.faire.settings.Settings
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductCollectionLocalizedDataEventEmissionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        eventBus.clearAllEvents()
    }

    @RunJobs([JobRequiresOptInForTest.Category.TRANSLATIONS])
    @Test
    fun `creating and updating a prepack emits localized data events`() {
        val prepackResult = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Test Product")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled Cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val collection = prepackResult.second

        val prepackToken = collection.token!!.toToken<PREPACK>()

        val pendingLocales = settings.get(PENDING_LOCALES)

        assertThat(eventBus.takeEvents<ProductCollectionLocalizedDataEvent>())
            .hasSize(pendingLocales.size)
            .allSatisfy { ev ->
                assertThat(ev.parentToken).isEqualTo(prepackToken)
                assertThat(ev.brandToken).isEqualTo(collection.brandToken!!.toToken<BRAND>())
                assertThat(ev.localeKey).isIn(pendingLocales)
                // initially, all are not translated.
                assertThat(ev.nameTranslation?.text).isEqualTo("Tasseled Cardigan Pack A")
            }

        // Inactive prepacks can be returned based on parameter on GET endpoint but are always returned by POST endpoint
        brandUser.createOrUpdatePrepack(
            collection.copy(state = ProductCollection.State.DRAFT, name = "different name"),
        )

        assertThat(eventBus.takeEvents<ProductCollectionLocalizedDataEvent>())
            .hasSize(pendingLocales.size)
            .allSatisfy { ev ->
                assertThat(ev.parentToken).isEqualTo(prepackToken)
                assertThat(ev.brandToken).isEqualTo(collection.brandToken!!.toToken<BRAND>())
                assertThat(ev.localeKey).isIn(pendingLocales)

                // english isn't translated as we just set it
                if (ev.localeKey == LocaleKey.ENGLISH) {
                    assertThat(ev.nameTranslation?.text).isEqualTo("different name")
                } else {
                    assertThat(ev.nameTranslation?.text)
                        .isEqualTo("${ev.localeKey.language.getLanguageCodeForAmazonTranslate()}:Tasseled Cardigan Pack A")
                }
            }
    }
}
