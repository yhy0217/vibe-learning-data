package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.NoParameters
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.PartitionProvider
import com.faire.backfila.client.UnshardedPartitionProvider
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.Tokenized
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.TranslationSource
import com.faire.localization.addEqIdentifier
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import com.faire.translator.client.ForTranslationBackfill
import com.faire.translator.client.TranslationClient
import com.faire.translator.client.WriteTranslationForLocaleRequestData
import com.faire.translator.client.WriteTranslationStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class CatalogProductUserTranslationsToDynamoBackfill @Inject constructor(
    private val transactor: Transactor,
    @ForTranslationBackfill private val translationClient: TranslationClient,
) : Backfill<DbCatalogProduct, Token<PRODUCT>, NoParameters>() {

    override fun partitionProvider(): PartitionProvider = UnshardedPartitionProvider(transactor)

    override fun primaryKeyName(): String = Tokenized<PRODUCT>::token.name
    override fun primaryKeyHibernateName(): String = primaryKeyName()

    override fun backfillCriteria(
        session: ReadSession,
        config: BackfillConfig<NoParameters>,
    ): TypedCriteria<DbCatalogProduct> {
        // Skip soft-deleted products: they are permanently gone and will never need translations.
        // (Draft/unpublished products are intentionally NOT excluded — they may be published later.)
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addNotEq(product.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
        }.asTypedCriteria()
    }

    override fun runBatch(keys: List<Token<PRODUCT>>, config: BackfillConfig<NoParameters>) {
        if (config.dryRun) return

        val requestsByProduct = transactor.callPrimaryReadOnly { session ->
            keys.map { productToken ->
                buildRequestsForProduct(session, ProductQueries.findByToken(session, productToken))
            }
        }

        for (requests in requestsByProduct) { writeRequests(requests) }
    }

    private fun buildRequestsForProduct(
        session: ReadSession,
        entity: DbCatalogProduct,
    ): List<WriteTranslationForLocaleRequestData> {
        val allRequests = mutableListOf<WriteTranslationForLocaleRequestData>()

        val nameLocalizableStringId = entity.nameLocalizableStringId
        if (nameLocalizableStringId != null) {
            allRequests.addAll(
                buildRequestsForColumn(
                    session = session,
                    entity = entity,
                    sourceText = entity.name,
                    localizableStringId = nameLocalizableStringId,
                    columnName = "name",
                    field = LocalizableField.PRODUCTS__NAME,
                ),
            )
        }

        val shortDescriptionLocalizableStringId = entity.shortDescriptionLocalizableStringId
        val shortDescription = entity.shortDescription
        if (shortDescriptionLocalizableStringId != null && shortDescription != null) {
            allRequests.addAll(
                buildRequestsForColumn(
                    session = session,
                    entity = entity,
                    sourceText = shortDescription,
                    localizableStringId = shortDescriptionLocalizableStringId,
                    columnName = "short_description",
                    field = LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
                ),
            )
        }

        val descriptionLocalizableStringId = entity.descriptionLocalizableStringId
        val description = entity.description
        if (descriptionLocalizableStringId != null && description != null) {
            allRequests.addAll(
                buildRequestsForColumn(
                    session = session,
                    entity = entity,
                    sourceText = description,
                    localizableStringId = descriptionLocalizableStringId,
                    columnName = "description",
                    field = LocalizableField.PRODUCTS__DESCRIPTION,
                ),
            )
        }

        return allRequests
    }

    private fun writeRequests(requests: List<WriteTranslationForLocaleRequestData>) {
        if (requests.isEmpty()) return

        // REJECTED_STALE_VERSION is expected: a newer source-entity version already won the write, so
        // the Dynamo row is already correct and the rejection is benign. Only FAILED signals a transient
        // Dynamo error worth failing the batch (Backfila will retry it).
        val failures = translationClient.writeTranslationForLocale(requests)
            .filter { it.requestStatus == WriteTranslationStatus.FAILED }
        require(failures.isEmpty()) {
            "DynamoDB backfill write failed: $failures"
        }
    }

    private fun buildRequestsForColumn(
        session: ReadSession,
        entity: DbCatalogProduct,
        sourceText: String,
        localizableStringId: LocalizableStringIdentifier,
        columnName: String,
        field: LocalizableField,
    ): List<WriteTranslationForLocaleRequestData> {
        val userTranslations = queryUserTranslations(session, entity, columnName)

        return userTranslations.map { translation ->
            WriteTranslationForLocaleRequestData(
                localizableStringId = LocalizableStringId(
                    rootEntityId = entity.rootEntityToken().id,
                    field = field,
                    stringId = localizableStringId.value,
                ),
                locale = translation.localeKey,
                text = sourceText,
                source = TranslationSource.USER,
                version = entity.version,
            )
        }
    }

    private fun queryUserTranslations(
        session: ReadSession,
        entity: DbCatalogProduct,
        columnName: String,
    ): List<DbCatalogTranslation> {
        return session.createYawnCriteria(DbCatalogTranslationTable) { translation ->
            val entityMappings = join(translation.entityMapping)
            addEq(entityMappings.entityTableName, "products")
            addEq(entityMappings.entityColumnName, columnName)
            addEqIdentifier(translation, LocalizableEntityToken(entity.rootEntityToken()))
            addEq(translation.source, TranslationSource.USER)
        }.list()
    }
}
