package com.faire.catalogs.localization

import app.cash.backfila.embedded.Backfila
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsRetranslateBackfill
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.queries.ProductCustomizationQueries
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.test.RunJobs
import com.faire.translator.client.backfill.AbstractRetranslateBackfill
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import javax.persistence.Table
import kotlin.reflect.full.findAnnotation

private val PRODUCT_CUSTOMIZATIONS_TABLE_NAME =
    DbCatalogProductCustomization::class.findAnnotation<Table>()!!.name

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsRetranslateBackfillTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill can fix up translations`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Bath Salts",
                    fieldName = "Field name",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)

        backfila.runBackfill<CatalogsRetranslateBackfill>(
            parameters = mapOf(
                AbstractRetranslateBackfill.TEXT_PARAMETER to "Bath".encodeUtf8(),
                AbstractRetranslateBackfill.LOCALE_ID_PARAMETER to "de-DE".encodeUtf8(),
                AbstractRetranslateBackfill.TABLE_NAME_PARAMETER to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        brandUser.setLocale(LocaleKey.ENGLISH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("Bath Salts")

        brandUser.setLocale(LocaleKey.GERMAN)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("de:Bath Salts")

        // The backfill didn't touch the French translation.
        brandUser.setLocale(LocaleKey.FRENCH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("fr:Bath Salts")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill can run on entity ID's`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Bath Salts",
                    fieldName = "Field name",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val secondProduct = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Funky Lavender Bath Salts",
                    fieldName = "Field name",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val thirdProduct = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Dill Pickle Bath Salts",
                    fieldName = "Field name",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)

        val productCustomizationIds = transactor.callPrimaryReadOnly { session ->
            val dbCatalogProductCustomizations = ProductCustomizationQueries.findByTokens(
                session = session,
                tokens = setOf(
                    product.customizations.single().token!!.toToken(),
                    secondProduct.customizations.single().token!!.toToken(),
                ),
            )
            dbCatalogProductCustomizations.joinToString(" ") { it.id.toString() }
        }

        backfila.runBackfill<CatalogsRetranslateBackfill>(
            parameters = mapOf(
                AbstractRetranslateBackfill.ENTITY_IDS_PARAMETER to productCustomizationIds.encodeUtf8(),
                AbstractRetranslateBackfill.TABLE_NAME_PARAMETER to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
            ),
        )

        brandUser.setLocale(LocaleKey.ENGLISH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("Funky Lavender Bath Salts")
        assertThat(brandUser.getProduct(thirdProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("Dill Pickle Bath Salts")

        brandUser.setLocale(LocaleKey.GERMAN)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("de:Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("de:Funky Lavender Bath Salts")
        // The backfill shouldn't change the German translation for the product not included in the ID's list
        assertThat(brandUser.getProduct(thirdProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("de:Dill Pickle Bath Salts")

        brandUser.setLocale(LocaleKey.FRENCH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("fr:Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("fr:Funky Lavender Bath Salts")
        // The backfill shouldn't change the French translation for the product not included in the ID's list
        assertThat(brandUser.getProduct(thirdProduct.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("fr:Dill Pickle Bath Salts")
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `backfill can run on entity tokens`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .setName("Bath Salts")
            .build(brand)
        val secondProduct = productBuilderProvider.get()
            .setName("Funky Lavender Bath Salts")
            .build(brand)
        val thirdProduct = productBuilderProvider.get()
            .setName("Dill Pickle Bath Salts")
            .build(brand)

        val productTableName = DbCatalogProduct::class.findAnnotation<Table>()!!.name
        val productTokens = listOf(product, secondProduct).joinToString(" ") { it.token!! }

        backfila.runBackfill<CatalogsRetranslateBackfill>(
            parameters = mapOf(
                AbstractRetranslateBackfill.ENTITY_TOKENS_PARAMETER to productTokens.encodeUtf8(),
                AbstractRetranslateBackfill.TABLE_NAME_PARAMETER to productTableName.encodeUtf8(),
            ),
        )

        brandUser.setLocale(LocaleKey.ENGLISH)
        assertThat(brandUser.getProduct(product.token!!).name!!).isEqualTo("Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!).name!!).isEqualTo("Funky Lavender Bath Salts")
        assertThat(brandUser.getProduct(thirdProduct.token!!).name!!).isEqualTo("Dill Pickle Bath Salts")

        brandUser.setLocale(LocaleKey.GERMAN)
        assertThat(brandUser.getProduct(product.token!!).name!!).isEqualTo("de:Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!).name!!).isEqualTo("de:Funky Lavender Bath Salts")
        // The backfill shouldn't change the German translation for the product not included in the ID's list
        assertThat(brandUser.getProduct(thirdProduct.token!!).name!!).isEqualTo("de:Dill Pickle Bath Salts")

        brandUser.setLocale(LocaleKey.FRENCH)
        assertThat(brandUser.getProduct(product.token!!).name!!).isEqualTo("fr:Bath Salts")
        assertThat(brandUser.getProduct(secondProduct.token!!).name!!).isEqualTo("fr:Funky Lavender Bath Salts")
        // The backfill shouldn't change the French translation for the product not included in the ID's list
        assertThat(brandUser.getProduct(thirdProduct.token!!).name!!).isEqualTo("fr:Dill Pickle Bath Salts")
    }

    @Test
    @RunJobs
    fun `backfill ignores blank parameters`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    instructions = "Bath Salts",
                    fieldName = "Field name",
                    type = CustomizationType.TEXT,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(0, USD),
                        ),
                    ),
                ),
            )
            .build(brand)

        val productCustomizationToken = product.customizations.single().token!!
        val productCustomizationId = transactor.callPrimaryReadOnly { session ->
            ProductCustomizationQueries.findByToken(session, productCustomizationToken).id
        }

        backfila.runBackfill<CatalogsRetranslateBackfill>(
            parameters = mapOf(
                AbstractRetranslateBackfill.TABLE_NAME_PARAMETER to PRODUCT_CUSTOMIZATIONS_TABLE_NAME.encodeUtf8(),
                AbstractRetranslateBackfill.TEXT_PARAMETER to "".encodeUtf8(),
                AbstractRetranslateBackfill.LOCALE_ID_PARAMETER to "   ".encodeUtf8(),
                AbstractRetranslateBackfill.ENTITY_IDS_PARAMETER to productCustomizationId.toString().encodeUtf8(),
            ),
        )

        brandUser.setLocale(LocaleKey.ENGLISH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("Bath Salts")

        brandUser.setLocale(LocaleKey.GERMAN)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("de:Bath Salts")

        brandUser.setLocale(LocaleKey.FRENCH)
        assertThat(brandUser.getProduct(product.token!!.toToken()).customizations.single().instructions)
            .isEqualTo("fr:Bath Salts")
    }
}
