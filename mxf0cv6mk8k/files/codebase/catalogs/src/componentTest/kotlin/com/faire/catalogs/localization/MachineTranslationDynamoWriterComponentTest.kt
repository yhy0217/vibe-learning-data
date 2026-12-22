package com.faire.catalogs.localization

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric
import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric.DropReason
import com.faire.catalogs.localization.service.metrics.MachineTranslationDynamoWriteRequestDroppedMetric.Labels
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.localization.LocaleKey
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.product.ProductBuilder
import com.faire.translator.WriteTranslationForLocaleResponse.WriteTranslationForLocaleResponseItem
import com.faire.translator.client.FakeTranslatorClient
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatExceptionOfType
import org.hibernate.proxy.HibernateProxy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val ENTITY_VERSION = 50L
private const val PRODUCT_NAME = "DynamoWriterTestProduct"

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class MachineTranslationDynamoWriterComponentTest {

    @MiskTestModule
    val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var translationRequestService: TranslationRequestService

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    @Inject
    private lateinit var unsafeTransactor: UnsafeTransactor

    @Inject
    private lateinit var writer: MachineTranslationDynamoWriter

    @Test
    fun `buildDynamoWriteRequest uses the result text and source with the entity version`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)
        setProductVersion(productToken, ENTITY_VERSION)

        val request = buildFrenchNameRequest(PRODUCT_NAME, frenchNameFieldIdentifier(productToken))!!

        with(request) {
            assertThat(locale).isEqualTo(LocaleKey.FRENCH)
            assertThat(text).isEqualTo(frenchTranslationOf(PRODUCT_NAME))
            assertThat(source).isEqualTo(TranslationSource.FAKE)
            assertThat(version).isEqualTo(ENTITY_VERSION)
        }
    }

    @Test
    fun `buildDynamoWriteRequest resolves a product whose translation is keyed by id`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)

        assertThat(buildFrenchNameRequest(PRODUCT_NAME, keyFrenchNameTranslationById(productToken))).isNotNull()
    }

    @Test
    fun `buildDynamoWriteRequest builds a request for a product loaded as a Hibernate proxy`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)
        setProductVersion(productToken, ENTITY_VERSION)
        val result = frenchNameResult(PRODUCT_NAME, frenchNameFieldIdentifier(productToken))

        val request = transactor.callPrimaryReadOnly { session ->
            assertThat(session.load(DbCatalogProduct::class.java, productToken)).isInstanceOf(HibernateProxy::class.java)
            writer.buildDynamoWriteRequest(session, result)
        }!!

        with(request) {
            assertThat(text).isEqualTo(frenchTranslationOf(PRODUCT_NAME))
            assertThat(version).isEqualTo(ENTITY_VERSION)
        }
        MetricAssert.assertThatMetric(MachineTranslationDynamoWriteRequestDroppedMetric)
            .withLabels(Labels.REASON withValue DropReason.MISSING_LOCALIZABLE_STRING_ID)
            .recordedNoMetrics()
    }

    @Test
    fun `buildDynamoWriteRequest records no dropped request when a request is built`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)

        assertThat(buildFrenchNameRequest(PRODUCT_NAME, frenchNameFieldIdentifier(productToken))).isNotNull()
        DropReason.entries.forEach { reason ->
            MetricAssert.assertThatMetric(MachineTranslationDynamoWriteRequestDroppedMetric)
                .withLabels(Labels.REASON withValue reason)
                .recordedNoMetrics()
        }
    }

    @Test
    fun `buildDynamoWriteRequest records an unparseable field identifier`() {
        assertDropped("products", DropReason.UNPARSEABLE_FIELD_IDENTIFIER)
    }

    @Test
    fun `buildDynamoWriteRequest records an unknown localizable field`() {
        assertDropped("products.not_a_column.p_123", DropReason.UNKNOWN_LOCALIZABLE_FIELD)
    }

    @Test
    fun `buildDynamoWriteRequest records an entity table this service does not own`() {
        assertDropped("brands.description.b_123", DropReason.UNKNOWN_ENTITY_TABLE)
    }

    @Test
    fun `buildDynamoWriteRequest records an entity that does not exist`() {
        assertDropped("products.name.p_doesnotexist", DropReason.ENTITY_NOT_FOUND)
    }

    @Test
    fun `buildDynamoWriteRequest records an entity without a localizable string id for the field`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            session.unsafeCreateQuery<Unit>(
                "UPDATE DbCatalogProduct SET nameLocalizableStringId = null WHERE token = :token",
            )
                .setParameter("token", productToken)
                .executeUpdate()
        }

        assertDropped(fieldIdentifier, DropReason.MISSING_LOCALIZABLE_STRING_ID)
    }

    @Test
    fun `writeToDynamoWithRetry sends every request in one call`() {
        val productNames = listOf("$PRODUCT_NAME 1", "$PRODUCT_NAME 2")
        val requests = productNames.map { name ->
            buildFrenchNameRequest(name, frenchNameFieldIdentifier(buildEnglishProduct(name)))!!
        }
        translatorClient.clear()

        writer.writeToDynamoWithRetry(requests)

        assertThat(translatorClient.writeTranslationForLocaleProtoRequests.single().requestItems.map { it.text })
            .containsExactlyElementsOf(productNames.map(::frenchTranslationOf))
    }

    @Test
    fun `writeToDynamoWithRetry retries a write that FAILED`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)
        val request = buildFrenchNameRequest(PRODUCT_NAME, frenchNameFieldIdentifier(productToken))!!
        translatorClient.clear()
        translatorClient.overrideNextWriteTranslationForLocaleStatus(WriteTranslationForLocaleResponseItem.Status.FAILED)

        writer.writeToDynamoWithRetry(listOf(request))

        assertThat(translatorClient.writeTranslationForLocaleProtoRequests).hasSize(2)
        assertThat(TestErrorAppender.messages).isEmpty()
    }

    @Test
    fun `writeToDynamoWithRetry reports the unwritten requests with the cause when the translator call throws`() {
        val productToken = buildEnglishProduct(PRODUCT_NAME)
        val request = buildFrenchNameRequest(PRODUCT_NAME, frenchNameFieldIdentifier(productToken))!!
        val translatorFailure = IllegalStateException("translator unavailable")
        translatorClient.clear()
        translatorClient.failWriteTranslationForLocaleRequests(translatorFailure)

        assertThatExceptionOfType(MachineTranslationDynamoWriter.DynamoWriteFailedException::class.java)
            .isThrownBy { writer.writeToDynamoWithRetry(listOf(request)) }
            .satisfies({ exception ->
                assertThat(exception.failed).containsExactly(request)
                assertThat(exception.cause).isSameAs(translatorFailure)
            })
    }

    private fun assertDropped(fieldIdentifier: String, reason: DropReason) {
        assertThat(buildFrenchNameRequest(PRODUCT_NAME, fieldIdentifier)).isNull()
        MetricAssert.assertThatMetric(MachineTranslationDynamoWriteRequestDroppedMetric)
            .withLabels(Labels.REASON withValue reason)
            .hasCountOf(1)
    }

    private fun buildFrenchNameRequest(
        productName: String,
        fieldIdentifier: String,
    ): WriteTranslationForLocaleRequestData? {
        val result = frenchNameResult(productName, fieldIdentifier)
        return transactor.callPrimaryReadOnly { session -> writer.buildDynamoWriteRequest(session, result) }
    }

    private fun frenchNameResult(productName: String, fieldIdentifier: String): MachineTranslationResult {
        return MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = productName,
            translation = frenchTranslationOf(productName),
            fieldIdentifier = fieldIdentifier,
            translationSource = TranslationSource.FAKE,
        )
    }

    private fun frenchTranslationOf(productName: String): String = "fr:$productName"

    private fun buildEnglishProduct(productName: String): Token<PRODUCT> {
        return productBuilderProvider.get()
            .setName(productName)
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brandBuilderProvider.get().build())
            .token!!
            .toToken()
    }

    private fun frenchNameFieldIdentifier(productToken: Token<PRODUCT>): String {
        return transactor.callPrimaryReadOnly { session ->
            val nameTranslation = ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.FRENCH)!!
                .nameTranslation
            translationRequestService.generateFieldIdentifier(session, nameTranslation)
        }
    }

    private fun setProductVersion(productToken: Token<PRODUCT>, version: Long) {
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            session.unsafeCreateQuery<Unit>("UPDATE DbCatalogProduct SET version = :version WHERE token = :token")
                .setParameter("version", version)
                .setParameter("token", productToken)
                .executeUpdate()
        }
    }

    private fun keyFrenchNameTranslationById(productToken: Token<PRODUCT>): String {
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            session.unsafeCreateQuery<Unit>(
                """
                UPDATE DbCatalogTranslation
                SET localizableEntityToken = null, localizableEntityId = :entityId
                WHERE localizableEntityToken = :token
                """.trimIndent(),
            )
                .setParameter("token", dbProduct.token)
                .setParameter("entityId", dbProduct.id)
                .executeUpdate()
        }
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        assertThat(fieldIdentifier).doesNotContain(productToken.toString())
        return fieldIdentifier
    }
}
