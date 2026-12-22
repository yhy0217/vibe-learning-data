package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.ProductAssert.Companion.assertProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.LocaleKey.Companion.SPANISH
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.product.ProductBuilder
import com.faire.product.addTranslationOverride
import com.faire.proto.data.Product
import com.faire.proto.data.Product.TranslatableField.DESCRIPTION
import com.faire.proto.data.Product.TranslatableField.NAME
import com.faire.proto.data.Product.TranslatableField.SHORT_DESCRIPTION
import com.faire.proto.data.TranslationOverride
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductApiTranslationOverrideTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, ENGLISH, true)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, FRENCH, true)
        product = productBuilderProvider.get()
            .setName("productWithFrenchOverride")
            .setDescription(null)
            .setShortDescription(null)
            .setLocaleKey(ENGLISH)
            .build(brand)
    }

    @Test
    @RunJobs
    fun `can't delete overrides for a field without source translations`() {
        // We expect this product update to create overrides.
        val productUpdate = product
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = null,
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = null,
                localeKey = FRENCH,
            )

        assertThatThrownBy {
            brandUser.updateProduct(productUpdate)
        }.isBadRequest("Overrides cannot be deleted for something doesn't exist")
    }

    @Test
    @RunJobs
    fun `duplicating a product with an empty short description override creates the copy`() {
        val duplicateRequest = productBuilderProvider.get()
            .setName("productWithEmptyShortDescriptionOverride (Copy)")
            .getDraftProduct(brand.token.id)
            .copy(shortDescription = null)
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "",
                localeKey = FRENCH,
            )

        val duplicate = brandUser.createProduct(duplicateRequest).product!!

        assertThat(duplicate.token).isNotNull()
    }

    @Test
    @RunJobs
    fun `creating with blank short description overrides preserves other translations`() {
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, SPANISH, true)
        val duplicateRequest = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)
            .copy(shortDescription = null)
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = " ",
                localeKey = SPANISH,
            )
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = product.name!!,
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = product.name!!,
                localeKey = SPANISH,
            )

        val duplicate = brandUser.createProduct(duplicateRequest).product!!

        with(duplicate) {
            assertThat(translationOverrides).contains(
                TranslationOverride(
                    fieldName = NAME.name,
                    locale = FRENCH.toProto(),
                    fieldValue = product.name,
                ),
                TranslationOverride(
                    fieldName = DESCRIPTION.name,
                    locale = SPANISH.toProto(),
                    fieldValue = product.name,
                ),
            )
            assertThat(translationOverrides).noneMatch { it.fieldName == SHORT_DESCRIPTION.name }
        }
    }

    @Test
    @RunJobs
    fun `creating with a nonempty short description override preserves it`() {
        val duplicateRequest = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)
            .copy(shortDescription = null)
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = product.name!!,
                localeKey = FRENCH,
            )

        val duplicate = brandUser.createProduct(duplicateRequest).product!!

        assertThat(duplicate.translationOverrides).contains(
            TranslationOverride(
                fieldName = SHORT_DESCRIPTION.name,
                locale = FRENCH.toProto(),
                fieldValue = product.name,
            ),
        )
    }

    @Test
    @RunJobs
    fun `creating with a blank short description override for an inactive locale still fails`() {
        val duplicateRequest = productBuilderProvider.get()
            .getDraftProduct(brand.token.id)
            .copy(shortDescription = null)
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "",
                localeKey = GERMAN,
            )

        assertThatThrownBy {
            brandUser.createProduct(duplicateRequest)
        }.isBadRequest("Translation overrides must only be for catalog locales")
    }

    @Test
    @RunJobs
    fun `updating an absent short description with an empty override still fails`() {
        val productUpdate = product.addTranslationOverride(
            fieldName = SHORT_DESCRIPTION,
            fieldValue = "",
            localeKey = FRENCH,
        )

        assertThatThrownBy {
            brandUser.updateProduct(productUpdate)
        }.isBadRequest("Overrides cannot be deleted for something doesn't exist")
    }

    @Test
    @RunJobs
    fun `update requests with translation overrides that are for the wrong catalog locale fails`() {
        // Since GERMAN is not a catalog locale for this brand, this update should fail
        val productUpdate = product
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "override",
                localeKey = GERMAN,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "override",
                localeKey = GERMAN,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = GERMAN,
            )

        assertThatThrownBy {
            brandUser.updateProduct(productUpdate)
        }.isBadRequest("Translation overrides must only be for catalog locales")

        assertThatThrownBy {
            brandUser.createProduct(productUpdate.copy(token = null))
        }.isBadRequest("Translation overrides must only be for catalog locales")
    }

    @Test
    @RunJobs
    fun `update inventory requests make translation overrides visible`() {
        val productUpdate = product
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            )
        val updatedProduct = brandUser.updateProduct(productUpdate).product!!

        val updatedInventoryProduct = brandUser.updateOnHandInventory(product = updatedProduct, quantity = 2L).product!!
        assertThat(updatedInventoryProduct.translationOverrides).hasSize(3)

        assertProduct(updatedInventoryProduct)
            .hasProductNameOverride(
                expectedName = "override",
                expectedLocale = FRENCH,
            )
            .hasProductDescriptionOverride(
                expectedDescription = "override",
                expectedLocale = FRENCH,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override",
                expectedLocale = FRENCH,
            )
    }

    @Test
    @RunJobs
    fun `get product requests make translation overrides visible`() {
        val productUpdate = product
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            )
        brandUser.updateProduct(productUpdate).product!!

        val fetchedProduct = brandUser.getProduct(
            productToken = product.token!!,
            includeTranslationOverrides = true,
        )

        assertThat(fetchedProduct.translationOverrides).hasSize(3)

        assertProduct(fetchedProduct)
            .hasProductNameOverride(
                expectedName = "override",
                expectedLocale = FRENCH,
            )
            .hasProductDescriptionOverride(
                expectedDescription = "override",
                expectedLocale = FRENCH,
            )
            .hasProductShortDescriptionOverride(
                expectedShortDescription = "override",
                expectedLocale = FRENCH,
            )
    }

    @Test
    @RunJobs
    fun `ProductLocalizedDataEvents are published in response to overrides`() {
        // clear all events from event creation so we only have events generated from the update
        eventBus.clearAllEvents()

        val productUpdate = product
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = SHORT_DESCRIPTION,
                fieldValue = "override",
                localeKey = FRENCH,
            ).toBrandProductUpdate()

        brandUser.updateProduct(productUpdate).product!!

        val productLocalizedDataEvent = eventBus.listPublishedEvents<ProductLocalizedDataEvent>().single()

        with(productLocalizedDataEvent) {
            assertThat(nameTranslation.text).isEqualTo("override")
            assertThat(nameTranslation.state).isEqualTo(TRANSLATED)
            assertThat(descriptionTranslation?.text).isEqualTo("override")
            assertThat(descriptionTranslation?.state).isEqualTo(TRANSLATED)
            assertThat(localeKey).isEqualTo(FRENCH)
        }
    }

    @Test
    @RunJobs
    fun `can update product translations for a product with inverted USER and OVERRIDE translations`() {
        var productUpdate = product
            .copy(description = "English description")
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "French name",
                localeKey = FRENCH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "French description",
                localeKey = FRENCH,
            )

        var updatedProduct = brandUser.updateProduct(productUpdate).product!!
        with(updatedProduct) {
            assertThat(name).isEqualTo("productWithFrenchOverride")
            assertThat(description).isEqualTo("English description")
            assertThat(translationOverrides).containsExactlyInAnyOrder(
                TranslationOverride(
                    fieldName = NAME.name,
                    locale = FRENCH.toProto(),
                    fieldValue = "French name",
                ),
                TranslationOverride(
                    fieldName = DESCRIPTION.name,
                    locale = FRENCH.toProto(),
                    fieldValue = "French description",
                ),
            )
        }

        // The brand now has a brand portal language of French and a product with English USER translations and French
        // OVERRIDE translations.
        brandUser.setLocale(FRENCH)

        val productFromBackend = brandUser.getProduct(product.token!!, includeTranslationOverrides = true)
        with(productFromBackend) {
            assertThat(name).isEqualTo("French name")
            assertThat(description).isEqualTo("French description")
            // TODO(thomas): translationOverrides should contain the English name and description instead of the French.
            assertThat(translationOverrides).containsExactlyInAnyOrder(
                TranslationOverride(
                    fieldName = NAME.name,
                    locale = FRENCH.toProto(),
                    fieldValue = "French name",
                ),
                TranslationOverride(
                    fieldName = DESCRIPTION.name,
                    locale = FRENCH.toProto(),
                    fieldValue = "French description",
                ),
            )
        }

        productUpdate = productFromBackend
            .addTranslationOverride(
                fieldName = NAME,
                fieldValue = "English name",
                localeKey = ENGLISH,
            )
            .addTranslationOverride(
                fieldName = DESCRIPTION,
                fieldValue = "English description",
                localeKey = ENGLISH,
            )

        updatedProduct = brandUser.updateProduct(productUpdate).product!!
        with(updatedProduct) {
            assertThat(name).isEqualTo("French name")
            assertThat(description).isEqualTo("French description")
            assertThat(translationOverrides).containsExactlyInAnyOrder(
                TranslationOverride(
                    fieldName = NAME.name,
                    locale = ENGLISH.toProto(),
                    fieldValue = "English name",
                ),
                TranslationOverride(
                    fieldName = DESCRIPTION.name,
                    locale = ENGLISH.toProto(),
                    fieldValue = "English description",
                ),
            )
        }
    }
}
