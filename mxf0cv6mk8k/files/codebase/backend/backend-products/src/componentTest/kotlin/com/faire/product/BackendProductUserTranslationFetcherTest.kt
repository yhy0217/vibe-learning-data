package com.faire.product

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.products.createProduct
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.translation.BackendProductUserTranslationFetcher
import com.faire.proto.data.UserTranslatedString
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val CRDB_NAME = "CRDB product name"
private const val DYNAMO_NAME = "Dynamo product name"
private const val CRDB_DESCRIPTION = "CRDB product description"
private const val DYNAMO_DESCRIPTION = "Dynamo product description"
private val USER_LOCALE = LocaleKey.FRENCH

@TagProductArea(ProductArea.LOCALIZATION)
internal class BackendProductUserTranslationFetcherTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductDynamoLocalizationModule,
        )
        .withClassUnderTest(BackendProductUserTranslationFetcher::class)
        .build()

    @Inject
    private lateinit var fetcher: BackendProductUserTranslationFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dynamoTranslationSeeder: ProductDynamoTranslationSeeder

    @Test
    fun `name and description use the dynamo translations for the user locale when stored`() {
        val productToken = seedProduct()
        dynamoTranslationSeeder.seedName(productToken, DYNAMO_NAME, USER_LOCALE)
        dynamoTranslationSeeder.seedDescription(productToken, DYNAMO_DESCRIPTION, USER_LOCALE)

        assertThat(fetchName(productToken).translated).isEqualTo(DYNAMO_NAME)
        assertThat(fetchDescription(productToken)!!.translated).isEqualTo(DYNAMO_DESCRIPTION)
    }

    @Test
    fun `name and description fall back to crdb when dynamo has no translation`() {
        val productToken = seedProduct()

        assertThat(fetchName(productToken).translated).isEqualTo(CRDB_NAME)
        assertThat(fetchDescription(productToken)!!.translated).isEqualTo(CRDB_DESCRIPTION)
    }

    @Test
    fun `name and description fall back to crdb when dynamo translation is empty`() {
        val productToken = seedProduct()
        dynamoTranslationSeeder.seedName(productToken, "", USER_LOCALE)
        dynamoTranslationSeeder.seedDescription(productToken, "", USER_LOCALE)

        assertThat(fetchName(productToken).translated).isEqualTo(CRDB_NAME)
        assertThat(fetchDescription(productToken)!!.translated).isEqualTo(CRDB_DESCRIPTION)
    }

    @Test
    fun `dynamo description is truncated to the product description length`() {
        val productToken = seedProduct()
        dynamoTranslationSeeder.seedDescription(
            productToken,
            "a".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 1000),
            USER_LOCALE,
        )

        assertThat(fetchDescription(productToken)!!.translated).hasSize(MAX_PRODUCT_DESCRIPTION_LENGTH)
    }

    @Test
    fun `description is null when the product has no description`() {
        val productToken = seedProduct(description = null)

        assertThat(fetchDescription(productToken)).isNull()
    }

    private fun seedProduct(description: String? = CRDB_DESCRIPTION): Token<PRODUCT> =
        serviceEventFixture.createProduct(
            brandToken = brandDbSeeder.seed(),
            name = CRDB_NAME,
            description = description,
        ).token

    private fun fetchName(productToken: Token<PRODUCT>): UserTranslatedString = read {
        fetcher.getUserTranslatedName(it, productToken, USER_LOCALE)
    }

    private fun fetchDescription(productToken: Token<PRODUCT>): UserTranslatedString? = read {
        fetcher.getUserTranslatedDescription(it, productToken, USER_LOCALE)
    }

    private fun <T> read(block: (ReadSession) -> T): T = transactor.callReplicaReadOnly(block)
}
