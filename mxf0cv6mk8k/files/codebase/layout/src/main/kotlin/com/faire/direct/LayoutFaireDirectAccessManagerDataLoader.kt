package com.faire.direct

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.crm.BrandCustomerViewService
import com.faire.crm.MarketingCampaignCustomerFilters.CONTACTED_CUSTOMER_FILTER
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import com.faire.proto.brand.crm.BrandCrmFilter
import com.faire.proto.brand.crm.BrandCrmFilter.Comparator.NOT_EQUAL_TO
import com.faire.proto.brand.crm.BrandCrmFilter.Type.FAIRE_DIRECT_RELATIONSHIP_ENUM
import com.faire.proto.brand.crm.BrandCustomerView.FaireDirectRelationship.MARKETPLACE
import com.faire.proto.brand.crm.BrandCustomerViewQuery
import com.faire.proto.brand.crm.CustomerFilters
import com.faire.proto.brand.crm.CustomerViewColumn.FAIRE_DIRECT_RELATIONSHIP
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val NON_MARKETPLACE_CUSTOMER_FILTER = CustomerFilters(
    filters = listOf(
        BrandCrmFilter(
            field_ = FAIRE_DIRECT_RELATIONSHIP,
            type = FAIRE_DIRECT_RELATIONSHIP_ENUM,
            comparator = NOT_EQUAL_TO,
            faireDirectRelationship = MARKETPLACE,
        ),
    ),
)

@Singleton
internal class LayoutFaireDirectAccessManagerDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val brandCustomerViewService: BrandCustomerViewService,
) : FaireDirectAccessManager.DataLoader {
    override fun getBrandFaireDirectData(
        brandToken: Token<BRAND>,
    ): FaireDirectAccessManager.BrandFaireDirectData {
        return transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            FaireDirectAccessManager.BrandFaireDirectData(
                forceEnableFaireDirect = dbBrand.forceEnableFaireDirect == true,
                createdAt = checkNotNull(dbBrand.sourceCreatedAt).millis,
            )
        }
    }

    override fun hasFaireDirectContactsInvited(brandToken: Token<BRAND>): Boolean {
        return brandCustomerViewService.hasCustomersByBrandCustomerView(
            brandToken = brandToken,
            brandCustomerViewQuery = BrandCustomerViewQuery(
                customerFilters = listOf(CONTACTED_CUSTOMER_FILTER, NON_MARKETPLACE_CUSTOMER_FILTER),
            ),
        )
    }
}
