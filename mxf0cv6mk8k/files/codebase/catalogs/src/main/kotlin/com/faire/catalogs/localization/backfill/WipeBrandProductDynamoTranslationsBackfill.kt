package com.faire.catalogs.localization.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.backfila.client.CreateBackfillConfig
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.translator.client.ForTranslationBackfill
import com.faire.translator.client.TranslationClient
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Deletes every Dynamo translation row for the name, description and short description of a brand's products,
 * in all locales including the `source = USER` row.
 *
 * Readers fall back to the CRDB translations while the rows are missing, so this resets Dynamo to CRDB once
 * `PopulateDynamoLocalizationBackfill` is re-run for the same products. That rewrite lands on empty rows, so it is
 * not blocked by existing `OVERRIDE` rows or by their versions. Machine translation writes for these strings fail
 * until the source row is repopulated, so run the populate backfill straight after this one.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@NeverNotify
@Singleton
internal class WipeBrandProductDynamoTranslationsBackfill @Inject constructor(
    private val transactor: Transactor,
    @ForTranslationBackfill private val translationClient: TranslationClient,
) : YawnParameterizedBackfill<DbCatalogProduct, WipeBrandProductDynamoTranslationsBackfill.Parameters>() {

    override fun validate(config: BaseBackfillConfig<Parameters>): CreateBackfillConfig {
        require(config.parameters.brandToken.isNotBlank()) { "brandToken parameter must not be blank" }
        return super.validate(config)
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Parameters>,
    ): EntityYawnQueryBuilder<DbCatalogProduct, *> {
        val brandToken = config.parameters.brandToken.trim().toToken<BRAND>()
        return session.createYawnCriteria(DbCatalogProductTable) { product ->
            addEq(product.brandToken, brandToken)
        }
    }

    override fun runBatch(keys: List<Id<DbCatalogProduct>>, config: BackfillConfig<Parameters>) {
        val stringIds = transactor.callPrimaryReadOnly { session -> stringIdsForProducts(session, keys) }
        if (stringIds.isEmpty() || config.dryRun) return

        translationClient.deleteTranslations(stringIds)
    }

    private fun stringIdsForProducts(
        session: ReadSession,
        keys: List<Id<DbCatalogProduct>>,
    ): List<LocalizableStringId> {
        // The Hibernate id is the token, so the backfill's Id keys are matched against the id column.
        val products = session.createYawnCriteria(DbCatalogProductTable) { product ->
            addIn(product.id, keys)
        }.list()
        return products.flatMap { product ->
            val rootEntityId = product.rootEntityToken().id
            listOf(
                LocalizableField.PRODUCTS__NAME to product.nameLocalizableStringId,
                LocalizableField.PRODUCTS__DESCRIPTION to product.descriptionLocalizableStringId,
                LocalizableField.PRODUCTS__SHORT_DESCRIPTION to product.shortDescriptionLocalizableStringId,
            ).mapNotNull { (field, identifier) ->
                identifier?.let { LocalizableStringId(rootEntityId = rootEntityId, field = field, stringId = it.value) }
            }
        }
    }

    data class Parameters(
        @Description("Token of the brand whose product name, description and short description translations are wiped")
        val brandToken: String,
    )
}
