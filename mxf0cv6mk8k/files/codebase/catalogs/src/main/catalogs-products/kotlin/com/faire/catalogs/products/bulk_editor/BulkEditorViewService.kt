package com.faire.catalogs.products.bulk_editor

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.catalogs.persistence.bulk_editor.entities.DbBulkEditorView
import com.faire.catalogs.persistence.bulk_editor.queries.BulkEditorViewQueries
import com.faire.catalogs.proto.CreateBulkEditorViewResponse
import com.faire.catalogs.proto.GetBulkEditorViewsResponse
import com.faire.catalogs.proto.UpdateBulkEditorViewResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_EDITOR_VIEW
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.exception.ConstraintViolationException

private const val MAX_SAVED_VIEWS_PER_BRAND = 20

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_EDIT)
internal class BulkEditorViewService @Inject internal constructor(
    private val transactor: Transactor,
    private val factory: DbBulkEditorView.Factory,
    private val wireAdaptor: WireAdapter,
) {

    fun getViews(brandToken: Token<BRAND>): GetBulkEditorViewsResponse {
        val views = transactor.callPrimaryReadOnly { session ->
            BulkEditorViewQueries.findAllByBrandToken(session, brandToken).map { it.toWire(wireAdaptor) }
        }
        return GetBulkEditorViewsResponse(views = views)
    }

    fun createView(
        brandToken: Token<BRAND>,
        name: String,
        columnKeys: List<String>,
    ): CreateBulkEditorViewResponse {
        requireNonEmptyColumnKeys(columnKeys, "save")
        val newView = try {
            transactor.callPrimary { session ->
                if (BulkEditorViewQueries.countByBrandToken(session, brandToken) >= MAX_SAVED_VIEWS_PER_BRAND) {
                    throw badRequest("Cannot save more than $MAX_SAVED_VIEWS_PER_BRAND bulk editor views!")
                }
                requireUniqueName(session, brandToken, name)
                requireUniqueColumnKeysAcrossViews(session, brandToken, columnKeys.toSet())
                factory.create(
                    session = session,
                    brandToken = brandToken,
                    name = name,
                    columnKeys = columnKeys.toSet(),
                )
            }
        } catch (e: Exception) {
            if (e is ConstraintViolationException || e.cause is ConstraintViolationException) {
                throw badRequest(
                    "A bulk editor view with the name '$name' already exists for brand $brandToken. " +
                        "Please choose a different name.",
                )
            }
            throw e
        }
        return CreateBulkEditorViewResponse(view = newView.toWire(wireAdaptor))
    }

    fun updateView(
        brandToken: Token<BRAND>,
        token: Token<BULK_EDITOR_VIEW>,
        updatedName: String,
        updatedColumnKeys: List<String>,
    ): UpdateBulkEditorViewResponse {
        val updatedView = try {
            transactor.callPrimary { session ->
                val view = BulkEditorViewQueries.findByToken(session, token)
                requireBrandOwnership(view.brandToken, brandToken)
                if (updatedName != view.name) {
                    requireUniqueName(session, brandToken, updatedName)
                    view.updateName(updatedName)
                }
                if (updatedColumnKeys.toSet() != view.columnKeys) {
                    requireNonEmptyColumnKeys(updatedColumnKeys, "update")
                    requireUniqueColumnKeysAcrossViews(session, brandToken, updatedColumnKeys.toSet(), token)
                    view.updateColumnKeys(updatedColumnKeys.toSet())
                }
                session.update(view)
            }
        } catch (e: Exception) {
            if (e is ConstraintViolationException || e.cause is ConstraintViolationException) {
                throw badRequest(
                    "A bulk editor view with the name '$updatedName' already exists for brand $brandToken. " +
                        "Please choose a different name.",
                )
            }
            throw e
        }
        return UpdateBulkEditorViewResponse(view = updatedView.toWire(wireAdaptor))
    }

    fun deleteView(
        brandToken: Token<BRAND>,
        token: Token<BULK_EDITOR_VIEW>,
    ) {
        transactor.callPrimary { session ->
            val view = BulkEditorViewQueries.findByToken(session, token)
            requireBrandOwnership(view.brandToken, brandToken)
            session.delete(view)
        }
    }

    private fun requireNonEmptyColumnKeys(columnKeys: List<String>, operation: String) {
        if (columnKeys.isEmpty()) {
            throw badRequest("Must provide at least one column key to $operation a bulk editor view!")
        }
    }

    private fun requireUniqueColumnKeysAcrossViews(
        session: ReadSession,
        brandToken: Token<BRAND>,
        columnKeys: Set<String>,
        excludeToken: Token<BULK_EDITOR_VIEW>? = null,
    ) {
        if (BulkEditorViewQueries.existsForBrandByColumnKeys(session, brandToken, columnKeys, excludeToken)) {
            throw badRequest("A view with the same columns already exists. Please choose a different set of columns.")
        }
    }

    private fun requireBrandOwnership(ownerBrandToken: Token<BRAND>, providedBrandToken: Token<BRAND>) {
        if (ownerBrandToken != providedBrandToken) {
            throw forbidden("Bulk editor view does not belong to the given brand ${providedBrandToken.id}!")
        }
    }

    private fun requireUniqueName(session: ReadSession, brandToken: Token<BRAND>, name: String) {
        if (BulkEditorViewQueries.existsForBrandByName(session, brandToken, name)) {
            throw badRequest(
                "A view with the same name already exists." +
                    "Please choose a different name.",
            )
        }
    }
}
