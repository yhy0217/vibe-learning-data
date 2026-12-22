package com.faire.product.feature

import com.faire.email.EmailAudienceLookupTestModule
import com.faire.email.EmailSendingTestModule
import com.faire.product.delisting.BackendProductDelistingModule
import com.faire.test.feature.FeatureTestModule

object ProductDelistingFeatureTestModule : FeatureTestModule(
    includes = listOf(
        BackendProductDelistingModule,
        EmailAudienceLookupTestModule,
        EmailSendingTestModule,
    ),
)
