variable "escalation_policy" {
  type        = string
  description = "The owner of the service. Should be an oncall rotation. e.g. 'Brand Pillar Backend', 'Security'"
}

variable "environment" {
  type        = string
  description = "The environment of the service. e.g. 'production', 'tools2'"
  default     = "production"

  validation {
    condition     = contains(["production", "tools2"], var.environment)
    error_message = "You may only monitor: ['production', 'tools2']. Preproduction environments should not be monitored."
  }
}

variable "ignored_jobs" {
  type        = list(string)
  description = "Jobs (by SQS queue name / `resource_name`) to exclude from job monitors."
  default     = []
}

variable "name" {
  type        = string
  description = "Optional service name override."
  default     = null
}

variable "notify_target_override" {
  type        = string
  description = "Override this to route alerts to a slack channel during development. e.g. '@slack-alerts-pod-platform-tap'"
  default     = ""
}

variable "tags" {
  type        = map(string)
  description = "The tags for datadog monitors and PagerDuty services. Comes from common_local_vars."
}

variable "mysql_cpu_threshold" {
  type        = number
  description = "The CPU usage percentage to page the oncall engineer to investigate (use a lower value if your service is on the critical path serving user requests, higher if your service is mostly async or internal)."
  default     = 85
}

variable "redis_cpu_threshold" {
  type        = number
  description = "The ElastiCache engine CPU utilization percentage to page the oncall engineer. Default 70% — the horizontal-scaling danger line from the Redis runbook."
  default     = 70
}

variable "redis_memory_threshold" {
  type        = number
  description = "The ElastiCache database memory usage percentage to page the oncall engineer. Default 85% — pages earlier than eviction risk to give engineers time to scale before keys are evicted."
  default     = 85
}

variable "redis_network_exceptions_threshold" {
  type        = number
  description = "The number of network exceptions to page the oncall engineer to investigate."
  default     = 500
}

variable "web_api_error_rate_threshold" {
  type        = number
  description = "The error rate to page the oncall engineer for the web/api service."
  default     = 0.05

  validation {
    condition     = var.web_api_error_rate_threshold >= 0 && var.web_api_error_rate_threshold <= 1
    error_message = "The web_api_error_rate_threshold variable must be between 0 and 1."
  }
}

variable "web_api_latency_threshold" {
  type        = number
  description = "The threshold for request latency (in milliseconds) at which to page the oncall engineer for the web/api service. Also the default threshold for internal `@Apdex` annotation."
  default     = 1000
}

variable "web_api_period_threshold" {
  type        = number
  description = "The time window for the request latency monitor query (in minutes) at which to page the oncall engineer for the web/api service."
  default     = 10
}

variable "web_api_latency_aggregator" {
  type        = string
  description = "The space aggregator for the web/api request latency monitor (`faire.servlet.request` is a distribution metric). Use `avg` for mean latency, or a percentile like `p50`/`p95`/`p99`."
  default     = "avg"

  validation {
    condition     = contains(["avg", "p50", "p75", "p90", "p95", "p99"], var.web_api_latency_aggregator)
    error_message = "The web_api_latency_aggregator variable must be one of: avg, p50, p75, p90, p95, p99."
  }
}

variable "web_api_slo_target" {
  type        = number
  description = "The target service level objective for the web/api service. Set to null to turn off. 99.9% targets less than 42min downtime per month."
  default     = 99.9

  validation {
    condition     = var.web_api_slo_target == null ? true : (var.web_api_slo_target >= 0 && var.web_api_slo_target < 100)
    error_message = "The web_api_slo_target variable must be between 0 and 100, or null to turn off."
  }
}

variable "job_error_rate_threshold" {
  type        = number
  description = "The error rate to page the oncall engineer for the worker service for jobs."
  default     = 0.05
}

variable "event_consumer_error_rate_threshold" {
  type        = number
  description = "The error rate to page the oncall engineer for the worker service for event consumers."
  default     = 0.05
}

variable "monolith_distributed_monitor_mode" {
  type        = bool
  description = "When true, skip shared monitors that backend monolith already covers in backend-pillar (per-job abort rate, critical job delay, event consumption delay, critical endpoint error rate). Default false so extracted services keep those monitors."
  default     = false
}

variable "exclude_definitely_bot_from_api_monitors" {
  type        = bool
  description = "When true, excludes Cloudflare definitely_bot traffic (cloudflare.security.bot_protection.bot_score_category:definitely_bot) from the servlet API monitors that carry the tag (the error-rate monitors today; latency once that metric exposes it). Intended for bot-heavy edge services (e.g. web-proxy) to keep non-actionable bot traffic out of their pages. Defaults to false so other services are unaffected."
  default     = false
}

variable "cockroach_cluster_name" {
  type        = string
  description = "CockroachDB cluster name for this service. If provided, standard CRDB monitors will be created for this specific cluster."
  default     = null
}
