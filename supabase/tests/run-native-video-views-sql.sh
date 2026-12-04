#!/usr/bin/env bash
set -euo pipefail

# Point libpq at a fresh, disposable PostgreSQL database with pg_cron
# installed and shared_preload_libraries configured. No linked project is needed.
bash supabase/tests/run-social-sql.sh
psql -X -v ON_ERROR_STOP=1 -f supabase/migrations/20261204145631_zerochill_native_video_views.sql
psql -X -v ON_ERROR_STOP=1 -f supabase/tests/native_video_views.sql
python3 supabase/tests/native_video_views_concurrency.py
