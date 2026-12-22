package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.brand.createBrand
import com.faire.brand.createUser
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.persistence.Transactor
import jakarta.inject.Inject

internal class ProductCsvImportJobStatusSeeder @Inject constructor(
    private val transactor: Transactor,
    private val serviceEventFixture: ServiceEventFixture,
    private val statusFactory: DbCatalogsProductCsvImportJobStatus.Factory,
    private val jobFactory: DbCatalogsProductCsvImportJob.Factory,
) {
    fun seed(fileName: String, vararg jobStates: DbCatalogsProductCsvImportJob.State): Pair<Token<BRAND>, Token<USER>> {
        val brandToken = serviceEventFixture.createBrand().token
        val uploaderUserToken = serviceEventFixture.createUser().token

        transactor.callPrimary { session ->
            val dbStatus = statusFactory.create(
                session = session,
                token = Token.generate(),
                brand = BrandQueries.findByToken(session, brandToken),
                user = UserQueries.findByToken(session, uploaderUserToken),
                fileName = fileName,
            )
            for (jobState in jobStates) {
                val dbJob = jobFactory.create(session, Token.generate(), dbStatus)
                dbJob.state = jobState
                session.update(dbJob)
            }
        }

        return brandToken to uploaderUserToken
    }
}
