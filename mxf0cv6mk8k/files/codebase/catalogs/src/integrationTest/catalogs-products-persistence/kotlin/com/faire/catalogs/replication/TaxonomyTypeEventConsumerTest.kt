package com.faire.catalogs.replication

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.products.taxonomy.updateTaxonomyType
import com.faire.products.taxonomy.updateTaxonomyTypeLocalizedData
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class TaxonomyTypeEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `product taxonomy types relationships are replicated correctly`() {
        val taxonomyTypeToken = tokenGenerator.generateToken<TAXONOMY_TYPE>(TAXONOMY_TYPE)
        val brand = serviceEventFixture.createBrand()

        serviceEventFixture.createTaxonomyType(
            token = taxonomyTypeToken,
            name = "ONE",
            groupName = "group name",
            deleted = false,
        )

        val originalProduct = productBuilderProvider.get()
            .setTaxonomyType(TaxonomyType(token = taxonomyTypeToken.id))
            .build(brand)
        val originalProductToken = originalProduct.token!!.toToken<PRODUCT>()

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyTypeToken)
            with(dbTaxonomyType) {
                assertThat(name).isEqualTo("ONE")
                assertThat(groupName).isEqualTo("group name")
                assertThat(deleted).isFalse()
            }

            with(ProductQueries.findByToken(session, originalProductToken)) {
                assertThat(this.taxonomyType).isEqualTo(dbTaxonomyType)
                assertThat(this.taxonomyTypeToken).isEqualTo(taxonomyTypeToken)
            }
        }

        val otherTaxonomyType = serviceEventFixture.createTaxonomyType(
            name = "TWO",
            groupName = "group name",
            deleted = false,
        )

        val brandUser = brandUserTesterFactory.signUp(brand)
        brandUser.updateProduct(
            product = originalProduct.toBrandProductUpdate().copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::taxonomyType).build(),
                taxonomyType = TaxonomyType(token = otherTaxonomyType.token.id),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, otherTaxonomyType.token)
            with(dbTaxonomyType) {
                assertThat(name).isEqualTo("TWO")
                assertThat(groupName).isEqualTo("group name")
                assertThat(deleted).isFalse()
            }

            with(ProductQueries.findByToken(session, originalProductToken)) {
                assertThat(this.taxonomyTypeToken).isEqualTo(otherTaxonomyType.token)
                assertThat(this.taxonomyType).isEqualTo(dbTaxonomyType)
            }
        }
    }

    @Test
    fun `upserting taxonomy types replicate correctly`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = "ONE",
            groupName = "group name",
            deleted = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyType.token)
            with(dbTaxonomyType) {
                assertThat(name).isEqualTo("ONE")
                assertThat(groupName).isEqualTo("group name")
                assertThat(deleted).isFalse()
            }
        }

        serviceEventFixture.updateTaxonomyType(taxonomyType.token) { event ->
            event.copy(
                groupName = "other group name",
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyType.token)
            with(dbTaxonomyType) {
                assertThat(name).isEqualTo("ONE")
                assertThat(groupName).isEqualTo("other group name")
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `taxonomy type localized data can sync independently from taxonomy type`() {
        val taxonomyTypeToken = tokenGenerator.generateToken<TAXONOMY_TYPE>(TAXONOMY_TYPE)
        val taxonomyTypeLocalizedData = serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = taxonomyTypeToken,
            nameTranslation = Translation.userProvided("name-tr"),
            groupNameTranslation = Translation.userProvided("groupName-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByTokenOrNull(session, taxonomyTypeToken)
            assertThat(dbTaxonomyType).isNull()

            val dbLocalizedData = TaxonomyTypeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = taxonomyTypeToken,
                localeKey = LocaleKey.ENGLISH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.nameTranslation?.toTranslation())
                .isEqualTo(taxonomyTypeLocalizedData.nameTranslation)
        }

        // Now associate,
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            token = taxonomyTypeToken,
            name = "ONE",
            groupName = "group name",
            deleted = false,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByToken(session, taxonomyType.token)
            assertThat(dbTaxonomyType.localizedData).singleElement().satisfies { dbLocalizedData ->
                assertThat(dbLocalizedData).isNotNull()
                assertThat(dbLocalizedData!!.nameTranslation?.toTranslation())
                    .isEqualTo(taxonomyTypeLocalizedData.nameTranslation)
            }
        }
    }

    @Test
    fun `upsert taxonomy type localized data`() {
        val taxonomyTypeToken = tokenGenerator.generateToken<TAXONOMY_TYPE>(TAXONOMY_TYPE)
        val taxonomyTypeLocalizedData = serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = taxonomyTypeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation("name-tr", Translation.State.PENDING, TranslationSource.AMAZON),
            groupNameTranslation = Translation.userProvided("groupName-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.findByTokenOrNull(session, taxonomyTypeToken)
            assertThat(dbTaxonomyType).isNull()

            val dbLocalizedData = TaxonomyTypeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = taxonomyTypeToken,
                localeKey = LocaleKey.FRENCH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.nameTranslation?.toTranslation())
                .isEqualTo(taxonomyTypeLocalizedData.nameTranslation)
            assertThat(dbLocalizedData.groupNameTranslation?.toTranslation())
                .isEqualTo(taxonomyTypeLocalizedData.groupNameTranslation)
            assertThat(dbLocalizedData.cleanNameTranslation?.toTranslation())
                .isNull()
        }

        val updated =
            serviceEventFixture.updateTaxonomyTypeLocalizedData(taxonomyTypeToken, LocaleKey.FRENCH) { event ->
                event.copy(
                    nameTranslation = event.nameTranslation.copy(text = "new-name-tr"),
                    groupNameTranslation = event.groupNameTranslation.copy(text = "new-group-name-tr"),
                    cleanNameTranslation = event.nameTranslation.copy(text = "clean-name-tr"),
                )
            }

        transactor.callPrimaryReadOnly { session ->
            val dbLocalizedData = TaxonomyTypeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = taxonomyTypeToken,
                localeKey = LocaleKey.FRENCH,
            )

            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.nameTranslation?.toTranslation())
                .isEqualTo(updated.nameTranslation)
            assertThat(dbLocalizedData.groupNameTranslation?.toTranslation())
                .isEqualTo(updated.groupNameTranslation)
            assertThat(dbLocalizedData.cleanNameTranslation?.toTranslation())
                .isNotNull()
                .isEqualTo(updated.cleanNameTranslation)
        }
    }
}
