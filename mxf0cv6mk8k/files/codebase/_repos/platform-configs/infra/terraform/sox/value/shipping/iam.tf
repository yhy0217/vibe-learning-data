# BoEasyPostRatesBackfill writes rate-feature JSONL under
# easypost_rates_for_bo_model/ on the environment's temp bucket. Reads are
# already covered by the bucket policy in platform/shared-s3-buckets.
resource "aws_iam_role_policy" "temp_deleted_after_30_days_easypost_rates_write" {
  name   = "temp-deleted-after-30-days-easypost-rates-write"
  role   = module.faire_misk_app.iam_role_id
  policy = data.aws_iam_policy_document.temp_deleted_after_30_days_easypost_rates_write.json
}

data "aws_iam_policy_document" "temp_deleted_after_30_days_easypost_rates_write" {
  statement {
    effect = "Allow"

    actions = [
      "s3:PutObject",
    ]

    resources = [
      "arn:aws:s3:::${module.common_local_vars.s3_bucket_name_prefix}-temp-deleted-after-30-days/easypost_rates_for_bo_model/*",
    ]
  }
}
