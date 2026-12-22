package com.faire.core.jobqueue.amazonsqs

import com.faire.api.RuntimeTimeoutException

class JobTimeoutException(message: String = "Job execution timed out") : RuntimeTimeoutException(message)
