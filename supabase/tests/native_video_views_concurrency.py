"""Exercise concurrent view submissions in the disposable social test database."""
from concurrent.futures import ThreadPoolExecutor
from subprocess import PIPE, run
from threading import Barrier
from uuid import uuid4


def sql(statement, *, check=True):
    return run(
        ["psql", "-XqAt", "-v", "ON_ERROR_STOP=1", "-v", "VERBOSITY=verbose"],
        input=statement, text=True, stdout=PIPE, stderr=PIPE, check=check,
    )


def submit_concurrently(requests):
    start = Barrier(len(requests))

    def submit(request):
        user, keys = request
        rows = ", ".join(
            f"jsonb_build_object('content_key', '{key}', 'view_day', today)" for key in keys
        )
        start.wait(timeout=10)
        return sql(f"""
            begin;
            set local role authenticated;
            set local request.jwt.claim.sub = '{user}';
            select view_count
              from (select (statement_timestamp() at time zone 'UTC')::date as today) day,
                   public.zerochill_record_video_views(jsonb_build_array({rows}), '{user}');
            select pg_sleep(0.1);
            commit;
        """, check=False)

    with ThreadPoolExecutor(max_workers=len(requests)) as pool:
        return list(pool.map(submit, requests))


def main():
    accounts = [str(uuid4()) for _ in range(3)]
    keys = [uuid4().hex + uuid4().hex for _ in range(3)]
    users = ", ".join(f"'{user}'" for user in accounts)
    hex_keys = ", ".join(f"decode('{key}', 'hex')" for key in keys)

    try:
        for user in accounts:
            sql(f"""
                insert into auth.users(id, raw_user_meta_data)
                values ('{user}', jsonb_build_object(
                    'username', 'view_{user[:8]}', 'adult_confirmed', true, 'terms_accepted', true));
            """)
        # Both accounts submit both keys repeatedly, with the input order reversed.
        overlapping = [
            (accounts[i % 2], keys[:2] if i % 2 == 0 else keys[:2][::-1])
            for i in range(8)
        ]
        results = submit_concurrently(overlapping)
        for result in results:
            assert result.returncode == 0, result.stderr
        assert sql(f"""
            select string_agg(view_count::text, ',' order by view_count)
            from private.zerochill_video_view_totals where content_key in ({hex_keys});
        """).stdout.strip() == "2,2"

        # The last concurrent attempt exceeds the rate cap even though all keys are duplicates.
        results = submit_concurrently([(accounts[2], keys[2:])] * 16)
        accepted = [result for result in results if result.returncode == 0]
        rejected = [result for result in results if result.returncode != 0]
        assert len(accepted) == 15 and len(rejected) == 1, [r.stderr for r in rejected]
        assert "PT429" in rejected[0].stderr, rejected[0].stderr
        assert sql(f"""
            select view_count from private.zerochill_video_view_totals
            where content_key = decode('{keys[2]}', 'hex');
        """).stdout.strip() == "1"
        assert sql(f"""
            select count(*) from private.zerochill_video_view_days where user_id in ({users});
        """).stdout.strip() == "5"
    finally:
        sql(f"""
            delete from auth.users where id in ({users});
            delete from private.zerochill_video_view_totals where content_key in ({hex_keys});
        """)
    print("Concurrent view deduplication, shared totals, and rate limit passed.")


if __name__ == "__main__":
    main()
