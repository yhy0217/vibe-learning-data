package com.faire.carts.filter_sections.renderers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.persistence.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection.FieldFunction.FILTER
import com.faire.proto.data.FilterSection.FieldName.USER
import com.faire.proto.data.FilterSection.SelectionType.MULTIPLE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class CartCollaboratorsFilterSectionRenderer @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
) : FilterSectionRenderer(
    displayNameKey = "cart_filters.filter_section.team_members",
    fieldFunction = FILTER,
    fieldName = USER,
    selectionType = MULTIPLE,
    filterKeyPrefix = CartFilters.USER_KEY_PREFIX,
    searchable = false,
    defaultPillTextKey = "cart_filters.filter_section.team_members",
) {
    override fun buildOptions(
        selectedFilterValues: Set<String>,
        resultCountsByFilterOptionValue: Map<String, Long>,
    ): List<FilterOption> {
        val currentUserToken = sessionDataProvider.get()?.userToken

        val collaboratorNamesByUserToken = transactor.callPrimaryReadOnly { session ->
            UserQueries.getFullNameByToken(session, resultCountsByFilterOptionValue.keys.mapToSet { it.toToken() })
        }

        return collaboratorNamesByUserToken.entries
            .sortedWith(
                compareBy<Map.Entry<Token<TokenType.USER>, String>> { (userToken, _) -> userToken != currentUserToken }
                    .thenBy { (_, collaboratorName) -> collaboratorName },
            )
            .map { (userToken, collaboratorName) ->
                buildFilterOption(
                    userToken,
                    collaboratorName,
                    selectedFilterValues,
                    currentUserToken,
                    resultCountsByFilterOptionValue,
                )
            }
    }

    private fun buildFilterOption(
        userToken: Token<TokenType.USER>,
        collaboratorName: String,
        selectedUserTokens: Set<String>,
        currentUserToken: Token<TokenType.USER>?,
        aggregationResults: Map<String, Long>,
    ): FilterOption {
        val displayName = if (userToken == currentUserToken) {
            stringTranslator.get("brand_cart_collaborator.currently_logged_in", collaboratorName)
        } else {
            collaboratorName
        }
        val isSelected = selectedUserTokens.contains(userToken.id)
        val optionKey = CartFilters.buildOptionKey(filterKeyPrefix, userToken.id)
        return FilterOption(
            displayName = displayName,
            globalDisplayName = displayName,
            isSelected = isSelected,
            resultsCount = aggregationResults.getValue(userToken.id),
            key = optionKey,
            selectionState = if (isSelected) {
                FilterOption.SelectionState.FULLY_SELECTED
            } else {
                FilterOption.SelectionState.UNSELECTED
            },
        )
    }
}
