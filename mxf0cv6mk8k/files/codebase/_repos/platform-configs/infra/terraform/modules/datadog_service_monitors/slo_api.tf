locals {
  # Tofu has a floating point error converting 0.01 to 1%. This rounds things off to 1 decimal place to avoid that.
  error_rate_rounded = format("%.1f", var.web_api_error_rate_threshold * 100)
}

module "slo_api" {
  # Set to null to turn off the SLO completely.
  count = var.web_api_slo_target != null ? 1 : 0

  source  = "spacelift.io/faire/datadog_slo/default"
  version = "2.0.0"

  name        = "[${module.common_local_vars.region_title}] ${local.web_service_name} API"
  description = "For ${var.web_api_slo_target}% of the time, requests should be processed faster than ${var.web_api_latency_threshold} milliseconds with an error rate of less than ${local.error_rate_rounded}%."
  thresholds = {
    timeframe = "30d"
    target    = var.web_api_slo_target
    warning   = 100 - (100 - var.web_api_slo_target) / 2 # Warn at half-way point between target and 100%
  }

  monitor_ids = [datadog_monitor.service_error_rates.id, datadog_monitor.service_latency.id]

  tags = concat(
    local.tags,
    # This is to make sure Datadog can associate the SLO with the APM service.
    ["service:${local.web_service_name}"]
  )
}
