package com.faire.catalogs.localization

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.localization.jobs.BatchProcessMachineTranslationResultsJob
import com.faire.catalogs.localization.jobs.MachineTranslatedFieldJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityId
import com.faire.localization.LocalizableEntityIdentifier
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.Translation
import com.faire.localization.TranslationSource
import com.faire.localization.prefixWithLocale
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.settings.LocalizationSetting.DEFAULT_MACHINE_TRANSLATION_SOURCE
import com.faire.settings.LocalizationSetting.ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.translator.WriteTranslationForLocaleRequest.WriteTranslationForLocaleRequestItem
import com.faire.translator.WriteTranslationForLocaleResponse.WriteTranslationForLocaleResponseItem
import com.faire.translator.client.FakeTranslatorClient
import com.faire.translator.client.MachineTranslationResult
import com.faire.translator.client.jobs.BumpEntityVersionJob
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.faire.translator.client.machine_translations.TranslationRequestService
import com.faire.translator.client.machine_translations.TranslationToRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class BatchProcessMachineTranslationResultsJobHandlerComponentTest {

    @MiskTestModule
    val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dynamoJobHandler: WriteMachineTranslationToDynamoJobHandler

    @Inject
    private lateinit var jobHandler: BatchProcessMachineTranslationResultsJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var unsafeTransactor: UnsafeTransactor

    @Inject
    private lateinit var translationRequestService: TranslationRequestService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var translatorClient: FakeTranslatorClient

    private val defaultTranslationSource by lazy {
        settings.get(DEFAULT_MACHINE_TRANSLATION_SOURCE)
    }

    @Test
    fun `handle applies machine translation when localizable entity is keyed by id`() {
        assertHandleAppliesTranslation(identifierType = "id")
    }

    @Test
    fun `handle applies machine translation when localizable entity is keyed by token`() {
        assertHandleAppliesTranslation(identifierType = "token")
    }

    private fun assertHandleAppliesTranslation(identifierType: String) {
        val (entityId, identifier) = transactor.callPrimary { session ->
            val entity = DbCatalogTestLocalizableEntity.create(session, "foo")
            entity.id to entity.getIdentifier(identifierType)
        }

        if (identifierType == "token") {
            convertTestEntityTranslationsToUseToken(entityId)
        }

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "test_localizable_entities.first_string.${identifier.asFieldIdentifier()}",
            translationSource = TranslationSource.FAKE,
        )

        jobPublisher.clearJobs<BumpEntityVersionJob>()
        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(machineTranslationResult)))

        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).hasSize(1)

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = fetchLocalizableEntity(session, identifier)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.FRENCH)!!.firstStringTranslation) {
                assertThat(text).isEqualTo("fr:foo")
                assertThat(source).isEqualTo(TranslationSource.FAKE)
                assertThat(state).isEqualTo(Translation.State.TRANSLATED)
            }
        }
    }

    @Test
    fun `handle logs error when translation row is missing for strict tables`() {
        val id = transactor.callPrimary { session ->
            val entity = DbCatalogTestLocalizableEntity.create(session, "foo")
            entity.id
        }

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "pt:foo",
            fieldIdentifier = "test_localizable_entities.first_string_wrong.1",
            translationSource = TranslationSource.FAKE,
        )

        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(machineTranslationResult)))

        assertThat(TestErrorAppender.takeLastMessage()).contains("Target translation not found")

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = session.load(id)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.FRENCH)!!.firstStringTranslation) {
                assertThat(text).isEqualTo("foo")
                assertThat(source).isEqualTo(defaultTranslationSource)
                assertThat(state).isEqualTo(Translation.State.PENDING)
            }
        }
    }

    @Test
    fun `handle does not log error for acceptable missing translation tables`() {
        val productVariationMapEntryMachineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "product_variation_map_entries.name.1",
            translationSource = TranslationSource.FAKE,
        )

        TestErrorAppender.reset()
        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(productVariationMapEntryMachineTranslationResult)))
        assertThat(TestErrorAppender.messages).isEmpty()

        val productVariationMapEntryValueMachineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "product_variation_map_entry_values.value.1",
            translationSource = TranslationSource.FAKE,
        )

        TestErrorAppender.reset()
        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(productVariationMapEntryValueMachineTranslationResult)))
        assertThat(TestErrorAppender.messages).isEmpty()
    }

    @Test
    fun `handle logs error when field identifier cannot be parsed`() {
        val id = transactor.callPrimary { session ->
            val entity = DbCatalogTestLocalizableEntity.create(session, "foo")
            entity.id
        }

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "test_localizable_entities",
            translationSource = TranslationSource.FAKE,
        )

        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(machineTranslationResult)))

        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Could not parse fieldIdentifier test_localizable_entities")

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = session.load(id)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.FRENCH)!!.firstStringTranslation) {
                assertThat(text).isEqualTo("foo")
                assertThat(source).isEqualTo(defaultTranslationSource)
                assertThat(state).isEqualTo(Translation.State.PENDING)
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle skips override target without user source translation`() {
        val id = transactor.callPrimary { session ->
            DbCatalogTestLocalizableEntity.create(
                session = session,
                firstString = DbCatalogTestLocalizableEntity.TextParameter.FromUser("translate1"),
                secondString = DbCatalogTestLocalizableEntity.TextParameter.AsOverride("translate2"),
            ).id
        }

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.ENGLISH,
            targetLocaleKey = LocaleKey.FRENCH,
            sourceContent = "foo",
            translation = "fr:foo",
            fieldIdentifier = "test_localizable_entities.second_string.$id",
            translationSource = TranslationSource.FAKE,
        )

        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(machineTranslationResult)))

        assertThat(TestWarningAppender.takeLastMessage()).isEqualTo("Source translation not found")

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = session.load(id)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.FRENCH)!!.secondStringTranslation!!) {
                assertThat(text).isEqualTo("translate2")
                assertThat(source).isEqualTo(defaultTranslationSource)
                assertThat(state).isEqualTo(Translation.State.PENDING)
            }
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle skips when target is user-owned source content`() {
        val id = transactor.callPrimary { session ->
            val entity = DbCatalogTestLocalizableEntity.create(session, "foo")
            entity.id
        }

        val machineTranslationResult = MachineTranslationResult(
            sourceLocaleKey = LocaleKey.FRENCH,
            targetLocaleKey = LocaleKey.ENGLISH,
            sourceContent = "fr:foo",
            translation = "foo",
            fieldIdentifier = "test_localizable_entities.first_string.$id",
            translationSource = TranslationSource.FAKE,
        )

        jobHandler.handle(BatchProcessMachineTranslationResultsJob(listOf(machineTranslationResult)))

        assertThat(TestWarningAppender.takeLastMessage()).isEqualTo("Attempted to overwrite source content")

        transactor.callPrimary { session ->
            val dbTestLocalizableEntity = session.load(id)
            with(dbTestLocalizableEntity.getDataForLocale(LocaleKey.ENGLISH)!!.firstStringTranslation) {
                assertThat(text).isEqualTo("foo")
                assertThat(source).isEqualTo(TranslationSource.USER)
                assertThat(state).isEqualTo(Translation.State.TRANSLATED)
            }
        }
    }

    @Test
    fun `editing the source before the first result returns requests a version the translator has not seen`() {
        val originalName = "StuckFieldTestProduct"
        val editedName = "Edited $originalName"
        val productToken = buildEnglishProduct(originalName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        val firstRequests = takeFrenchNameRequests(fieldIdentifier)
        assertThat(firstRequests.map { it.sourceContent }).containsOnly(originalName)

        setEnglishName(productToken, editedName)

        val editRequests = takeFrenchNameRequests(fieldIdentifier)
        assertThat(editRequests.map { it.sourceContent }).containsOnly(editedName)
        assertThat(editRequests.map { it.translationVersion })
            .doesNotContainAnyElementsOf(firstRequests.map { it.translationVersion })
    }

    @Test
    fun `a second edit after the first edit's result is applied requests a higher version`() {
        val originalName = "TwiceEditedTestProduct"
        val firstEditName = "First edit $originalName"
        val secondEditName = "Second edit $originalName"
        val productToken = buildEnglishProduct(originalName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        takeFrenchNameRequests(fieldIdentifier)

        setEnglishName(productToken, firstEditName)
        val firstEditRequest = takeFrenchNameRequests(fieldIdentifier).single()
        handleFrenchNameResult(firstEditName, fieldIdentifier)
        assertFrenchNameTranslation(productToken, "fr:$firstEditName", TranslationSource.FAKE)

        setEnglishName(productToken, secondEditName)

        val secondEditRequest = takeFrenchNameRequests(fieldIdentifier).single()
        assertThat(secondEditRequest.sourceContent).isEqualTo(secondEditName)
        assertThat(secondEditRequest.translationVersion).isGreaterThan(firstEditRequest.translationVersion)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `handle skips a result whose source content changed since it was requested`() {
        val productName = "EditedSourceTestProduct"
        val productToken = buildEnglishProduct(productName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        val frenchNameBefore = frenchNameTranslation(productToken)
        jobPublisher.clearJobs<BumpEntityVersionJob>()

        jobHandler.handle(
            BatchProcessMachineTranslationResultsJob(
                listOf(
                    MachineTranslationResult(
                        sourceLocaleKey = LocaleKey.ENGLISH,
                        targetLocaleKey = LocaleKey.FRENCH,
                        sourceContent = "Previous $productName",
                        translation = "fr:Previous $productName",
                        fieldIdentifier = fieldIdentifier,
                        translationSource = TranslationSource.FAKE,
                    ),
                ),
            ),
        )

        assertThat(TestWarningAppender.takeLastMessage())
            .isEqualTo("Source content changed since translation was requested")
        assertThat(frenchNameTranslation(productToken)).isEqualTo(frenchNameBefore)
        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).isEmpty()
    }

    @Test
    fun `handle applies a result whose source content differs only by SQS-illegal characters`() {
        val productName = "Sanitized\uFFFESourceTestProduct"
        val productToken = buildEnglishProduct(productName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)

        jobHandler.handle(
            BatchProcessMachineTranslationResultsJob(
                listOf(
                    MachineTranslationResult(
                        sourceLocaleKey = LocaleKey.ENGLISH,
                        targetLocaleKey = LocaleKey.FRENCH,
                        sourceContent = "SanitizedSourceTestProduct",
                        translation = "fr:SanitizedSourceTestProduct",
                        fieldIdentifier = fieldIdentifier,
                        translationSource = TranslationSource.FAKE,
                    ),
                ),
            ),
        )

        assertThat(frenchNameTranslation(productToken).text).isEqualTo("fr:SanitizedSourceTestProduct")
    }

    @Test
    fun `handle rejects an Amazon result over a GPT translation`() {
        val productName = "AmazonOverGptTestProduct"
        val productToken = buildEnglishProduct(productName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        setFrenchNameTranslation(productToken, "gpt:$productName", TranslationSource.GPT5_MINI)
        jobPublisher.clearJobs<BumpEntityVersionJob>()

        handleFrenchNameResult(productName, fieldIdentifier, TranslationSource.AMAZON)

        assertFrenchNameTranslation(productToken, "gpt:$productName", TranslationSource.GPT5_MINI)
        assertThat(jobPublisher.takePublishedJobs<BumpEntityVersionJob>()).isEmpty()
    }

    @Test
    fun `handle applies an Amazon result over an outdated GPT translation`() {
        for (state in Translation.State.UNTRANSLATED_STATES) {
            val productName = "AmazonOverOutdatedGpt${state}TestProduct"
            val productToken = buildEnglishProduct(productName)
            val fieldIdentifier = frenchNameFieldIdentifier(productToken)
            setFrenchNameTranslation(productToken, "gpt:$productName", TranslationSource.GPT5_MINI, state)

            handleFrenchNameResult(productName, fieldIdentifier, TranslationSource.AMAZON)

            assertFrenchNameTranslation(productToken, "fr:$productName", TranslationSource.AMAZON)
        }
    }

    @Test
    fun `handle applies a GPT result over an Amazon translation`() {
        val productName = "GptOverAmazonTestProduct"
        val productToken = buildEnglishProduct(productName)
        val fieldIdentifier = frenchNameFieldIdentifier(productToken)
        setFrenchNameTranslation(productToken, "amazon:$productName", TranslationSource.AMAZON)

        handleFrenchNameResult(productName, fieldIdentifier, TranslationSource.GPT5_MINI)

        assertFrenchNameTranslation(productToken, "fr:$productName", TranslationSource.GPT5_MINI)
    }

    @Test
    fun `handle leaves user and override translations untouched for Amazon and GPT results`() {
        for (protectedSource in listOf(TranslationSource.USER, TranslationSource.OVERRIDE)) {
            for (incomingSource in listOf(TranslationSource.AMAZON, TranslationSource.GPT5_MINI)) {
                val productName = "Protected${protectedSource}By${incomingSource}TestProduct"
                val productToken = buildEnglishProduct(productName)
                val fieldIdentifier = frenchNameFieldIdentifier(productToken)
                setFrenchNameTranslation(productToken, "protected:$productName", protectedSource)

                handleFrenchNameResult(productName, fieldIdentifier, incomingSource)

                assertFrenchNameTranslation(productToken, "protected:$productName", protectedSource)
            }
        }
    }

    @Test
    fun `handle publishes MachineTranslatedFieldJob for each product in batch`() {
        val product1 = productBuilderProvider.get()
            .setName("Product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brandBuilderProvider.get().build())

        val product2 = productBuilderProvider.get()
            .setName("Product")
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brandBuilderProvider.get().build())

        val fieldIdentifier1 = convertProductTranslationsToUseTokenInsteadOfId(product1.token!!.toToken())

        val fieldIdentifier2 = transactor.callPrimary { session ->
            val dbProduct2 = ProductQueries.findByToken(session, product2.token!!.toToken())

            val dbProduct2Translation = dbProduct2.getDataForLocale(LocaleKey.FRENCH)!!.nameTranslation
            assertThat(dbProduct2Translation.localizableEntityId).isNull()
            assertThat(dbProduct2Translation.localizableEntityToken).isEqualTo(dbProduct2.token)

            val fieldIdentifier2Generated = translationRequestService.generateFieldIdentifier(session, dbProduct2Translation)
            assertThat(fieldIdentifier2Generated).isEqualTo("products.name.${dbProduct2.token}")

            fieldIdentifier2Generated
        }

        val machineTranslationResults = listOf(
            MachineTranslationResult(
                sourceLocaleKey = LocaleKey.ENGLISH,
                targetLocaleKey = LocaleKey.FRENCH,
                sourceContent = product1.name!!,
                translation = product1.name!!.prefixWithLocale(LocaleKey.FRENCH),
                fieldIdentifier = fieldIdentifier1,
                translationSource = TranslationSource.FAKE,
            ),
            MachineTranslationResult(
                sourceLocaleKey = LocaleKey.ENGLISH,
                targetLocaleKey = LocaleKey.FRENCH,
                sourceContent = product2.name!!,
                translation = product2.name!!.prefixWithLocale(LocaleKey.FRENCH),
                fieldIdentifier = fieldIdentifier2,
                translationSource = TranslationSource.FAKE,
            ),
        )

        jobHandler.handle(BatchProcessMachineTranslationResultsJob(machineTranslationResults))

        val publishedJobs = jobPublisher.takePublishedJobs<MachineTranslatedFieldJob>()
        assertThat(publishedJobs.map { it.productToken }).containsExactlyInAnyOrder(
            product1.token!!.toToken(),
            product2.token!!.toToken(),
        )
    }

    @Test
    fun `handle writes to DynamoDB when ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, true)

        val productName = "DynamoWriteTestProduct"
        val productToken = buildEnglishProduct(productName)

        assertThat(handleFrenchNameResultAndGetDynamoWrites(productName, frenchNameFieldIdentifier(productToken)))
            .singleElement()
            .satisfies({ assertThat(it.locale).isEqualTo(LocaleKey.FRENCH.toProto()) })
    }

    @Test
    fun `handle does not write to DynamoDB when ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_WRITES_IN_BATCH_MT_CALLBACK_260617, false)

        val productName = "NoDynamoWriteTestProduct"
        val productToken = buildEnglishProduct(productName)

        assertThat(handleFrenchNameResultAndGetDynamoWrites(productName, frenchNameFieldIdentifier(productToken)))
            .isEmpty()
    }

    @Test
    fun `handle publishes no DynamoDB write job when the write succeeds`() {
        val productName = "DynamoWriteSucceedsTestProduct"

        handleFrenchNameResult(productName, frenchNameFieldIdentifier(buildEnglishProduct(productName)))

        assertThat(jobPublisher.publishedJobs<WriteMachineTranslationToDynamoJob>()).isEmpty()
    }

    @Test
    fun `handle publishes a DynamoDB write job that retries a FAILED write until it is written`() {
        val productName = "DynamoWriteFailsTestProduct"
        val fieldIdentifier = frenchNameFieldIdentifier(buildEnglishProduct(productName))
        translatorClient.overrideWriteTranslationForLocaleStatus(WriteTranslationForLocaleResponseItem.Status.FAILED)
        TestErrorAppender.reset()

        handleFrenchNameResult(productName, fieldIdentifier)

        assertThat(TestErrorAppender.messages).isEmpty()
        val sentItem = translatorClient.writeTranslationForLocaleProtoRequests.last().requestItems.single()
        val job = jobPublisher.publishedJobs<WriteMachineTranslationToDynamoJob>().single()
        with(job) {
            assertThat(localizableStringId.toString()).isEqualTo(sentItem.localizableStringId)
            assertThat(locale).isEqualTo(LocaleKey.FRENCH)
            assertThat(text).isEqualTo("fr:$productName")
            assertThat(source).isEqualTo(TranslationSource.FAKE)
            assertThat(version).isEqualTo(sentItem.version)
        }

        assertThat(dynamoJobHandler.handle(job).state).isEqualTo(RunState.NOT_READY)

        translatorClient.overrideWriteTranslationForLocaleStatus(null)
        assertThat(dynamoJobHandler.handle(job).state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `handle logs an error and publishes a DynamoDB write job when the write throws`() {
        val productName = "DynamoWriteThrowsTestProduct"
        val fieldIdentifier = frenchNameFieldIdentifier(buildEnglishProduct(productName))
        translatorClient.failWriteTranslationForLocaleRequests(IllegalStateException("translator unavailable"))

        handleFrenchNameResult(productName, fieldIdentifier)

        assertThat(TestErrorAppender.takeLastMessage()).contains("DynamoDB write threw after retries")
        assertThat(jobPublisher.publishedJobs<WriteMachineTranslationToDynamoJob>())
            .singleElement()
            .satisfies({ assertThat(it.text).isEqualTo("fr:$productName") })
    }

    @Test
    fun `handle logs an error and completes when publishing the DynamoDB write job fails`() {
        val productName = "DynamoWriteJobPublishFailsTestProduct"
        val fieldIdentifier = frenchNameFieldIdentifier(buildEnglishProduct(productName))
        translatorClient.overrideWriteTranslationForLocaleStatus(WriteTranslationForLocaleResponseItem.Status.FAILED)
        jobPublisher.beforeNextPublish {
            jobPublisher.beforeNextPublish { throw IllegalStateException("queue unavailable") }
        }

        handleFrenchNameResult(productName, fieldIdentifier)

        assertThat(TestErrorAppender.takeLastMessage()).contains("Failed to publish DynamoDB write retry jobs")
        assertThat(jobPublisher.publishedJobs<WriteMachineTranslationToDynamoJob>()).isEmpty()
    }

    private fun takeFrenchNameRequests(fieldIdentifier: String): List<TranslationToRequest> {
        return jobPublisher.takePublishedJobs<RequestMachineTranslationJob>()
            .flatMap { it.translationsToRequest }
            .filter { it.fieldIdentifier == fieldIdentifier && it.targetLocaleKey == LocaleKey.FRENCH }
    }

    private fun setEnglishName(productToken: Token<PRODUCT>, text: String) {
        transactor.callPrimary { session ->
            val nameTranslation = ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.ENGLISH)!!
                .nameTranslation
            nameTranslation.setText(session, text)
            session.update(nameTranslation)
        }
    }

    private fun frenchNameTranslation(productToken: Token<PRODUCT>): Translation {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.FRENCH)!!
                .nameTranslation
                .toTranslation()
        }
    }

    private fun buildEnglishProduct(productName: String): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .setName(productName)
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brandBuilderProvider.get().build())
        return product.token!!.toToken()
    }

    private fun frenchNameFieldIdentifier(productToken: Token<PRODUCT>): String {
        return transactor.callPrimaryReadOnly { session ->
            val nameTranslation = ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.FRENCH)!!
                .nameTranslation
            translationRequestService.generateFieldIdentifier(session, nameTranslation)
        }
    }

    private fun handleFrenchNameResultAndGetDynamoWrites(
        productName: String,
        fieldIdentifier: String,
    ): List<WriteTranslationForLocaleRequestItem> {
        translatorClient.clear()
        handleFrenchNameResult(productName, fieldIdentifier)
        return translatorClient.writeTranslationForLocaleProtoRequests
            .flatMap { it.requestItems }
            .filter { it.text == "fr:$productName" }
    }

    private fun setFrenchNameTranslation(
        productToken: Token<PRODUCT>,
        text: String,
        source: TranslationSource,
        state: Translation.State = Translation.State.TRANSLATED,
    ) {
        transactor.callPrimary { session ->
            val nameTranslation = ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.FRENCH)!!
                .nameTranslation
            nameTranslation.setText(session, text)
            nameTranslation.source = source
            nameTranslation.state = state
            session.update(nameTranslation)
        }
    }

    private fun assertFrenchNameTranslation(productToken: Token<PRODUCT>, text: String, source: TranslationSource) {
        transactor.callPrimaryReadOnly { session ->
            val nameTranslation = ProductQueries.findByToken(session, productToken)
                .getDataForLocale(LocaleKey.FRENCH)!!
                .nameTranslation
            assertThat(nameTranslation.text).isEqualTo(text)
            assertThat(nameTranslation.source).isEqualTo(source)
        }
    }

    private fun handleFrenchNameResult(
        productName: String,
        fieldIdentifier: String,
        translationSource: TranslationSource = TranslationSource.FAKE,
    ) {
        jobHandler.handle(
            BatchProcessMachineTranslationResultsJob(
                listOf(
                    MachineTranslationResult(
                        sourceLocaleKey = LocaleKey.ENGLISH,
                        targetLocaleKey = LocaleKey.FRENCH,
                        sourceContent = productName,
                        translation = "fr:$productName",
                        fieldIdentifier = fieldIdentifier,
                        translationSource = translationSource,
                    ),
                ),
            ),
        )
    }

    private fun fetchLocalizableEntity(
        session: ReadSession,
        identifier: LocalizableEntityIdentifier,
    ): DbCatalogTestLocalizableEntity {
        return when (identifier) {
            is LocalizableEntityId -> {
                session.load(
                    DbCatalogTestLocalizableEntity::class.java,
                    identifier.id as Id<DbCatalogTestLocalizableEntity>,
                )
            }

            is LocalizableEntityToken -> {
                session.getByToken(
                    DbCatalogTestLocalizableEntity::class.java,
                    identifier.token as Token<TokenType.TEST_TYPE>,
                )!!
            }
        }
    }

    private fun DbCatalogTestLocalizableEntity.getIdentifier(
        identifierType: String,
    ): LocalizableEntityIdentifier {
        return when (identifierType) {
            "id" -> LocalizableEntityId(id)
            "token" -> LocalizableEntityToken(token)
            else -> throw IllegalArgumentException("Invalid identifier property name: $identifierType")
        }
    }

    private fun convertProductTranslationsToUseTokenInsteadOfId(productToken: Token<PRODUCT>): String {
        return unsafeTransactor.callUnsafeWriteTransaction { session ->
            val dbProduct1 = ProductQueries.findByToken(session, productToken)

            val dbProduct1Translation = dbProduct1.getDataForLocale(LocaleKey.FRENCH)!!.nameTranslation
            assertThat(dbProduct1Translation.localizableEntityId).isNull()
            assertThat(dbProduct1Translation.localizableEntityToken).isEqualTo(dbProduct1.token)

            session.unsafeCreateQuery<Unit>(
                """
                UPDATE DbCatalogTranslation 
                SET localizableEntityToken = null, localizableEntityId = :entityId 
                WHERE localizableEntityToken = :token
                """.trimIndent(),
            )
                .setParameter("token", dbProduct1.token)
                .setParameter("entityId", dbProduct1.id)
                .executeUpdate()

            session.flush()

            session.refresh(dbProduct1Translation)
            assertThat(dbProduct1Translation.localizableEntityId).isEqualTo(dbProduct1.id)
            assertThat(dbProduct1Translation.localizableEntityToken).isNull()

            val fieldIdentifier1 = translationRequestService.generateFieldIdentifier(session, dbProduct1Translation)
            assertThat(fieldIdentifier1).isEqualTo("products.name.${dbProduct1.id}")

            fieldIdentifier1
        }
    }

    private fun convertTestEntityTranslationsToUseToken(entityId: Id<DbCatalogTestLocalizableEntity>) {
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            val entity = session.get(DbCatalogTestLocalizableEntity::class.java, entityId)!!

            val translation = entity.getDataForLocale(LocaleKey.FRENCH)!!.firstStringTranslation
            assertThat(translation.localizableEntityId).isEqualTo(entity.id)

            session.unsafeCreateQuery<Unit>(
                """
                  UPDATE DbCatalogTranslation 
                  SET localizableEntityToken = :token, localizableEntityId = null 
                  WHERE localizableEntityId = :entityId
                """.trimIndent(),
            )
                .setParameter("token", entity.token)
                .setParameter("entityId", entity.id)
                .executeUpdate()

            session.flush()

            session.refresh(translation)
            assertThat(translation.localizableEntityId).isNull()
            assertThat(translation.localizableEntityToken).isEqualTo(entity.token)
        }
    }
}
