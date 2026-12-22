package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunOverview

class BulkProductImportRunsResults(
    val runsAndOverviewsByToken: Map<
        Token<BULK_PRODUCT_IMPORT_RUN>,
        Pair<BulkProductImportRun, BulkProductImportRunOverview>,
        >,
    val totalCount: Long,
)
