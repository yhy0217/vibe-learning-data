package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.updateTaxonomyAttribute
import com.faire.products.taxonomy.updateTaxonomyAttributeLocalizedData
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.taxonomy.TaxonomyAttributeEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class TaxonomyAttributeEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `upserting taxonomy attributes replicate correctly`() {
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            name = "Flavour",
            slug = "ta-flavour",
            dataSource = DataSource.BRAND,
            isFilterable = true,
            maxNumberOfValues = 99L,
            valueUpperLimit = 10000L,
            valueLowerLimit = -99999L,
            numberOfFractionalDigits = 100,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            brandTooltipMessage = "Flavour (for boots)",
            displayOnProductPage = true,
            displayAsPill = true,
            supportedTargets = TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY,
            productVariationType = ProductVariationType.LANGUAGE,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttribute.token)
            with(dbAttribute) {
                assertThat(name).isEqualTo("Flavour")
                assertThat(slug.id).isEqualTo("ta-flavour")
                assertThat(dataSource).isEqualTo(DataSource.BRAND)
                assertThat(isFilterable).isTrue()
                assertThat(maxNumberOfValues).isEqualTo(99L)
                assertThat(valueUpperLimit).isEqualTo(10000L)
                assertThat(valueLowerLimit).isEqualTo(-99999L)
                assertThat(numberOfFractionalDigits).isEqualTo(100)
                assertThat(type).isEqualTo(TaxonomyAttributeType.SELECT_CONSTRAINED_STRING)
                assertThat(brandTooltipMessage).isEqualTo("Flavour (for boots)")
                assertThat(displayOnProductPage).isTrue()
                assertThat(displayAsPill).isTrue()
                assertThat(deleted).isFalse()
                assertThat(supportedTargets).isEqualTo(TaxonomyAttribute.SupportedTargets.PRODUCT_VARIANT_ONLY)
                assertThat(productVariationType).isEqualTo(ProductVariationType.LANGUAGE)
            }
        }

        serviceEventFixture.updateTaxonomyAttribute(taxonomyAttribute.token) { event: TaxonomyAttributeEvent ->
            event.copy(
                name = "Flavour (unexpectedly low market adoption?)",
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttribute.token)
            with(dbAttribute) {
                assertThat(name).isEqualTo("Flavour (unexpectedly low market adoption?)")
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `taxonomy attribute localized data can sync independently from taxonomy attribute`() {
        val token = tokenGenerator.generateToken<TAXONOMY_ATTRIBUTE>(TokenType.TAXONOMY_ATTRIBUTE)
        val localizedData = serviceEventFixture.createTaxonomyAttributeLocalizedData(
            token = token,
            nameTranslation = Translation.userProvided("name-tr"),
            tooltipTranslation = Translation.userProvided("tooltip-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByTokenOrNull(session, token)
            assertThat(dbAttribute).isNull()

            val dbLocalizedData = TaxonomyAttributeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.ENGLISH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.nameTranslation?.toTranslation())
                .isEqualTo(localizedData.nameTranslation)
        }

        // Now associate,
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttribute(
            token = token,
            name = "Flavour",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, taxonomyAttribute.token)
            assertThat(dbAttribute.localizedData).singleElement().satisfies { dbLocalizedData ->
                assertThat(dbLocalizedData).isNotNull()
                assertThat(dbLocalizedData!!.nameTranslation?.toTranslation())
                    .isEqualTo(localizedData.nameTranslation)
            }
        }
    }

    @Test
    fun `upsert taxonomy attribute localized data`() {
        val token = tokenGenerator.generateToken<TAXONOMY_ATTRIBUTE>(TokenType.TAXONOMY_ATTRIBUTE)
        val localizedData = serviceEventFixture.createTaxonomyAttributeLocalizedData(
            token = token,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation("name-tr", Translation.State.PENDING, TranslationSource.AMAZON),
            tooltipTranslation = Translation.userProvided("tooltip-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByTokenOrNull(session, token)
            assertThat(dbAttribute).isNull()

            val dbLocalizedData = TaxonomyAttributeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.nameTranslation?.toTranslation())
                .isEqualTo(localizedData.nameTranslation)
            assertThat(dbLocalizedData.brandTooltipMessageTranslation?.toTranslation())
                .isEqualTo(localizedData.brandTooltipMessageTranslation)
        }

        val updated = serviceEventFixture.updateTaxonomyAttributeLocalizedData(token, LocaleKey.FRENCH) { event ->
            event.copy(
                nameTranslation = event.nameTranslation.copy(text = "new-name-tr"),
                brandTooltipMessageTranslation = event.brandTooltipMessageTranslation!!.copy(text = "new-tooltip-tr"),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbLocalizedData = TaxonomyAttributeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )

            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.nameTranslation?.toTranslation())
                .isEqualTo(updated.nameTranslation)
            assertThat(dbLocalizedData.brandTooltipMessageTranslation?.toTranslation())
                .isEqualTo(updated.brandTooltipMessageTranslation)
        }
    }
}
