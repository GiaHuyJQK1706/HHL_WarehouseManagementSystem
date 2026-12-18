-- Smoke sau migrate (Test Plan 3.3.5): kỳ vọng 20 | 5950 | 5 | 4 | 30 | 3
-- Chạy (PowerShell/CMD/bash đều được): docker exec wms-db psql -U wms -d wms -f /scripts/db-smoke.sql
SELECT (SELECT count(*) FROM warehouse)                          AS warehouses,
       (SELECT sum(capacity) FROM warehouse)                     AS total_capacity,
       (SELECT count(*) FROM fail_reason)                        AS fail_reasons,
       (SELECT count(*) FROM users)                              AS users,
       (SELECT count(*) FROM user_warehouse)                     AS user_warehouse,
       (SELECT count(*) FROM flyway_schema_history WHERE success) AS migrations;
