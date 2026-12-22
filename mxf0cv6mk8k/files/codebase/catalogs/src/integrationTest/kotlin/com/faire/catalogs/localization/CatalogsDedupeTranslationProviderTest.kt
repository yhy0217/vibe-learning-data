package com.faire.catalogs.localization

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.service.CatalogsDedupeTranslationProvider
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.test.RunJobs
import com.faire.test.asserts.containsExactly
import com.faire.translator.client.LocalTranslationAvailable
import com.faire.translator.client.MachineTranslationRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "dogtoy"

/**
 * Only behaviours that require the real CatalogTranslationQueries DB query stack live here.
 * Pure orchestration, locale/state/segregation filtering, and caching branches are covered by
 * CatalogsDedupeTranslationResolverTest as unit tests.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsDedupeTranslationProviderTest {

    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogsDedupeTranslationProvider: CatalogsDedupeTranslationProvider

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `uses existing translations from other records`() {
        // Create two products with the same name so that one product's AMAZON translation can serve as a
        // duplicate for the other product. Exercises CatalogTranslationQueries.getExistingTranslationCandidates.
        createProduct(PRODUCT_NAME)
        val anotherProductToken = createProduct(PRODUCT_NAME).token!!.toToken<PRODUCT>()

        deleteMachineNameTranslations(anotherProductToken)

        assertReusesFrenchTranslation(anotherProductToken)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `reuses a translation from a candidate beyond the first when earlier candidates have none`() {
        val untranslatedTokens = List(3) { createProduct(PRODUCT_NAME).token!!.toToken<PRODUCT>() }
        createProduct(PRODUCT_NAME)
        val requestingToken = createProduct(PRODUCT_NAME).token!!.toToken<PRODUCT>()

        for (token in untranslatedTokens + requestingToken) {
            deleteMachineNameTranslations(token)
        }

        assertReusesFrenchTranslation(requestingToken)
    }

    private fun assertReusesFrenchTranslation(productToken: Token<PRODUCT>) {
        val request = MachineTranslationRequest(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = PRODUCT_NAME,
            fieldIdentifier = "products.name.$productToken",
            translationVersion = 0L,
            translationSourceToUse = TranslationSource.AMAZON,
        )

        val result = catalogsDedupeTranslationProvider.getLocalTranslations(setOf(request))

        assertThat(result).containsExactly(
            request.toMachineTranslationIdentifier() to LocalTranslationAvailable(
                translation = "fr:$PRODUCT_NAME",
                source = TranslationSource.AMAZON,
            ),
        )
    }

    private fun deleteMachineNameTranslations(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            for (translation in dbProduct.localizedData.map { it.nameTranslation }) {
                if (translation.source != TranslationSource.USER) {
                    session.delete(translation)
                }
            }
        }
    }

    private fun createProduct(name: String) =
        productBuilderProvider.get()
            .setName(name)
            .build(brandBuilderProvider.get().build())
}
