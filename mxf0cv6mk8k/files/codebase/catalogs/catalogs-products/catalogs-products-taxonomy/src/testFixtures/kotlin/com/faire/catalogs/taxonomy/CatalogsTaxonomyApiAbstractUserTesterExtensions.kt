package com.faire.catalogs.taxonomy

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeTable
import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.localization.LocaleKey
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.GetTaxonomyTypesResponse

fun AbstractUserTester.getTaxonomyTypes(): GetTaxonomyTypesResponse {
    val taxonomyTypes = transactor.callPrimaryReadOnly { session ->
        session.withoutIndexChecking {
            session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyType ->
                addEq(taxonomyType.deleted, false)
            }
                .list()
                .map {
                    localeSpecificWireAdapterFactory.create(localeKey ?: LocaleKey.ENGLISH).toWire(it)
                }
        }
    }.sortedBy { it.name }

    return GetTaxonomyTypesResponse(taxonomyTypes)
}
