package com.faire.core.jobqueue

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class ForSqsConsumerDispatch
