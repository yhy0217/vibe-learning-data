#!/usr/bin/env python3
"""
Estimate CockroachDB Serverless table costs (us-east-1).

Verify current prices at https://www.cockroachlabs.com/pricing/. Pricing
below reflects the Standard offering; Faire runs on the Advanced offering,
which has a more complex pricing model — see the disclaimer printed with
the output.

Storage:    $1.00  / GiB / month  (assumes 3x replication)
RUs:        $1.00  / million Request Units
Compute:    $4.12  / QPS / month  (reads and writes treated equally)

Request Unit costs (approximate):
  Read:   1 RU per 8 KiB read from storage (minimum 1 RU per statement)
  Write:  1 RU per 1 KiB written            (minimum 1 RU per statement)
"""

STORAGE_COST_PER_GIB = 1.00
RU_COST_PER_MILLION = 1.00
COMPUTE_COST_PER_QPS = 4.12  # $/QPS/month

GiB = 1024**3
READ_BYTES_PER_RU = 8 * 1024  # 8 KiB per RU for reads
WRITE_BYTES_PER_RU = 1 * 1024  # 1 KiB per RU for writes

DISCLAIMER = (
    "Disclaimer: this estimate is intended for order-of-magnitude sizing only.\n"
    "Pricing is based on CockroachDB's Standard offering. Faire runs on the\n"
    "Advanced offering, which has a more complex pricing model and is not \n"
    "directly modeled here."
)


def _rus_for_read(row_bytes: int) -> int:
    return max(1, -(-row_bytes // READ_BYTES_PER_RU))  # ceiling division


def _rus_for_write(row_bytes: int) -> int:
    return max(1, -(-row_bytes // WRITE_BYTES_PER_RU))


def estimate(
    avg_row_bytes: int,
    total_rows: int,
    peak_reads_per_sec: float,
    peak_writes_per_sec: float,
) -> None:
    storage_bytes = avg_row_bytes * total_rows
    storage_gib = storage_bytes / GiB
    storage_cost = storage_gib * STORAGE_COST_PER_GIB

    rus_per_read = _rus_for_read(avg_row_bytes)
    rus_per_write = _rus_for_write(avg_row_bytes)

    seconds_per_month = 30 * 24 * 3600
    total_read_rus = peak_reads_per_sec * rus_per_read * seconds_per_month
    total_write_rus = peak_writes_per_sec * rus_per_write * seconds_per_month

    read_cost = (total_read_rus / 1_000_000) * RU_COST_PER_MILLION
    write_cost = (total_write_rus / 1_000_000) * RU_COST_PER_MILLION

    peak_qps = peak_reads_per_sec + peak_writes_per_sec
    compute_cost = peak_qps * COMPUTE_COST_PER_QPS

    total_cost = storage_cost + read_cost + write_cost + compute_cost

    print(f"Storage:       {storage_bytes:,} bytes ({storage_gib:.4f} GiB)")
    print(f"               ${storage_cost:.2f} / month")
    print(
        f"Reads:         {peak_reads_per_sec:.1f} peak QPS  →  {total_read_rus:,.0f} RUs/month  ({rus_per_read} RU/row)"
    )
    print(f"               ${read_cost:.2f} / month")
    print(
        f"Writes:        {peak_writes_per_sec:.1f} peak QPS  →  {total_write_rus:,.0f} RUs/month  ({rus_per_write} RU/row)"
    )
    print(f"               ${write_cost:.2f} / month")
    print(f"Compute:       {peak_qps:.1f} peak QPS  →  ${compute_cost:.2f} / month")
    print(f"Total:         ${total_cost:.2f} / month")
    print()
    print(DISCLAIMER)


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(
        description=(
            "Estimate the monthly CockroachDB Serverless cost for a table.\n\n"
            "Pricing — verify at https://www.cockroachlabs.com/pricing/ using the Standard tier.\n"
            "Faire runs on the Advanced tier, which has a more complex pricing model; this\n"
            "script is intended for order-of-magnitude sizing only.\n"
            "  Storage: $1.00 / GiB / month  (assumes 3x replication)\n"
            "  RUs:     $1.00 / million Request Units\n"
            "  Compute: $4.12  / QPS / month  (reads and writes treated equally)\n\n"
            "Request Unit costs (approximate):\n"
            "  Read:  1 RU per 8 KiB read from storage (minimum 1 RU per statement)\n"
            "  Write: 1 RU per 1 KiB written           (minimum 1 RU per statement)\n\n"
            "Row sizes are in bytes. RUs are always rounded up to the nearest whole\n"
            "unit (e.g. a 10 KiB row costs 2 RUs to read, 10 RUs to write)."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Example:\n"
            "  python cockroach_table_cost.py \\\n"
            "    --avg-row-bytes 512 \\\n"
            "    --total-rows 50000000 \\\n"
            "    --peak-reads-per-sec 500 \\\n"
            "    --peak-writes-per-sec 100"
        ),
    )
    parser.add_argument(
        "--avg-row-bytes",
        type=int,
        required=True,
        help="Average size of a single row, in bytes",
    )
    parser.add_argument(
        "--total-rows",
        type=int,
        required=True,
        help="Total number of rows stored in the table",
    )
    parser.add_argument(
        "--peak-reads-per-sec",
        type=float,
        required=True,
        help="Peak read throughput (reads/sec); provisioned capacity is sized to this",
    )
    parser.add_argument(
        "--peak-writes-per-sec",
        type=float,
        required=True,
        help="Peak write throughput (writes/sec); provisioned capacity is sized to this",
    )
    args = parser.parse_args()

    estimate(
        args.avg_row_bytes,
        args.total_rows,
        args.peak_reads_per_sec,
        args.peak_writes_per_sec,
    )
