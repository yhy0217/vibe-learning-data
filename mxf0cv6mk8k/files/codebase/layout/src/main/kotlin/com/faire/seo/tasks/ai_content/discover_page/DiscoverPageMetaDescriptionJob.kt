package com.faire.seo.tasks.ai_content.discover_page

import com.faire.address.Country
import com.faire.core.jobqueue.MqJob
import com.faire.proto.languages.Language

internal data class DiscoverPageMetaDescriptionJob(
    val query: String,
    val country: Country,
    val language: Language,
) : MqJob
