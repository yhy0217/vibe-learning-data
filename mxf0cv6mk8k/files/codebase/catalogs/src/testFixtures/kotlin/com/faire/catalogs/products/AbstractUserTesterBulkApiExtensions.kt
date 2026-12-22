package com.faire.catalogs.products

import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.proto.external.api.BatchOperation
import com.faire.proto.external.api.GetBatchOperationResultsResponse

fun AbstractUserTester.getBatchResults(
    operationToken: String,
    completedOnly: Boolean = true,
    page: Int = 1,
    limit: Int = 50,
): GetBatchOperationResultsResponse {
    return action<GetBatchResultsAction>().getBatchResults(
        token = operationToken,
        page = page,
        pageSize = limit,
        completedOnly = completedOnly,
    )
}

fun AbstractUserTester.getStatus(
    operationToken: String,
): BatchOperation {
    return action<GetBatchStatusAction>().getBatchStatus(operationToken)
}
