    /*
        Shared fill-SQL pattern: ../FILL_SQL.md (stale_db labels only; this
        table does not use the UNION / window / peer-lag parts).

        Join key: `token` (`@Id`, NOT NULL on CRDB). Entity has no numeric `id` (`@Transient`).
        Static reference data: one-time DMS copy, no write paths in prod.
        CRDB has no VERSION, CREATED_AT or UPDATED_AT, so every run (4h and
        weekly backfill) compares the whole table with no time window or
        delay. stale_db is only labeled for a missing PK.

        One-directional (MySQL -> CRDB): every MySQL row must exist and match
        on CRDB. Rows only on CRDB (`stale_db = 'source'`) are not flagged, so
        the reverse join (Part 2 in FILL_SQL.md) is omitted: it could only add
        CRDB-only rows. Payload diffs (`NULL`) and missing-on-CRDB (`'target'`)
        still alert. Reverse of physical_measurements.

        Compared columns and excludes: tables_config.yaml (resolved at run time).
    */
    SELECT
        '__TABLE_NAME__' AS table_name,
        src.token::varchar AS identifier,
        __SOURCE_ROW_EXPR__ AS source_row,
        __TARGET_ROW_EXPR__ AS service_row,
        CASE
            WHEN tgt.token IS NULL THEN 'target'
        END AS stale_db,
        '__DS_EXPR__'::timestamp_ntz AS ds
    FROM
        production.pickup_supported_postal_codes src
    LEFT JOIN
        shipping.pickup_supported_postal_codes tgt
    ON tgt.token = src.token
    WHERE
        source_row IS DISTINCT FROM service_row
;
