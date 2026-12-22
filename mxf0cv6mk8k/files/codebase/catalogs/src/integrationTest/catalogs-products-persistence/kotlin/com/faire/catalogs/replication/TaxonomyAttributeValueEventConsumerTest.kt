package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.updateTaxonomyAttributeValue
import com.faire.products.taxonomy.updateTaxonomyAttributeValueLocalizedData
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class TaxonomyAttributeValueEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `upserting taxonomy attribute values replicate correctly`() {
        val taxonomyAttributeValue = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Spicy",
            slug = "tv-flavour-spicy",
            attributeToken = tokenGenerator.generateToken(TokenType.TAXONOMY_ATTRIBUTE),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, taxonomyAttributeValue.token)
            with(dbAttributeValue) {
                assertThat(value).isEqualTo("Spicy")
                assertThat(slug.id).isEqualTo("tv-flavour-spicy")
                assertThat(taxonomyAttributeToken).isEqualTo(taxonomyAttributeValue.taxonomyAttributeToken)
                assertThat(deleted).isFalse()
            }
        }

        serviceEventFixture.updateTaxonomyAttributeValue(taxonomyAttributeValue.token) { event ->
            event.copy(
                value = "Spicy (why does no one want spicy boots?)",
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, taxonomyAttributeValue.token)
            with(dbAttributeValue) {
                assertThat(value).isEqualTo("Spicy (why does no one want spicy boots?)")
                assertThat(deleted).isTrue()
            }
        }
    }

    @Test
    fun `taxonomy attribute value localized data can sync independently from taxonomy attribute value`() {
        val token = tokenGenerator.generateToken<TAXONOMY_ATTRIBUTE_VALUE>(TokenType.TAXONOMY_ATTRIBUTE)
        val localizedData = serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = token,
            valueTranslation = Translation.userProvided("value-tr"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByTokenOrNull(session, token)
            assertThat(dbAttributeValue).isNull()

            val dbLocalizedData = TaxonomyAttributeValueQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.ENGLISH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.valueTranslation?.toTranslation())
                .isEqualTo(localizedData.valueTranslation)
        }

        // Now associate,
        val taxonomyAttribute = serviceEventFixture.createTaxonomyAttributeValue(
            token = token,
            value = "Spicy",
            attributeToken = tokenGenerator.generateToken(TokenType.TAXONOMY_ATTRIBUTE),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeValueQueries.findByToken(session, taxonomyAttribute.token)
            assertThat(dbAttribute.localizedData).singleElement().satisfies { dbLocalizedData ->
                assertThat(dbLocalizedData).isNotNull()
                assertThat(dbLocalizedData!!.valueTranslation?.toTranslation())
                    .isEqualTo(localizedData.valueTranslation)
            }
        }
    }

    @Test
    fun `taxonomy attribute value can sync independently from taxonomy attribute`() {
        val attributeToken = tokenGenerator.generateToken<TAXONOMY_ATTRIBUTE>(TokenType.TAXONOMY_ATTRIBUTE)
        val spicyValue = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Spicy",
            slug = "tv-flavour-spicy",
            attributeToken = attributeToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, spicyValue.token)
            with(dbAttributeValue) {
                assertThat(value).isEqualTo("Spicy")
                assertThat(slug.id).isEqualTo("tv-flavour-spicy")
                assertThat(taxonomyAttributeToken).isEqualTo(spicyValue.taxonomyAttributeToken)
                assertThat(deleted).isFalse()
            }
            assertThat(TaxonomyAttributeQueries.findByTokenOrNull(session, attributeToken)).isNull()
        }

        serviceEventFixture.createTaxonomyAttribute(
            token = attributeToken,
            name = "Flavor",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)

            assertThat(dbAttribute.attributeValues.single().token).isEqualTo(spicyValue.token)
        }

        val cheesyValue = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cheesy",
            slug = "tv-flavour-cheesy",
            attributeToken = attributeToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttribute = TaxonomyAttributeQueries.findByToken(session, attributeToken)

            assertThat(dbAttribute.attributeValues.map { it.token })
                .containsExactlyInAnyOrder(spicyValue.token, cheesyValue.token)
        }
    }

    @Test
    fun `upsert taxonomy attribute value localized data`() {
        val token = tokenGenerator.generateToken<TAXONOMY_ATTRIBUTE_VALUE>(TokenType.TAXONOMY_ATTRIBUTE_VALUE)
        val localizedData = serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = token,
            localeKey = LocaleKey.FRENCH,
            valueTranslation = Translation("value-tr", Translation.State.PENDING, TranslationSource.AMAZON),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbAttributeValue = TaxonomyAttributeValueQueries.findByTokenOrNull(session, token)
            assertThat(dbAttributeValue).isNull()

            val dbLocalizedData = TaxonomyAttributeValueQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )
            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.valueTranslation?.toTranslation())
                .isEqualTo(localizedData.valueTranslation)
        }

        val updated = serviceEventFixture.updateTaxonomyAttributeValueLocalizedData(token, LocaleKey.FRENCH) { event ->
            event.copy(
                valueTranslation = event.valueTranslation.copy(text = "new-value-tr"),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbLocalizedData = TaxonomyAttributeValueQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                token = token,
                localeKey = LocaleKey.FRENCH,
            )

            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.localeKey).isEqualTo(LocaleKey.FRENCH)
            assertThat(dbLocalizedData.valueTranslation?.toTranslation())
                .isEqualTo(updated.valueTranslation)
        }
    }
}
