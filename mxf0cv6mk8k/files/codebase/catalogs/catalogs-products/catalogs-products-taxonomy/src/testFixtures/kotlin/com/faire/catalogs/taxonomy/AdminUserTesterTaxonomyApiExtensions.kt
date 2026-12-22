package com.faire.catalogs.taxonomy

import com.faire.catalogs.taxonomy.endpoint.SubmitBulkPredictTaxonomyAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.prefixWithLocale
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.admin.PredictTaxonomyRequest
import com.faire.proto.admin.PredictTaxonomyResponse
import com.faire.proto.data.BrandTooltip
import com.faire.proto.data.CreateTaxonomyAttributeResponse
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets
import com.faire.proto.data.TaxonomyAttribute.SupportedTargets.PRODUCT_OR_PRODUCT_VARIATION
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType

fun AdminUserTester.createTaxonomyType(name: String): TaxonomyType {
    val event = serviceEventFixture.createTaxonomyType(name = name)
    serviceEventFixture.createTaxonomyTypeLocalizedData(
        taxonomyTypeToken = event.token,
        nameTranslation = Translation(event.name, TRANSLATED),
        groupNameTranslation = Translation(event.groupName, TRANSLATED),
    )
    return with(event) {
        TaxonomyType(
            token = token.id,
            name = name,
            groupName = groupName,
        )
    }
}

fun AdminUserTester.createTaxonomyAttribute(
    name: String,
    isFilterable: Boolean? = null,
    type: TaxonomyAttributeType? = null,
    displayOnProductPage: Boolean? = null,
    displayAsPill: Boolean? = null,
    maxNumberOfValues: Long? = null,
    valueUpperLimit: Long? = null,
    valueLowerLimit: Long? = null,
    numberOfFractionalDigits: Int? = null,
    dataSource: TaxonomyAttribute.DataSource? = TaxonomyAttribute.DataSource.ALL,
    brandTooltip: BrandTooltip? = null,
    supportedTargets: SupportedTargets = PRODUCT_OR_PRODUCT_VARIATION,
): CreateTaxonomyAttributeResponse {
    val attributeEvent = serviceEventFixture.createTaxonomyAttribute(
        name = name,
        dataSource = dataSource!!,
        isFilterable = isFilterable!!,
        displayOnProductPage = displayOnProductPage,
        displayAsPill = displayAsPill,
        maxNumberOfValues = maxNumberOfValues,
        type = type,
        brandTooltipMessage = brandTooltip?.message,
        valueLowerLimit = valueLowerLimit,
        valueUpperLimit = valueUpperLimit,
        numberOfFractionalDigits = numberOfFractionalDigits,
        supportedTargets = supportedTargets,
    )
    return with(attributeEvent) {
        CreateTaxonomyAttributeResponse(
            attribute = TaxonomyAttribute(
                token = token.id,
                slug = this.slug,
                name = this.name,
                uniqueAdminDisplayName = uniqueAdminDisplayName,
                isFilterable = this.isFilterable,
                displayOnProductPage = this.displayOnProductPage,
                displayAsPill = this.displayAsPill,
                type = this.type,
                dataSource = this.dataSource,
                maxNumberOfValues = this.maxNumberOfValues,
                brandTooltip = brandTooltipMessage?.let {
                    BrandTooltip(
                        message = brandTooltipMessage,
                    )
                },
                valueLowerLimit = valueLowerLimit,
                valueUpperLimit = valueUpperLimit,
                numberOfFractionalDigits = numberOfFractionalDigits,
            ),
        )
    }
}

fun AdminUserTester.createTaxonomyAttributeValues(
    attributeName: String,
    attributeValues: List<String>,
    attributeType: TaxonomyAttributeType? = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
    dataSource: TaxonomyAttribute.DataSource? = TaxonomyAttribute.DataSource.BRAND,
    displayOnProductPage: Boolean? = false,
    displayAsPill: Boolean? = false,
    isFilterable: Boolean? = true,
    maxNumberOfValues: Long? = null,
    brandTooltipMessage: String? = null,
    createNonEnglishLocales: Boolean = true,
    valueUpperLimit: Long? = null,
    valueLowerLimit: Long? = null,
): Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>> {
    val locales = if (createNonEnglishLocales) LocaleKey.ALL_LOCALES else listOf(LocaleKey.ENGLISH)
    val attributeEvent = serviceEventFixture.createTaxonomyAttribute(
        name = attributeName,
        dataSource = dataSource!!,
        isFilterable = isFilterable!!,
        displayOnProductPage = displayOnProductPage!!,
        displayAsPill = displayAsPill!!,
        maxNumberOfValues = maxNumberOfValues,
        type = attributeType,
        brandTooltipMessage = brandTooltipMessage,
        valueUpperLimit = valueUpperLimit,
        valueLowerLimit = valueLowerLimit,
    )
    if (createNonEnglishLocales) {
        for (locale in locales) {
            serviceEventFixture.createTaxonomyAttributeLocalizedData(
                token = attributeEvent.token,
                localeKey = locale,
                nameTranslation = Translation(attributeEvent.name.prefixWithLocale(locale), TRANSLATED),
                tooltipTranslation = Translation(
                    attributeEvent.brandTooltipMessage?.prefixWithLocale(locale) ?: "",
                    TRANSLATED,
                ),
            )
        }
    }
    val values = attributeValues.mapIndexed { idx, attributeValue ->
        val event = serviceEventFixture.createTaxonomyAttributeValue(
            value = attributeValue,
            attributeToken = attributeEvent.token,
            sequence = idx,
        )
        if (createNonEnglishLocales) {
            for (locale in locales) {
                serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
                    token = event.token,
                    localeKey = locale,
                    valueTranslation = Translation(event.value.prefixWithLocale(locale), TRANSLATED),
                )
            }
        }
        with(event) {
            TaxonomyAttributeValue(
                token = token.id,
                slug = slug,
                value_ = value,
                taxonomyAttributeToken = taxonomyAttributeToken.id,
                sequence = sequence.toLong(),
            )
        }
    }
    val attribute = with(attributeEvent) {
        TaxonomyAttribute(
            token = token.id,
            slug = slug,
            name = name,
            uniqueAdminDisplayName = uniqueAdminDisplayName,
            isFilterable = isFilterable,
            displayOnProductPage = displayOnProductPage,
            displayAsPill = displayAsPill,
            type = type,
            dataSource = dataSource,
            maxNumberOfValues = maxNumberOfValues,
            brandTooltip = brandTooltipMessage?.let {
                BrandTooltip(
                    message = brandTooltipMessage,
                )
            },
        )
    }
    return attribute to values
}

internal fun AdminUserTester.linkAttributeValuesToTaxonomyType(
    taxonomyType: TaxonomyType,
    attributeToken: String,
    attributeValueTokens: List<String>,
) {
    for (attributeValueToken in attributeValueTokens) {
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 1L,
            taxonomyTypeToken = taxonomyType.token!!.toToken(),
            taxonomyAttributeToken = attributeToken.toToken(),
            taxonomyAttributeValueToken = attributeValueToken.toToken(),
            deleted = false,
        )
    }
}

internal fun AdminUserTester.predictTaxonomy(
    brandToken: Token<BRAND>,
    request: PredictTaxonomyRequest = PredictTaxonomyRequest(),
): PredictTaxonomyResponse {
    return action<SubmitBulkPredictTaxonomyAction>().submitBulkPredictTaxonomy(
        brandToken = brandToken,
        request = request,
    )
}

internal fun AdminUserTester.createAttributesAndLinkToCategory(
    attributeNameToValueSet: Map<String, List<String>>,
    taxonomyTypeTokens: List<String> = listOf(),
): Map<TaxonomyAttribute, List<TaxonomyAttributeValue>> {
    return attributeNameToValueSet.entries.associate { (attributeName, attributeValues) ->
        val (taxonomyAttribute, taxonomyAttributeValues) = createTaxonomyAttributeValues(
            attributeName = attributeName,
            attributeValues = attributeValues,
        )

        serviceEventFixture.updateAttributeAndValuesToTaxonomyTypeMappings(
            taxonomyTypeTokens = taxonomyTypeTokens.map { it.toToken() },
            attributeToken = taxonomyAttribute.token!!.toToken(),
            attributeValueTokens = taxonomyAttributeValues.map { it.token!!.toToken() },
        )

        taxonomyAttribute to taxonomyAttributeValues
    }
}
