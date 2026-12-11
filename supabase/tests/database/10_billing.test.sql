-- Phase 3: Google Play Billing (products, events, obfuscated account ids, state application,
-- entitlement rules).
begin;
create extension if not exists pgtap with schema extensions;
select plan(98);

-- ══ Fixtures (as table owner) ══
-- Org One: Olga owner, Abe admin, Meg member. Org Two: Zack owner. Org Ent: Erin owner, on a
-- sales-managed enterprise plan.
insert into auth.users (id, email, raw_user_meta_data) values
  ('00000000-0000-0000-0000-000000001001', 'olga@example.com', '{"full_name":"Olga Owner"}'),
  ('00000000-0000-0000-0000-000000001002', 'abe@example.com',  '{"full_name":"Abe Admin"}'),
  ('00000000-0000-0000-0000-000000001003', 'meg@example.com',  '{"full_name":"Meg Member"}'),
  ('00000000-0000-0000-0000-000000001004', 'zack@example.com', '{"full_name":"Zack Other"}'),
  ('00000000-0000-0000-0000-000000001005', 'erin@example.com', '{"full_name":"Erin Enterprise"}');

insert into public.organizations (id, name, created_by) values
  ('10a00000-0000-0000-0000-000000000000', 'Org One', '00000000-0000-0000-0000-000000001001'),
  ('10b00000-0000-0000-0000-000000000000', 'Org Two', '00000000-0000-0000-0000-000000001004'),
  ('10e00000-0000-0000-0000-000000000000', 'Org Ent', '00000000-0000-0000-0000-000000001005');
insert into public.subscriptions (organization_id, tier, status, provider) values
  ('10a00000-0000-0000-0000-000000000000', 'free', 'active', 'none'),
  ('10b00000-0000-0000-0000-000000000000', 'free', 'active', 'none'),
  ('10e00000-0000-0000-0000-000000000000', 'enterprise', 'active', 'manual');

insert into public.organization_members (organization_id, user_id, role, status, joined_at) values
  ('10a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001001', 'owner',  'active', now()),
  ('10a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001002', 'admin',  'active', now()),
  ('10a00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001003', 'member', 'active', now()),
  ('10b00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001004', 'owner',  'active', now()),
  ('10e00000-0000-0000-0000-000000000000', '00000000-0000-0000-0000-000000001005', 'owner',  'active', now());

-- ══ Privileges ══
select ok(not has_function_privilege('anon', 'public.begin_play_purchase(uuid)', 'EXECUTE'),
  'anon cannot execute begin_play_purchase');
select ok(has_function_privilege('authenticated', 'public.begin_play_purchase(uuid)', 'EXECUTE'),
  'authenticated can execute begin_play_purchase');
select ok(has_function_privilege('authenticated', 'public.billing_status(uuid)', 'EXECUTE'),
  'authenticated can execute billing_status');
select ok(not has_function_privilege('authenticated',
  'public.play_apply_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'authenticated cannot execute play_apply_subscription');
select ok(not has_function_privilege('anon',
  'public.play_apply_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'anon cannot execute play_apply_subscription');
select ok(has_function_privilege('service_role',
  'public.play_apply_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'service_role can execute play_apply_subscription');
select ok(not has_function_privilege('authenticated',
  'private.apply_play_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'authenticated cannot execute private.apply_play_subscription');
select ok(has_function_privilege('service_role',
  'private.apply_play_subscription(uuid, text, text, text, timestamptz, uuid, text, text, text, jsonb)', 'EXECUTE'),
  'service_role can execute private.apply_play_subscription');
select ok(not has_function_privilege('authenticated',
  'public.play_record_event(uuid, text, text, text, text, text, text, text, jsonb)', 'EXECUTE'),
  'authenticated cannot execute play_record_event');
select ok(not has_function_privilege('authenticated', 'public.play_account_id(uuid)', 'EXECUTE'),
  'authenticated cannot execute play_account_id');
select ok(not has_function_privilege('authenticated', 'public.play_account_organization(text)', 'EXECUTE'),
  'authenticated cannot execute play_account_organization');
select ok(not has_function_privilege('authenticated', 'private.billing_account_id(uuid)', 'EXECUTE'),
  'authenticated cannot compute account ids directly');
select ok(not has_column_privilege('authenticated', 'public.subscriptions', 'purchase_token', 'SELECT'),
  'purchase_token is not readable by app users');
select ok(not has_table_privilege('authenticated', 'public.billing_products', 'INSERT, UPDATE, DELETE'),
  'app users cannot write billing_products');
select ok(not has_table_privilege('authenticated', 'public.billing_events', 'INSERT, UPDATE, DELETE'),
  'app users cannot write billing_events');
select ok(not has_table_privilege('anon', 'public.billing_products', 'SELECT'), 'anon cannot read billing_products');
select ok(not has_table_privilege('anon', 'public.billing_events', 'SELECT'), 'anon cannot read billing_events');
select ok(not has_table_privilege('service_role', 'public.billing_events', 'UPDATE, DELETE, TRUNCATE'),
  'the service role can only read and append billing events');
select ok(not has_table_privilege('service_role', 'public.billing_products', 'DELETE, TRUNCATE'),
  'the service role cannot delete products');
select ok(not has_function_privilege('anon', 'public.billing_status(uuid)', 'EXECUTE'),
  'anon cannot execute billing_status');
select ok(not has_function_privilege('anon', 'public.play_account_organization(text)', 'EXECUTE'),
  'anon cannot execute play_account_organization');
select ok(not has_table_privilege('authenticated', 'private.billing_settings', 'SELECT'),
  'the account pepper is not readable by app users');

-- ══ Products ══
select results_eq(
  'select product_id, tier::text, period from public.billing_products where active order by product_id',
  $$values ('handover_business_monthly', 'business', 'monthly'), ('handover_business_yearly', 'business', 'yearly'),
           ('handover_pro_monthly', 'pro', 'monthly'), ('handover_pro_yearly', 'pro', 'yearly')$$,
  'four placeholder products are seeded');
select throws_ok($$insert into public.billing_products (product_id, tier, period) values ('ent', 'enterprise', 'yearly')$$,
  '23514', null, 'enterprise is not sold in-app');
select throws_ok($$insert into public.billing_products (product_id, tier, period) values ('free_x', 'free', 'monthly')$$,
  '23514', null, 'free is not a product');
select throws_ok($$insert into public.billing_products (product_id, tier, period) values ('pro_weekly', 'pro', 'weekly')$$,
  '23514', null, 'period must be monthly or yearly');

-- ══ State mapping ══
select is(private.play_state_status('SUBSCRIPTION_STATE_ACTIVE'), 'active', 'ACTIVE → active');
select is(private.play_state_status('SUBSCRIPTION_STATE_IN_GRACE_PERIOD'), 'grace_period', 'IN_GRACE_PERIOD → grace_period');
select is(private.play_state_status('SUBSCRIPTION_STATE_ON_HOLD'), 'on_hold', 'ON_HOLD → on_hold');
select is(private.play_state_status('SUBSCRIPTION_STATE_PAUSED'), 'paused', 'PAUSED → paused');
select is(private.play_state_status('SUBSCRIPTION_STATE_CANCELED'), 'canceled', 'CANCELED → canceled');
select is(private.play_state_status('SUBSCRIPTION_STATE_EXPIRED'), 'expired', 'EXPIRED → expired');
select is(private.play_state_status('SUBSCRIPTION_STATE_PENDING'), null, 'PENDING → no change');
select is(private.play_state_status('SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED'), null, 'PENDING_PURCHASE_CANCELED → no change');
select throws_ok($$select private.play_state_status('SUBSCRIPTION_STATE_UNSPECIFIED')$$, 'P0001', 'INVALID_PLAY_STATE',
  'unknown states are rejected');

-- ══ begin_play_purchase ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001001","role":"authenticated"}';
select ok((public.begin_play_purchase('10a00000-0000-0000-0000-000000000000') ->> 'obfuscated_account_id') ~ '^[0-9a-f]{64}$',
  'owner receives a 64-hex obfuscated account id');
select is(public.begin_play_purchase('10a00000-0000-0000-0000-000000000000'),
  public.begin_play_purchase('10a00000-0000-0000-0000-000000000000'), 'the id is stable');
select ok(position(replace('10a00000-0000-0000-0000-000000000000', '-', '') in
    public.begin_play_purchase('10a00000-0000-0000-0000-000000000000') ->> 'obfuscated_account_id') = 0,
  'the id does not contain the organization uuid');
select throws_ok($$select public.begin_play_purchase('10b00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'owner of one organization cannot purchase for another');
select throws_ok($$select private.billing_account_id('10a00000-0000-0000-0000-000000000000')$$, '42501', null,
  'app users cannot call the account id helper');
select throws_ok($$select purchase_token from public.subscriptions$$, '42501', null,
  'selecting purchase_token is denied');

set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001002","role":"authenticated"}';
select throws_ok($$select public.begin_play_purchase('10a00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'an admin cannot purchase');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001003","role":"authenticated"}';
select throws_ok($$select public.begin_play_purchase('10a00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'a member cannot purchase');
select is((select count(*)::int from public.billing_products), 4, 'members can read the product catalogue');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001005","role":"authenticated"}';
select throws_ok($$select public.begin_play_purchase('10e00000-0000-0000-0000-000000000000')$$, 'P0001',
  'SUBSCRIPTION_MANAGED_MANUALLY', 'an organization on a sales-managed plan cannot buy in-app');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001004","role":"authenticated"}';
select lives_ok($$select public.begin_play_purchase('10b00000-0000-0000-0000-000000000000')$$,
  'owner of Org Two gets an id');
set local request.jwt.claims = '';
select throws_ok($$select public.begin_play_purchase('10a00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'anonymous callers are rejected');
reset role;

select is(public.play_account_organization(private.billing_account_id('10a00000-0000-0000-0000-000000000000')),
  '10a00000-0000-0000-0000-000000000000'::uuid, 'the account id maps back to its organization');
select isnt(private.billing_account_id('10a00000-0000-0000-0000-000000000000'),
  private.billing_account_id('10b00000-0000-0000-0000-000000000000'), 'organizations get different ids');
select is(public.play_account_organization('0000000000000000000000000000000000000000000000000000000000000000'),
  null, 'unknown account ids map to nothing');

-- ══ Applying Play states (as the service role) ══
set local role service_role;

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', '00000000-0000-0000-0000-000000001001', 'verify', 'verify',
    null, '{"purchaseToken":"tok-1","lineItems":[{"productId":"handover_pro_monthly"}],"linkedPurchaseToken":"x"}') ->> 'result',
  'applied', 'an active purchase is applied');
select results_eq(
  $$select tier::text, status::text, provider, product_id, purchase_token, purchased_by
    from public.subscriptions where organization_id = '10a00000-0000-0000-0000-000000000000'$$,
  $$values ('pro', 'active', 'google_play', 'handover_pro_monthly', 'tok-1', '00000000-0000-0000-0000-000000001001'::uuid)$$,
  'the subscription row carries the purchase');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'assets'), 250, 'active pro: 250 assets');
select results_eq(
  $$select source, event_type, result, purchase_token_hash, payload
    from public.billing_events where organization_id = '10a00000-0000-0000-0000-000000000000'$$,
  $$values ('verify', 'verify', 'applied', '65dcf16ea3dfa49069628089eb4a75483070f5584b2a21ee64912b5f621f12da',
            '{"lineItems":[{"productId":"handover_pro_monthly"}]}'::jsonb)$$,
  'the event stores a token hash and a redacted payload');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'verify', 'verify') ->> 'tier',
  'pro', 're-applying the same state is idempotent');
select is((select purchased_by from public.subscriptions where organization_id = '10a00000-0000-0000-0000-000000000000'),
  '00000000-0000-0000-0000-000000001001'::uuid, 'purchased_by survives updates without a purchaser');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_PENDING', null, null, 'play_rtdn', 'SUBSCRIPTION_PENDING') ->> 'result',
  'pending', 'a pending payment changes nothing');
select is((select status::text from public.subscriptions where organization_id = '10a00000-0000-0000-0000-000000000000'),
  'active', 'status is unchanged by PENDING');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_IN_GRACE_PERIOD', now() + interval '3 days', null, 'play_rtdn', 'SUBSCRIPTION_IN_GRACE_PERIOD') ->> 'status',
  'grace_period', 'grace period is recorded');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'members'), 10, 'grace period keeps pro limits');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_ON_HOLD', now() - interval '1 day', null, 'play_rtdn', 'SUBSCRIPTION_ON_HOLD') ->> 'effective_tier',
  'free', 'on hold falls back to free');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'assets'), 25, 'on hold: free asset limit');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_PAUSED', now() + interval '20 days', null, 'play_rtdn', 'SUBSCRIPTION_PAUSED') ->> 'effective_tier',
  'free', 'paused falls back to free');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_CANCELED', now() + interval '10 days', null, 'play_rtdn', 'SUBSCRIPTION_CANCELED') ->> 'status',
  'canceled', 'cancellation is recorded');
select is(private.effective_tier('10a00000-0000-0000-0000-000000000000'), 'pro',
  'canceled but paid up: still pro until the period ends');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'assets'), 250, 'canceled but paid up: pro limits');

update public.subscriptions set current_period_end = now() - interval '1 minute'
  where organization_id = '10a00000-0000-0000-0000-000000000000';
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'assets'), 25,
  'canceled and past the period end: free limits');
update public.subscriptions set current_period_end = null
  where organization_id = '10a00000-0000-0000-0000-000000000000';
select is(private.effective_tier('10a00000-0000-0000-0000-000000000000'), 'free', 'canceled without an end date: free');

select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_EXPIRED', now() - interval '1 day', null, 'play_rtdn', 'SUBSCRIPTION_EXPIRED') ->> 'status',
  'expired', 'expiry is recorded');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'assets'), 25, 'expired: free asset limit');
select is(private.plan_limit('10a00000-0000-0000-0000-000000000000', 'members'), 3, 'expired: free member limit');
select is((select tier::text from public.subscriptions where organization_id = '10a00000-0000-0000-0000-000000000000'),
  'pro', 'the purchased tier is kept for reference; the status decides');

-- Resubscribe with a new token (business), then a late notification for the old token.
select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_business_yearly', 'tok-2',
    'SUBSCRIPTION_STATE_ACTIVE', now() + interval '365 days', '00000000-0000-0000-0000-000000001001', 'verify', 'verify') ->> 'tier',
  'business', 'a new purchase replaces a lapsed one');
select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_pro_monthly', 'tok-1',
    'SUBSCRIPTION_STATE_EXPIRED', now() - interval '1 day', null, 'play_rtdn', 'SUBSCRIPTION_EXPIRED') ->> 'result',
  'ignored_stale_token', 'a lapsed old token does not downgrade the current purchase');
select results_eq(
  $$select tier::text, status::text, purchase_token from public.subscriptions
    where organization_id = '10a00000-0000-0000-0000-000000000000'$$,
  $$values ('business', 'active', 'tok-2')$$, 'the current purchase is untouched');

-- Deduplication by Pub/Sub message id.
select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_business_yearly', 'tok-2',
    'SUBSCRIPTION_STATE_ACTIVE', now() + interval '365 days', null, 'play_rtdn', 'SUBSCRIPTION_RENEWED', 'msg-1') ->> 'result',
  'applied', 'first delivery of a message is applied');
select is(public.play_apply_subscription('10a00000-0000-0000-0000-000000000000', 'handover_business_yearly', 'tok-2',
    'SUBSCRIPTION_STATE_EXPIRED', now(), null, 'play_rtdn', 'SUBSCRIPTION_RENEWED', 'msg-1') ->> 'result',
  'duplicate', 'a redelivered message is a no-op');
select is((select status::text from public.subscriptions where organization_id = '10a00000-0000-0000-0000-000000000000'),
  'active', 'the duplicate did not change the status');
select is((select count(*)::int from public.billing_events where message_id = 'msg-1'), 1, 'one event per message id');
select ok(public.play_record_event(null, 'play_rtdn', 'TEST', 'test', 'msg-2'), 'record_event records a new message');
select ok(not public.play_record_event(null, 'play_rtdn', 'TEST', 'test', 'msg-2'), 'and reports duplicates');

-- One purchase token cannot entitle two organizations.
select throws_ok($$select public.play_apply_subscription('10b00000-0000-0000-0000-000000000000', 'handover_business_yearly',
    'tok-2', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '365 days', null, 'verify', 'verify')$$,
  'P0001', 'PURCHASE_TOKEN_IN_USE', 'a token linked to one organization cannot be applied to another');
select throws_ok($$update public.subscriptions set purchase_token = 'tok-2'
    where organization_id = '10b00000-0000-0000-0000-000000000000'$$,
  '23505', null, 'purchase tokens are unique across organizations');

-- Products and states that are refused.
select throws_ok($$select public.play_apply_subscription('10b00000-0000-0000-0000-000000000000', 'handover_gold',
    'tok-3', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'verify', 'verify')$$,
  'P0001', 'UNKNOWN_PRODUCT', 'unknown products are rejected');
reset role;
update public.billing_products set active = false where product_id = 'handover_pro_yearly';
set local role service_role;
select throws_ok($$select public.play_apply_subscription('10b00000-0000-0000-0000-000000000000', 'handover_pro_yearly',
    'tok-3', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'verify', 'verify')$$,
  'P0001', 'PRODUCT_NOT_AVAILABLE', 'retired products cannot be bought');
select is(public.play_apply_subscription('10b00000-0000-0000-0000-000000000000', 'handover_pro_yearly',
    'tok-3', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'play_rtdn', 'SUBSCRIPTION_RENEWED') ->> 'tier',
  'pro', 'existing subscribers of a retired product keep renewing');
select throws_ok($$select public.play_apply_subscription('10b00000-0000-0000-0000-000000000000', 'handover_pro_monthly',
    'tok-3', 'SUBSCRIPTION_STATE_UNSPECIFIED', now(), null, 'play_rtdn', 'X')$$,
  'P0001', 'INVALID_PLAY_STATE', 'unknown states are rejected when applying');
select throws_ok($$select public.play_apply_subscription('10e00000-0000-0000-0000-000000000000', 'handover_pro_monthly',
    'tok-4', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'verify', 'verify')$$,
  'P0001', 'SUBSCRIPTION_MANAGED_MANUALLY', 'a Play purchase cannot overwrite a sales-managed plan');
select throws_ok($$select public.play_apply_subscription('10e00000-0000-0000-0000-00000000ffff', 'handover_pro_monthly',
    'tok-5', 'SUBSCRIPTION_STATE_ACTIVE', now() + interval '30 days', null, 'verify', 'verify')$$,
  'P0001', 'ORGANIZATION_NOT_FOUND', 'unknown organizations are rejected');
select throws_ok($$update public.billing_events set result = 'x'$$, '42501', null, 'the service role cannot edit billing events');
reset role;
select throws_ok($$update public.billing_events set result = 'x'$$, 'P0001', 'APPEND_ONLY', 'billing events are append-only');

-- ══ Reading billing data as app users ══
set local role authenticated;
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001001","role":"authenticated"}';
select ok((select count(*) from public.billing_events) > 0
    and not exists (select 1 from public.billing_events where organization_id is distinct from '10a00000-0000-0000-0000-000000000000'),
  'the owner sees only their organization''s billing events');
select is(public.billing_status('10a00000-0000-0000-0000-000000000000') ->> 'can_manage', 'true', 'billing_status: owner can manage');
select is(public.billing_status('10a00000-0000-0000-0000-000000000000') ->> 'members_limit', '250', 'billing_status reports the limits');
select ok(not (public.billing_status('10a00000-0000-0000-0000-000000000000') ? 'purchase_token'),
  'billing_status never returns the token');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001002","role":"authenticated"}';
select is((select count(*)::int from public.billing_events), 0, 'an admin does not see billing events');
set local request.jwt.claims = '{"sub":"00000000-0000-0000-0000-000000001003","role":"authenticated"}';
select results_eq($$select public.billing_status('10a00000-0000-0000-0000-000000000000') ->> 'effective_tier',
    public.billing_status('10a00000-0000-0000-0000-000000000000') ->> 'can_manage'$$,
  $$values ('business', 'false')$$, 'billing_status: a member sees the plan but cannot manage it');
select throws_ok($$select public.billing_status('10b00000-0000-0000-0000-000000000000')$$, 'P0001', 'NOT_AUTHORIZED',
  'billing_status is limited to members');
reset role;

select * from finish();
rollback;
