-- Apply only to a disposable database after tests/run-social-sql.sh and the committed Beta 43 migration.
-- The base fixture stubs Supabase Auth; PostgREST supplies claims as a JSON object.
create or replace function auth.uid() returns uuid language sql stable as $$
    select nullif(coalesce(nullif(current_setting('request.jwt.claim.sub',true),''),
        auth.jwt()->>'sub'),'')::uuid
$$;
insert into auth.users(id,raw_user_meta_data)
select ('43470000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
    jsonb_build_object('username','restfollow'||i,'adult_confirmed',true,'terms_accepted',true)
from generate_series(1,3) i;
insert into auth.sessions(id,user_id)
select ('43480000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
       ('43470000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid
from generate_series(1,3) i;
