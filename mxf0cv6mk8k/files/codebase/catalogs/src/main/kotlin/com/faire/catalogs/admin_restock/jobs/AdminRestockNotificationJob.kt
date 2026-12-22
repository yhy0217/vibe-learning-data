package com.faire.catalogs.admin_restock.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.jobqueue.MqJob

data class AdminRestockNotificationJob(
    val adminUserToken: Token<USER>,
    val productOptionToken: Token<PRODUCT_OPTION>,
) : MqJob
