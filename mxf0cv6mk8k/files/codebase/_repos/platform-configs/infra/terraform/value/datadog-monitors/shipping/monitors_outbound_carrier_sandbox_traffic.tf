resource "datadog_monitor" "outbound_carrier_sandbox_host_detected" {
  name = "Shipping: Outbound API call made to carrier sandbox host {{target_host.name}} in production"
  type = "metric alert"

  message = <<EOF
{{#is_alert}}
**An outbound API call was made from production to a shipping carrier's sandbox host instead of its production host.** This usually means a carrier client's base URL config points at sandbox, which can silently return fake success responses while never performing the real carrier action.

**Customer impact:** Depending on the carrier and endpoint, this can mean labels, pickups, or tracking are not actually being created with the carrier even though our systems believe the call succeeded.

**Next steps:**
1. Check `target_host` on the triggering group to identify the affected carrier/endpoint.
2. Find the config controlling that carrier's base URL and confirm it points at production, not sandbox.
3. Fix and redeploy the config immediately — this is a live customer-impacting config regression, not noise.

Triggered at (UTC): {{last_triggered_at}}

@slack-pod-shipping-alerts
{{/is_alert}}

{{#is_recovery}}
**Recovered:** No further outbound calls to a known carrier sandbox host have been detected from production.

@slack-pod-shipping-alerts
{{/is_recovery}}

${local.disclaimer}
EOF

  # Add additional carrier sandbox hosts here as new carrier integrations are added.
  query = "sum(last_5m):sum:faire.shipments.carrier_vendor_request.hit{env:production,target_host:wwwcie.ups.com} by {target_host}.as_count() > 0"

  monitor_thresholds {
    critical = 0
  }

  new_group_delay     = 60
  on_missing_data     = "default"
  priority            = 1
  require_full_window = false

  tags = local.tags
}

