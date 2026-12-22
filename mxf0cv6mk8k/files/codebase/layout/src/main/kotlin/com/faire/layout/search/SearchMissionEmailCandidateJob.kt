package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.RetailerMqJob

class SearchMissionEmailCandidateJob(
    private val retailerToken: Token<RETAILER>,
) : RetailerMqJob() {
    override fun retailerToken(): Token<RETAILER> = retailerToken
}
