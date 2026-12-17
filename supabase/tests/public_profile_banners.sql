-- Read-only check using the deployed constraint, without touching a profile.
do $$
declare
    expression text;
    accepted boolean;
    sample record;
begin
    select pg_get_expr(conbin, conrelid) into strict expression
    from pg_constraint
    where conrelid = 'private.zerochill_profile_style'::regclass
      and conname = 'zerochill_profile_style_banner_preset_check' and convalidated;
    for sample in select * from (values
        ('',true), ('aurora',true), ('lightning',true), ('grid',true),
        ('moonrise',true), ('orbit',true), ('waves',true),
        ('photo_0123456789abcdef0123456789abcdef',true),
        ('photo_0123456789abcdef0123456789abcdef' || chr(10),false),
        ('photo_0123456789abcdef0123456789abcde',false),
        ('photo_0123456789abcdef0123456789abcdeZ',false),
        ('photo_../avatar.jpg',false), ('https://example.invalid/file',false)
    ) t(token, expected) loop
        execute 'select (' || expression || ') from (select $1::text banner_preset) sample'
            into accepted using sample.token;
        if accepted is distinct from sample.expected then raise exception 'Unexpected banner acceptance'; end if;
    end loop;
end $$;
