package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TransactionManager
import com.faire.persistence.WriteSession
import com.faire.persistence.havePropertiesChanged
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val OBSERVED_OPTION_MATCH_PROPERTIES = setOf(
    DbBrandProductOptionMatch::match_status,
)

private val OBSERVED_POS_PRODUCT_OPTION_PROPERTIES = setOf(
    DbPosProductOption::deleted,
)

/*
Hibernate listeners that upserts the wasMatchedAfterLastMadeAvailable to:
- false if pos option is deleted
- true if the match entry is created and match_status is MATCHED
OR a previously not matched pos option just recomputed to MATCHED

Listeners:
- onInsert listens to: DbBrandProductOptionMatch
- onUpdate listens to: DbPosProductOption and DbBrandProductOptionMatch

Implementation note:
We strayed from publishing a job since the published job could not guarantee the precise timing needed,
leading us to potentially reading a stale value down the line, causing unnecessary re-imports from Shopify which
defeats the purpose of materializing wasMatchedAfterLastMadeAvailable in the first place

We made an exception here to write directly to DbBrandPosProductOptionImportMetadata in a pre-commit task to ensure
that the writes to DbBrandPosProductOptionImportMetadata are in the same transactions as the entities that the listener
attaches to
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportMetadataListener @Inject constructor(
    private val transactionManager: TransactionManager,
    @Named("brandPosProductOptionImportEnableListeners")
    private val brandPosProductOptionImportEnableListeners: Boolean,
) : PostInsertEventListener, PostUpdateEventListener {

    override fun onPostInsert(event: PostInsertEvent) {
        val dbBrandProductOptionMatch = event.entity as? DbBrandProductOptionMatch ?: return

        val dbPosProductOption = dbBrandProductOptionMatch.pos_product_option ?: return

        if (!brandPosProductOptionImportEnableListeners) return

        val session = checkNotNull(transactionManager.joinReadWrite()) {
            "POST_INSERT is impossible outside of transaction"
        }

        if (dbBrandProductOptionMatch.match_status == MatchStatus.MATCHED) {
            upsertPosOptionImportMetadata(
                session = session,
                dbPosProductOption = dbPosProductOption,
                isMatched = true,
            )
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent) {
        if (!brandPosProductOptionImportEnableListeners) return

        val session = checkNotNull(transactionManager.joinReadWrite()) {
            "POST_UPDATE is impossible outside of transaction"
        }

        when (val entity = event.entity) {
            is DbBrandProductOptionMatch -> handleDbBrandProductOptionMatchUpdate(session, event, entity)
            is DbPosProductOption -> handleDbPosProductOptionUpdate(session, event, entity)
        }
    }

    fun handleDbPosProductOptionUpdate(
        session: WriteSession,
        event: PostUpdateEvent,
        dbPosProductOption: DbPosProductOption,
    ) {
        if (!event.havePropertiesChanged(OBSERVED_POS_PRODUCT_OPTION_PROPERTIES)) return

        if (dbPosProductOption.deleted) {
            upsertPosOptionImportMetadata(
                session = session,
                dbPosProductOption = dbPosProductOption,
                isMatched = false,
            )
        }
    }

    fun handleDbBrandProductOptionMatchUpdate(
        session: WriteSession,
        event: PostUpdateEvent,
        dbBrandProductOptionMatch: DbBrandProductOptionMatch,
    ) {
        if (!event.havePropertiesChanged(OBSERVED_OPTION_MATCH_PROPERTIES)) return

        val newDbPosProductOption = dbBrandProductOptionMatch.pos_product_option

        if (newDbPosProductOption != null &&
            dbBrandProductOptionMatch.match_status == MatchStatus.MATCHED
        ) {
            upsertPosOptionImportMetadata(
                session = session,
                dbPosProductOption = newDbPosProductOption,
                isMatched = true,
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    @Trace
    private fun upsertPosOptionImportMetadata(
        session: WriteSession,
        dbPosProductOption: DbPosProductOption,
        isMatched: Boolean,
    ) {
        // need to use pre-commit hook to guarantee that DbBrandPosProductOptionImportMetadata is upserted
        // in the same transaction, otherwise we will read stale data and potentially make a wrong decision
        session.addPreCommitTask {
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, dbPosProductOption.pos_link_id)
                ?: return@addPreCommitTask

            val dbBrandPosProductOptionImportMetadata =
                BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
                    session = session,
                    brandLinkId = dbBrandLink.id,
                    posProductOptionIds = listOf(dbPosProductOption.id),
                ).getOrDefault(dbPosProductOption.id, null)

            if (dbBrandPosProductOptionImportMetadata == null) {
                val dbBrandPosProductOptionImportMetadata = DbBrandPosProductOptionImportMetadata().apply {
                    brandLink = dbBrandLink
                    posProductOption = dbPosProductOption
                    wasMatchedAfterLastMadeAvailable = isMatched
                }
                session.save(dbBrandPosProductOptionImportMetadata)
            } else {
                dbBrandPosProductOptionImportMetadata.wasMatchedAfterLastMadeAvailable = isMatched
                session.update(dbBrandPosProductOptionImportMetadata)
            }
        }
    }
}
