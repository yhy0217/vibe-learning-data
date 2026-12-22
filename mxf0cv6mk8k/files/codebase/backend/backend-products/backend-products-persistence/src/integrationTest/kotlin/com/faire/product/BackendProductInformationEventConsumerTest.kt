package com.faire.product

import com.faire.catalogs.products.ProductInformationEvent
import com.faire.catalogs.products.taxonomy.createProductInformation
import com.faire.catalogs.products.taxonomy.updateProductInformation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductInformationEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `upserting product information works - sync product before product information`() {
        val product = productBuilderProvider.get().build(brand)
        val fieldContent = "field content"
        val fieldContentLocalizableStringId = LocalizableStringIdentifier.generate()

        serviceEventFixture.createProductInformation(
            productToken = product.token!!.toToken(),
            brandToken = product.brandToken!!.toToken(),
            fieldName = APPAREL_FABRIC_CONTENT,
            fieldContent = fieldContent,
            fieldContentLocalizableStringId = fieldContentLocalizableStringId,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hello", TRANSLATED),
                ),
            ),
        )
        assertDbCatalogProductInformation(
            productToken = product.token!!.toToken(),
            brandToken = product.brandToken!!.toToken(),
            fieldContent = fieldContent,
            fieldContentLocalizableStringId = fieldContentLocalizableStringId,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hello", TRANSLATED),
                ),
            ),
        )
    }

    @Test
    fun `updating product information works - sync product information twice`() {
        val product = productBuilderProvider.get().build(brand)
        val fieldContent = "field content"
        val fieldContentLocalizableStringId = LocalizableStringIdentifier.generate()

        serviceEventFixture.createProductInformation(
            productToken = product.token!!.toToken(),
            brandToken = product.brandToken!!.toToken(),
            fieldName = APPAREL_FABRIC_CONTENT,
            fieldContent = fieldContent,
            fieldContentLocalizableStringId = fieldContentLocalizableStringId,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hello", TRANSLATED),
                ),
            ),
        )

        val newFieldContent = "new field content"
        val newFieldContentLocalizableStringId = LocalizableStringIdentifier.generate()
        serviceEventFixture.updateProductInformation(product.token!!.toToken(), APPAREL_FABRIC_CONTENT) { event ->
            event.copy(
                fieldContent = newFieldContent,
                fieldContentLocalizableStringId = newFieldContentLocalizableStringId,
                localizedData = listOf(
                    ProductInformationEvent.LocalizedData(
                        localeKey = LocaleKey.ENGLISH,
                        fieldContentTranslation = Translation("hi", TRANSLATED),
                    ),
                    ProductInformationEvent.LocalizedData(
                        localeKey = LocaleKey.FRENCH,
                        fieldContentTranslation = Translation("bonjour", PENDING),
                    ),
                ),
            )
        }
        assertDbCatalogProductInformation(
            productToken = product.token!!.toToken(),
            brandToken = product.brandToken!!.toToken(),
            fieldContent = newFieldContent,
            fieldContentLocalizableStringId = newFieldContentLocalizableStringId,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hi", TRANSLATED),
                ),
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.FRENCH,
                    fieldContentTranslation = Translation("bonjour", PENDING),
                ),
            ),
        )
    }

    @Test
    fun `upserting product information works - sync product information before product`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val fieldContent = "field content"

        serviceEventFixture.createProductInformation(
            productToken = productToken,
            fieldName = APPAREL_FABRIC_CONTENT,
            fieldContent = fieldContent,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hello", TRANSLATED),
                ),
            ),
            brandToken = brandToken,
        )

        assertDbCatalogProductInformation(
            productToken = productToken,
            fieldContent = fieldContent,
            brandToken = brandToken,
            localizedData = listOf(
                ProductInformationEvent.LocalizedData(
                    localeKey = LocaleKey.ENGLISH,
                    fieldContentTranslation = Translation("hello", TRANSLATED),
                ),
            ),
        )
    }

    private fun assertDbCatalogProductInformation(
        productToken: Token<PRODUCT>,
        fieldContent: String,
        brandToken: Token<BRAND>,
        localizedData: List<ProductInformationEvent.LocalizedData>,
        fieldContentLocalizableStringId: LocalizableStringIdentifier? = null,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbProductInformation = ProductInformationQueries
                .singleOrNullByProductTokenAndFieldName(session, productToken, APPAREL_FABRIC_CONTENT)!!
            with(dbProductInformation) {
                assertThat(this.fieldContent).isEqualTo(fieldContent)
                assertThat(this.fieldContentLocalizableStringId).isEqualTo(fieldContentLocalizableStringId)
                assertThat(this.productToken).isEqualTo(productToken)
                // the product won't exist if the product information is sync'd before the product
                assertThat(this.localizedData).hasSize(localizedData.size)
                assertThat(this.localizedData).allMatch { dbData ->
                    val eventData = localizedData.single { it.localeKey == dbData.localeKey }
                    val dbTranslation = dbData.fieldContentTranslation.toTranslation()
                    val eventTranslation = eventData.fieldContentTranslation

                    eventData.localeKey == dbData.localeKey
                        && dbTranslation == eventTranslation
                }

                val product = this.product
                if (product != null) {
                    assertThat(product.token).isEqualTo(productToken)
                    assertThat(product.brandToken).isEqualTo(brandToken)
                }
            }

            // if the product exists, try to walk the relation from product -> product information
            val dbProduct = ProductQueries.findByTokenOrNull(session, productToken)
            if (dbProduct != null) {
                val dbProductInformationFromDbProduct = dbProduct.getProductInformation().single()
                with(dbProductInformationFromDbProduct) {
                    assertThat(this.fieldContent).isEqualTo(fieldContent)
                    assertThat(this.localizedData).hasSize(localizedData.size)
                }
            }
        }
    }
}
