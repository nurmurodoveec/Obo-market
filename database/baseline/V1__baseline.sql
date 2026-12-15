
\restrict R1ynrw6O0r6CkUb5e6Gu6tWh5mRALxa4N9JLhb9utvDbRgmSZ1aXXlAoefoHt6A

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

CREATE TYPE public."DeliveryMethod" AS ENUM (
    'STORE',
    'PARKING',
    'DRIVER',
    'TROLLEY'
);

CREATE TYPE public."FulfillmentSource" AS ENUM (
    'STORE',
    'WAREHOUSE',
    'BOTH'
);

CREATE TYPE public."IdempotencyStatus" AS ENUM (
    'PROCESSING',
    'COMPLETED'
);

CREATE TYPE public."LedgerKind" AS ENUM (
    'OPENING',
    'CHARGE',
    'PAYMENT',
    'ADJUSTMENT'
);

CREATE TYPE public."OrderOrigin" AS ENUM (
    'GUEST',
    'CUSTOMER',
    'EMPLOYEE',
    'ADMIN'
);

CREATE TYPE public."OrderStatus" AS ENUM (
    'NEW',
    'CONFIRMED',
    'PREPARING',
    'READY',
    'DELIVERING',
    'COMPLETED',
    'CANCELLED',
    'PICKING',
    'ISSUED'
);

CREATE TYPE public."OutboxStatus" AS ENUM (
    'PENDING',
    'PROCESSING',
    'SENT',
    'FAILED'
);

CREATE TYPE public."PackType" AS ENUM (
    'A',
    'B'
);

CREATE TYPE public."PaymentMethod" AS ENUM (
    'CASH',
    'CARD',
    'TRANSFER'
);

CREATE TYPE public."PriceTier" AS ENUM (
    'RETAIL',
    'WHOLESALE'
);

CREATE TYPE public."SaleUnit" AS ENUM (
    'BOX',
    'BLOCK',
    'PIECE'
);

CREATE TYPE public."UserRole" AS ENUM (
    'ADMIN',
    'EMPLOYEE',
    'CUSTOMER'
);

CREATE FUNCTION public.obo_assert_catalog_prices(p_product_id uuid) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE p_pack "PackType"; p_active boolean; price_count integer;
BEGIN
  SELECT pack_type,active INTO p_pack,p_active FROM products WHERE id=p_product_id;
  IF NOT FOUND THEN RETURN; END IF;
  IF EXISTS (
    SELECT 1 FROM product_prices pp JOIN products p ON p.id=pp.product_id WHERE p.id=p_product_id AND
    ((p.pack_type='A' AND pp.unit='BLOCK' AND pp.price_uzs::numeric*2<p.pieces_per_block) OR
     (p.pack_type='B' AND pp.unit='BOX' AND pp.price_uzs::numeric*2<p.pieces_per_box))
  ) OR EXISTS (
    SELECT 1 FROM customer_price_overrides cpo JOIN products p ON p.id=cpo.product_id WHERE p.id=p_product_id AND
    ((p.pack_type='A' AND cpo.unit='BLOCK' AND cpo.special_price_uzs::numeric*2<p.pieces_per_block) OR
     (p.pack_type='B' AND cpo.unit='BOX' AND cpo.special_price_uzs::numeric*2<p.pieces_per_box))
  ) THEN
    RAISE EXCEPTION 'Derived piece price must round to a positive integer UZS' USING ERRCODE='23514';
  END IF;
  IF NOT p_active THEN RETURN; END IF;
  -- Existing tier/unit uniqueness and enum/FK constraints bound optional B PIECE rows.
  SELECT count(*) INTO price_count FROM product_prices WHERE product_id=p_product_id AND
    (unit='BOX' OR (p_pack='A' AND unit='BLOCK'));
  IF price_count<>(CASE WHEN p_pack='A' THEN 4 ELSE 2 END) THEN
    RAISE EXCEPTION 'Active product requires all independent tier/unit prices' USING ERRCODE='23514';
  END IF;
END $$;

CREATE FUNCTION public.obo_assert_employee_picking_revision(p_order uuid, p_revision integer) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE actor_role "UserRole";
BEGIN
 SELECT u.role INTO actor_role FROM order_revisions r JOIN users u ON u.id=r.actor_id WHERE r.order_id=p_order AND r.revision=p_revision;
 IF actor_role IS DISTINCT FROM 'EMPLOYEE'::"UserRole" OR p_revision<=1 THEN RETURN; END IF;
 IF EXISTS(
  WITH prior AS (SELECT * FROM order_items WHERE order_id=p_order AND revision=p_revision-1),
       following AS (SELECT * FROM order_items WHERE order_id=p_order AND revision=p_revision)
  SELECT 1 FROM prior p FULL JOIN following n ON p.position=n.position WHERE
   (p.position,p.product_id,p.sku_snapshot,p.name_ru_snapshot,p.name_uz_snapshot,p.name_en_snapshot,p.name_uzc_snapshot,p.pack_type_snapshot,p.pieces_per_box_snapshot,p.blocks_per_box_snapshot,p.pieces_per_block_snapshot,p.unit,p.quantity,p.unit_price_uzs,p.line_total_uzs,p.variant_id,p.variant_kind_snapshot,p.variant_name_ru_snapshot,p.variant_name_uz_snapshot,p.variant_name_uzc_snapshot,p.variant_name_en_snapshot)
   IS DISTINCT FROM
   (n.position,n.product_id,n.sku_snapshot,n.name_ru_snapshot,n.name_uz_snapshot,n.name_en_snapshot,n.name_uzc_snapshot,n.pack_type_snapshot,n.pieces_per_box_snapshot,n.blocks_per_box_snapshot,n.pieces_per_block_snapshot,n.unit,n.quantity,n.unit_price_uzs,n.line_total_uzs,n.variant_id,n.variant_kind_snapshot,n.variant_name_ru_snapshot,n.variant_name_uz_snapshot,n.variant_name_uzc_snapshot,n.variant_name_en_snapshot)
 ) THEN RAISE EXCEPTION 'Employee picking revision cannot change immutable commercial contents' USING ERRCODE='23514'; END IF;
END $$;

CREATE FUNCTION public.obo_assert_order_revision(p_order_id uuid, p_revision integer) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE snapshot_total bigint; item_total numeric; item_count bigint;
BEGIN
  SELECT total_uzs INTO snapshot_total FROM order_revisions WHERE order_id = p_order_id AND revision = p_revision;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Order revision is required' USING ERRCODE = '23514';
  END IF;
  SELECT count(*), sum(line_total_uzs::numeric) INTO item_count, item_total
    FROM order_items WHERE order_id = p_order_id AND revision = p_revision;
  IF item_count = 0 OR item_total IS DISTINCT FROM snapshot_total::numeric THEN
    RAISE EXCEPTION 'Order revision total does not match immutable items' USING ERRCODE = '23514';
  END IF;
END $$;

CREATE FUNCTION public.obo_assert_user_profile(p_user_id uuid) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE expected_role "UserRole"; customer_exists boolean; employee_exists boolean;
BEGIN
  SELECT role INTO expected_role FROM users WHERE id = p_user_id;
  IF NOT FOUND THEN RETURN; END IF;
  SELECT EXISTS(SELECT 1 FROM customers WHERE user_id = p_user_id),
         EXISTS(SELECT 1 FROM employees WHERE user_id = p_user_id) INTO customer_exists, employee_exists;
  IF (expected_role = 'CUSTOMER' AND (NOT customer_exists OR employee_exists)) OR
     (expected_role = 'EMPLOYEE' AND (NOT employee_exists OR customer_exists)) OR
     (expected_role = 'ADMIN' AND (customer_exists OR employee_exists)) THEN
    RAISE EXCEPTION 'User profile does not match role' USING ERRCODE = '23514';
  END IF;
END $$;

CREATE FUNCTION public.obo_audit_actor_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE actual_role "UserRole";
BEGIN
  IF NEW.actor_id IS NOT NULL THEN
    SELECT role INTO actual_role FROM users WHERE id = NEW.actor_id;
    IF actual_role IS DISTINCT FROM NEW.actor_role THEN
      RAISE EXCEPTION 'Audit actor role mismatch' USING ERRCODE = '23514';
    END IF;
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_auth_credentials_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.credential_version IS DISTINCT FROM OLD.credential_version AND NEW.credential_version::bigint <> OLD.credential_version::bigint + 1 THEN
    RAISE EXCEPTION 'Credential versions must advance exactly once' USING ERRCODE='23514';
  END IF;
  IF (NEW.password_hash,NEW.enabled,NEW.must_change_password,NEW.phone,NEW.login) IS DISTINCT FROM
     (OLD.password_hash,OLD.enabled,OLD.must_change_password,OLD.phone,OLD.login) AND
     NEW.credential_version::bigint <> OLD.credential_version::bigint + 1 THEN
    RAISE EXCEPTION 'Credential changes require a new credential version' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_auth_revoke_credentials_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.credential_version IS DISTINCT FROM OLD.credential_version THEN
    UPDATE auth_sessions SET revoked_at = GREATEST(created_at, NEW.updated_at, statement_timestamp())
      WHERE user_id = NEW.id AND revoked_at IS NULL;
  END IF;
  RETURN NULL;
END $$;

CREATE FUNCTION public.obo_auth_session_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (NEW.id, NEW.token_hash, NEW.csrf_token, NEW.user_id, NEW.credential_version, NEW.created_at, NEW.expires_at) IS DISTINCT FROM
     (OLD.id, OLD.token_hash, OLD.csrf_token, OLD.user_id, OLD.credential_version, OLD.created_at, OLD.expires_at) OR
     (OLD.revoked_at IS NOT NULL AND NEW.revoked_at IS DISTINCT FROM OLD.revoked_at) OR
     NEW.last_seen_at < OLD.last_seen_at THEN
    RAISE EXCEPTION 'Session identity is immutable; rotate to create a new session' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_catalog_import_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (NEW.id, NEW.token_hash, NEW.actor_user_id, NEW.credential_version, NEW.source_hash, NEW.rows_json, NEW.created_at, NEW.expires_at) IS DISTINCT FROM
     (OLD.id, OLD.token_hash, OLD.actor_user_id, OLD.credential_version, OLD.source_hash, OLD.rows_json, OLD.created_at, OLD.expires_at) OR
     (OLD.applied_at IS NOT NULL AND NEW IS DISTINCT FROM OLD) THEN
    RAISE EXCEPTION 'Import preview identity and completed result are immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_catalog_prices_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_TABLE_NAME = 'products' THEN
    IF TG_OP <> 'DELETE' THEN PERFORM obo_assert_catalog_prices(NEW.id); END IF;
    IF TG_OP <> 'INSERT' THEN PERFORM obo_assert_catalog_prices(OLD.id); END IF;
  ELSE
    IF TG_OP <> 'DELETE' THEN PERFORM obo_assert_catalog_prices(NEW.product_id); END IF;
    IF TG_OP <> 'INSERT' THEN PERFORM obo_assert_catalog_prices(OLD.product_id); END IF;
  END IF;
  RETURN NULL;
END $$;

CREATE FUNCTION public.obo_checkout_order_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.checkout_quote_hash IS DISTINCT FROM OLD.checkout_quote_hash THEN
    RAISE EXCEPTION 'An order checkout identity is immutable' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_customer_profile_version_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.profile_version IS DISTINCT FROM OLD.profile_version AND
     NEW.profile_version::bigint <> OLD.profile_version::bigint + 1 THEN
    RAISE EXCEPTION 'Customer profile versions must advance exactly once' USING ERRCODE = '23514';
  END IF;
  IF NEW.display_name IS DISTINCT FROM OLD.display_name AND
     NEW.profile_version::bigint <> OLD.profile_version::bigint + 1 THEN
    RAISE EXCEPTION 'Customer profile changes require a new profile version' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_employee_picking_revision_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$ BEGIN
 PERFORM obo_assert_employee_picking_revision(NEW.order_id,NEW.revision); RETURN NULL;
END $$;

CREATE FUNCTION public.obo_employee_profile_version_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.profile_version IS DISTINCT FROM OLD.profile_version AND NEW.profile_version::bigint <> OLD.profile_version::bigint + 1 THEN
    RAISE EXCEPTION 'Employee profile versions must advance exactly once' USING ERRCODE='23514';
  END IF;
  IF NEW.display_name IS DISTINCT FROM OLD.display_name AND NEW.profile_version::bigint <> OLD.profile_version::bigint + 1 THEN
    RAISE EXCEPTION 'Employee profile changes require a version' USING ERRCODE='23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_idempotency_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (NEW.id, NEW.scope, NEW.key, NEW.request_hash, NEW.actor_id, NEW.created_at, NEW.expires_at) IS DISTINCT FROM
     (OLD.id, OLD.scope, OLD.key, OLD.request_hash, OLD.actor_id, OLD.created_at, OLD.expires_at) OR
     (OLD.status = 'COMPLETED' AND NEW IS DISTINCT FROM OLD) THEN
    RAISE EXCEPTION 'Idempotency identity and completed result are immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_inventory_balance_item() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE item_kind text;
BEGIN
  SELECT kind INTO item_kind FROM inventory_stock_items WHERE id=NEW.stock_item_id FOR SHARE;
  IF item_kind='COMPOSITE' THEN RAISE EXCEPTION 'Composite assortment consumes component stock and cannot hold its own balance' USING ERRCODE='23514'; END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_inventory_item_identity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (OLD.id,OLD.product_id,OLD.kind,OLD.code,OLD.created_at) IS DISTINCT FROM (NEW.id,NEW.product_id,NEW.kind,NEW.code,NEW.created_at) THEN
    RAISE EXCEPTION 'Inventory item identity and kind are immutable; archive and create a new item' USING ERRCODE='23514';
  END IF; RETURN NEW;
END $$;

CREATE FUNCTION public.obo_ledger_relations_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE payment_customer uuid; payment_order uuid; payment_amount bigint; payment_operation uuid; order_customer uuid;
BEGIN
  IF NEW.order_id IS NOT NULL THEN
    SELECT customer_id INTO order_customer FROM orders WHERE id = NEW.order_id;
    IF order_customer IS DISTINCT FROM NEW.customer_id THEN
      RAISE EXCEPTION 'Ledger customer does not own order' USING ERRCODE = '23514';
    END IF;
  END IF;
  IF NEW.kind = 'PAYMENT' THEN
    SELECT customer_id, order_id, amount_uzs, operation_id INTO payment_customer, payment_order, payment_amount, payment_operation
      FROM order_payments WHERE id = NEW.payment_id;
    IF payment_customer IS DISTINCT FROM NEW.customer_id OR payment_order IS DISTINCT FROM NEW.order_id OR
       -payment_amount::numeric IS DISTINCT FROM NEW.amount_uzs::numeric OR payment_operation IS DISTINCT FROM NEW.operation_id THEN
      RAISE EXCEPTION 'Ledger payment must match immutable payment' USING ERRCODE = '23514';
    END IF;
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_order_creator_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE creator_role "UserRole"; profile_user uuid;
BEGIN
  IF TG_OP = 'UPDATE' AND
     (NEW.id, NEW.number, NEW.public_token_hash, NEW.origin, NEW.customer_id, NEW.created_by_employee_id, NEW.created_by_id, NEW.created_at) IS DISTINCT FROM
     (OLD.id, OLD.number, OLD.public_token_hash, OLD.origin, OLD.customer_id, OLD.created_by_employee_id, OLD.created_by_id, OLD.created_at) THEN
    RAISE EXCEPTION 'Order identity, ownership and creator are immutable' USING ERRCODE = '23514';
  END IF;
  IF NEW.origin = 'GUEST' THEN RETURN NEW; END IF;
  SELECT role INTO creator_role FROM users WHERE id = NEW.created_by_id;
  IF NEW.origin = 'CUSTOMER' THEN
    SELECT user_id INTO profile_user FROM customers WHERE id = NEW.customer_id;
    IF creator_role IS DISTINCT FROM 'CUSTOMER'::"UserRole" OR profile_user IS DISTINCT FROM NEW.created_by_id THEN
      RAISE EXCEPTION 'Customer order creator mismatch' USING ERRCODE = '23514';
    END IF;
  ELSIF NEW.origin = 'EMPLOYEE' THEN
    SELECT user_id INTO profile_user FROM employees WHERE id = NEW.created_by_employee_id;
    IF creator_role IS DISTINCT FROM 'EMPLOYEE'::"UserRole" OR profile_user IS DISTINCT FROM NEW.created_by_id THEN
      RAISE EXCEPTION 'Employee order creator mismatch' USING ERRCODE = '23514';
    END IF;
  ELSIF creator_role IS DISTINCT FROM 'ADMIN'::"UserRole" THEN
    RAISE EXCEPTION 'Admin order creator mismatch' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_order_return_integrity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE r order_returns%ROWTYPE;o orders%ROWTYPE;m inventory_movements%ROWTYPE;rid uuid;max_credit numeric;actual_credit numeric;
BEGIN
 IF TG_TABLE_NAME='order_returns' THEN rid=NEW.id; ELSE rid=NEW.return_id; END IF;
 SELECT * INTO r FROM order_returns WHERE id=rid;
 SELECT * INTO o FROM orders WHERE id=r.order_id FOR UPDATE;
 SELECT * INTO m FROM inventory_movements WHERE id=r.movement_id;
 IF o.status<>'ISSUED' OR o.inventory_workflow<>'V5' OR o.current_revision<>r.issued_revision OR o.version<r.order_version OR m.kind<>'ORDER_RETURN' OR m.order_id<>o.id OR m.operation_id<>r.operation_id OR m.actor_id<>r.actor_id OR m.request_hash<>r.request_hash OR m.reason<>r.reason THEN
  RAISE EXCEPTION 'Return must bind an issued V5 order and matching immutable movement' USING ERRCODE='23514';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM order_return_items WHERE return_id=r.id) OR NOT EXISTS(SELECT 1 FROM order_inventory_commits WHERE order_id=o.id) OR EXISTS(SELECT 1 FROM inventory_movements WHERE order_id=o.id AND kind='ORDER_REVERSE') THEN
  RAISE EXCEPTION 'Return requires original non-reversed allocations' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM order_return_items ri JOIN order_inventory_allocations a ON a.id=ri.allocation_id JOIN inventory_stock_items i ON i.id=a.stock_item_id JOIN inventory_locations l ON l.id=ri.destination_location_id WHERE ri.return_id=r.id AND (a.order_id<>o.id OR NOT i.active OR i.kind='COMPOSITE' OR NOT l.active))
 OR EXISTS(SELECT 1 FROM order_inventory_allocations a JOIN order_return_items ri ON ri.allocation_id=a.id WHERE a.order_id=o.id GROUP BY a.id,a.quantity_pieces HAVING sum(ri.quantity_pieces::numeric)>a.quantity_pieces)
 THEN RAISE EXCEPTION 'Returned pieces exceed original issued allocation' USING ERRCODE='23514'; END IF;
 SELECT COALESCE(sum(floor(oi.line_total_uzs::numeric*returned.qty/issued.qty)),0) INTO max_credit
 FROM order_items oi
 JOIN(SELECT position,sum(quantity_pieces::numeric) qty FROM order_inventory_allocations WHERE order_id=o.id GROUP BY position)issued ON issued.position=oi.position
 JOIN(SELECT a.position,sum(ri.quantity_pieces::numeric) qty FROM order_inventory_allocations a JOIN order_return_items ri ON ri.allocation_id=a.id WHERE a.order_id=o.id GROUP BY a.position)returned ON returned.position=oi.position
 WHERE oi.order_id=o.id AND oi.revision=r.issued_revision;
 SELECT COALESCE(sum(credit_due_uzs::numeric),0) INTO actual_credit FROM order_returns WHERE order_id=o.id;
 IF actual_credit>max_credit THEN RAISE EXCEPTION 'Pending return credits exceed proportional issued value' USING ERRCODE='23514'; END IF;
 IF EXISTS(
   SELECT 1 FROM (SELECT a.stock_item_id,ri.destination_location_id AS location_id,sum(ri.quantity_pieces::numeric) AS qty
    FROM order_return_items ri JOIN order_inventory_allocations a ON a.id=ri.allocation_id WHERE ri.return_id=r.id GROUP BY a.stock_item_id,ri.destination_location_id) expected
   FULL JOIN (SELECT * FROM inventory_movement_legs WHERE movement_id=r.movement_id)l ON l.stock_item_id=expected.stock_item_id AND l.location_id=expected.location_id
   WHERE expected.stock_item_id IS NULL OR l.id IS NULL OR l.quantity_delta::numeric<>expected.qty
 ) THEN RAISE EXCEPTION 'Return movement must exactly match returned components and destinations' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;

CREATE FUNCTION public.obo_order_revision_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE snapshot_total bigint; current_order orders%ROWTYPE;
BEGIN
  IF TG_TABLE_NAME = 'orders' THEN
    SELECT * INTO current_order FROM orders WHERE id = NEW.id;
    IF NOT FOUND THEN RETURN NULL; END IF;
    PERFORM obo_assert_order_revision(current_order.id, current_order.current_revision);
    SELECT total_uzs INTO snapshot_total FROM order_revisions WHERE order_id = current_order.id AND revision = current_order.current_revision;
    IF current_order.total_uzs IS DISTINCT FROM snapshot_total THEN
      RAISE EXCEPTION 'Current order total must match immutable revision' USING ERRCODE = '23514';
    END IF;
  ELSE
    PERFORM obo_assert_order_revision(NEW.order_id, NEW.revision);
  END IF;
  RETURN NULL;
END $$;

CREATE FUNCTION public.obo_outbox_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_OP = 'DELETE' OR TG_OP = 'TRUNCATE' THEN
    RAISE EXCEPTION 'Outbox events cannot be deleted' USING ERRCODE = '23514';
  END IF;
  IF (NEW.id, NEW.event_id, NEW.event_key, NEW.channel, NEW.payload, NEW.created_at) IS DISTINCT FROM
     (OLD.id, OLD.event_id, OLD.event_key, OLD.channel, OLD.payload, OLD.created_at) THEN
    RAISE EXCEPTION 'Outbox event identity and payload are immutable' USING ERRCODE = '23514';
  END IF;
  IF OLD.status = 'SENT' AND (NEW.status IS DISTINCT FROM OLD.status OR NEW.sent_at IS DISTINCT FROM OLD.sent_at) THEN
    RAISE EXCEPTION 'Delivered outbox events cannot be reopened' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_payment_correction_integrity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE p order_payments%ROWTYPE; previous_amount BIGINT; previous_revision INTEGER; movement NUMERIC; a customer_ledger%ROWTYPE;
BEGIN
 SELECT * INTO p FROM order_payments WHERE id=NEW.payment_id FOR UPDATE;
 SELECT amount_uzs,revision INTO previous_amount,previous_revision FROM payment_corrections WHERE payment_id=NEW.payment_id ORDER BY revision DESC LIMIT 1;
 IF NOT FOUND THEN previous_amount:=p.amount_uzs; previous_revision:=0; END IF;
 IF NEW.revision<>previous_revision+1 THEN RAISE EXCEPTION 'Payment correction revision must be consecutive' USING ERRCODE='23514'; END IF;
 movement:=previous_amount::numeric-NEW.amount_uzs::numeric;
 IF p.customer_id IS NULL AND movement<>0 THEN RAISE EXCEPTION 'Guest amount correction requires unsupported refund or debt' USING ERRCODE='23514'; END IF;
 IF movement=0 THEN
  IF NEW.adjustment_id IS NOT NULL THEN RAISE EXCEPTION 'Metadata-only correction must not move debt' USING ERRCODE='23514'; END IF;
 ELSE
  IF NEW.adjustment_id IS NULL THEN RAISE EXCEPTION 'Amount correction requires compensating adjustment' USING ERRCODE='23514'; END IF;
  SELECT * INTO a FROM customer_ledger WHERE id=NEW.adjustment_id;
  IF a.customer_id IS DISTINCT FROM p.customer_id OR a.order_id IS DISTINCT FROM p.order_id OR a.kind<>'ADJUSTMENT' OR a.amount_uzs::numeric<>movement OR a.operation_id<>NEW.operation_id THEN
   RAISE EXCEPTION 'Correction adjustment must match payment owner and amount delta' USING ERRCODE='23514';
  END IF;
 END IF;
 RETURN NEW;
END $$;

CREATE FUNCTION public.obo_payment_relations_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE order_customer uuid;
BEGIN
  IF NEW.order_id IS NOT NULL AND NEW.customer_id IS NOT NULL THEN
    SELECT customer_id INTO order_customer FROM orders WHERE id = NEW.order_id;
    IF order_customer IS DISTINCT FROM NEW.customer_id THEN
      RAISE EXCEPTION 'Payment customer does not own order' USING ERRCODE = '23514';
    END IF;
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_profile_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (NEW.id, NEW.user_id, NEW.role, NEW.created_at) IS DISTINCT FROM (OLD.id, OLD.user_id, OLD.role, OLD.created_at) THEN
    RAISE EXCEPTION 'Profile identity and user ownership are immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_reject_history_mutation() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  RAISE EXCEPTION 'Historical records are append-only; append a revision or compensating entry' USING ERRCODE = '23514';
END $$;

CREATE FUNCTION public.obo_revision_actor_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE actual_role "UserRole"; o orders%ROWTYPE;
BEGIN
 IF NEW.revision > 1 THEN
  SELECT role INTO actual_role FROM users WHERE id=NEW.actor_id;
  IF actual_role='ADMIN' THEN RETURN NEW; END IF;
  SELECT * INTO o FROM orders WHERE id=NEW.order_id;
  IF actual_role IS DISTINCT FROM 'EMPLOYEE'::"UserRole" OR o.inventory_workflow<>'V5' OR o.status NOT IN ('CONFIRMED','PICKING','READY') OR NOT EXISTS(
   SELECT 1 FROM employees e JOIN employee_role_assignments a ON a.employee_id=e.id JOIN employee_roles r ON r.id=a.role_id AND r.active
   JOIN employee_role_permissions p ON p.role_id=r.id AND p.permission='orders.pick' JOIN users u ON u.id=e.user_id AND u.enabled
   WHERE e.user_id=NEW.actor_id
  ) THEN RAISE EXCEPTION 'Order revision requires an authorized administrator or V5 picking actor' USING ERRCODE='23514'; END IF;
 END IF; RETURN NEW;
END $$;

CREATE FUNCTION public.obo_settlement_integrity() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE o orders%ROWTYPE; p order_payments%ROWTYPE; charge customer_ledger%ROWTYPE;
BEGIN
 SELECT * INTO o FROM orders WHERE id=NEW.order_id;
 IF NOT ((o.inventory_workflow='LEGACY' AND o.status='COMPLETED') OR (o.inventory_workflow='V5' AND o.status='ISSUED'))
    OR o.current_revision<>NEW.revision OR o.total_uzs<>NEW.total_uzs OR (o.customer_id IS NULL AND NEW.initial_paid_uzs<>NEW.total_uzs) THEN
  RAISE EXCEPTION 'Settlement requires a completed or issued bound revision and no guest debt' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM order_payments WHERE order_id=o.id AND id IS DISTINCT FROM NEW.payment_id) OR
    EXISTS(SELECT 1 FROM customer_ledger WHERE order_id=o.id AND id IS DISTINCT FROM NEW.charge_id) THEN
  RAISE EXCEPTION 'Legacy financial records require explicit review before settlement' USING ERRCODE='23514';
 END IF;
 IF NEW.payment_id IS NOT NULL THEN
  SELECT * INTO p FROM order_payments WHERE id=NEW.payment_id;
  IF p.order_id IS DISTINCT FROM o.id OR p.customer_id IS DISTINCT FROM o.customer_id OR p.amount_uzs<>NEW.initial_paid_uzs OR p.operation_id<>NEW.operation_id THEN
   RAISE EXCEPTION 'Initial payment must match settlement' USING ERRCODE='23514';
  END IF;
 END IF;
 IF NEW.charge_id IS NOT NULL THEN
  SELECT * INTO charge FROM customer_ledger WHERE id=NEW.charge_id;
  IF charge.customer_id IS DISTINCT FROM o.customer_id OR charge.order_id IS DISTINCT FROM o.id OR charge.kind<>'CHARGE' OR charge.amount_uzs::numeric<>NEW.total_uzs::numeric-NEW.initial_paid_uzs::numeric OR charge.operation_id<>NEW.operation_id THEN
   RAISE EXCEPTION 'Only unpaid residual may be charged' USING ERRCODE='23514';
  END IF;
 END IF;
 RETURN NEW;
END $$;

CREATE FUNCTION public.obo_user_identity_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF (NEW.id, NEW.role, NEW.created_at) IS DISTINCT FROM (OLD.id, OLD.role, OLD.created_at) THEN
    RAISE EXCEPTION 'User identity and role are immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.obo_user_profile_trigger() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF TG_TABLE_NAME = 'users' THEN
    IF TG_OP <> 'DELETE' THEN PERFORM obo_assert_user_profile(NEW.id); END IF;
    IF TG_OP <> 'INSERT' THEN PERFORM obo_assert_user_profile(OLD.id); END IF;
  ELSE
    IF TG_OP <> 'DELETE' THEN PERFORM obo_assert_user_profile(NEW.user_id); END IF;
    IF TG_OP <> 'INSERT' THEN PERFORM obo_assert_user_profile(OLD.user_id); END IF;
  END IF;
  RETURN NULL;
END $$;

CREATE FUNCTION public.obo_v5_order_workflow_immutable() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
  IF NEW.inventory_workflow IS DISTINCT FROM OLD.inventory_workflow THEN
    RAISE EXCEPTION 'Order inventory workflow is immutable';
  END IF;
  RETURN NEW;
END $$;

CREATE FUNCTION public.payment_qr_asset_immutable() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN RAISE EXCEPTION 'Payment QR asset history is immutable'; END $$;

SET default_tablespace = '';

SET default_table_access_method = heap;

CREATE TABLE public.audit_log (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    actor_id uuid,
    actor_role public."UserRole",
    action character varying(100) NOT NULL,
    entity_type character varying(80) NOT NULL,
    entity_id character varying(100) NOT NULL,
    before jsonb,
    after jsonb,
    reason character varying(2000),
    request_id character varying(100),
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT audit_identity_check CHECK (((length(btrim((action)::text)) > 0) AND (length(btrim((entity_type)::text)) > 0) AND (length(btrim((entity_id)::text)) > 0) AND (((actor_id IS NULL) AND (actor_role IS NULL)) OR ((actor_id IS NOT NULL) AND (actor_role IS NOT NULL)))))
);

CREATE TABLE public.auth_rate_limit_buckets (
    key character(64) NOT NULL,
    window_start timestamp(3) with time zone NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    CONSTRAINT auth_rate_limit_buckets_key_check CHECK ((key ~ '^[0-9a-f]{64}$'::text)),
    CONSTRAINT auth_rate_limit_buckets_window_check CHECK (((attempts >= 0) AND (expires_at > window_start)))
);

CREATE TABLE public.auth_sessions (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    token_hash character(64) NOT NULL,
    csrf_token character varying(43) NOT NULL,
    user_id uuid NOT NULL,
    credential_version integer NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    last_seen_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    revoked_at timestamp(3) with time zone,
    CONSTRAINT auth_sessions_lifecycle_check CHECK (((credential_version > 0) AND (expires_at > created_at) AND (last_seen_at >= created_at) AND (last_seen_at < expires_at) AND ((revoked_at IS NULL) OR (revoked_at >= created_at)))),
    CONSTRAINT auth_sessions_token_check CHECK (((token_hash ~ '^[0-9a-f]{64}$'::text) AND ((csrf_token)::text ~ '^[A-Za-z0-9_-]{43}$'::text)))
);

CREATE TABLE public.catalog_import_previews (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    token_hash character(64) NOT NULL,
    actor_user_id uuid NOT NULL,
    credential_version integer NOT NULL,
    source_hash character(64) NOT NULL,
    rows_json jsonb NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    applied_at timestamp(3) with time zone,
    result_json jsonb,
    CONSTRAINT catalog_import_previews_value_check CHECK (((token_hash ~ '^[0-9a-f]{64}$'::text) AND (source_hash ~ '^[0-9a-f]{64}$'::text) AND (credential_version > 0) AND (expires_at > created_at) AND (jsonb_typeof(rows_json) = 'array'::text) AND ((jsonb_array_length(rows_json) >= 1) AND (jsonb_array_length(rows_json) <= 2000)) AND (((applied_at IS NULL) AND (result_json IS NULL)) OR ((applied_at IS NOT NULL) AND (result_json IS NOT NULL) AND (applied_at >= created_at)))))
);

CREATE TABLE public.categories (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    name_ru character varying(200) NOT NULL,
    name_uz character varying(200) NOT NULL,
    sort_order integer DEFAULT 0 NOT NULL,
    active boolean DEFAULT true NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    name_uzc character varying(200),
    name_en character varying(200),
    CONSTRAINT categories_names_check CHECK (((sort_order >= 0) AND ((length(btrim((name_uz)::text)) > 0) OR (length(btrim((name_ru)::text)) > 0) OR (length(btrim((COALESCE(name_uzc, ''::character varying))::text)) > 0) OR (length(btrim((COALESCE(name_en, ''::character varying))::text)) > 0)))),
    CONSTRAINT categories_version_check CHECK ((version > 0))
);

CREATE TABLE public.checkout_contexts (
    token_hash character(64) NOT NULL,
    csrf_token character varying(43) NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    CONSTRAINT checkout_context_identity_check CHECK (((token_hash ~ '^[0-9a-f]{64}$'::text) AND ((csrf_token)::text ~ '^[A-Za-z0-9_-]{43}$'::text) AND (expires_at > created_at)))
);

CREATE TABLE public.checkout_quotes (
    token_hash character(64) NOT NULL,
    actor_user_id uuid,
    actor_session_hash character(64),
    credential_version integer,
    guest_context_hash character(64),
    request_json jsonb NOT NULL,
    snapshot_json jsonb NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    CONSTRAINT checkout_quote_identity_check CHECK (((token_hash ~ '^[0-9a-f]{64}$'::text) AND (expires_at > created_at) AND (((actor_user_id IS NOT NULL) AND (actor_session_hash IS NOT NULL) AND (actor_session_hash ~ '^[0-9a-f]{64}$'::text) AND (credential_version IS NOT NULL) AND (credential_version > 0) AND (guest_context_hash IS NULL)) OR ((actor_user_id IS NULL) AND (actor_session_hash IS NULL) AND (credential_version IS NULL) AND (guest_context_hash IS NOT NULL) AND (guest_context_hash ~ '^[0-9a-f]{64}$'::text)))))
);

CREATE TABLE public.checkout_rate_limits (
    key character(64) NOT NULL,
    window_start timestamp(3) with time zone NOT NULL,
    attempts integer NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    CONSTRAINT checkout_rate_limits_value_check CHECK (((key ~ '^[0-9a-f]{64}$'::text) AND (attempts > 0) AND (expires_at > window_start)))
);

CREATE TABLE public.customer_ledger (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    customer_id uuid NOT NULL,
    order_id uuid,
    payment_id uuid,
    kind public."LedgerKind" NOT NULL,
    amount_uzs bigint NOT NULL,
    actor_id uuid NOT NULL,
    actor_role public."UserRole" DEFAULT 'ADMIN'::public."UserRole" NOT NULL,
    reason character varying(2000),
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    sequence bigint NOT NULL,
    CONSTRAINT ledger_kind_value_check CHECK (((actor_role = 'ADMIN'::public."UserRole") AND (((kind = 'OPENING'::public."LedgerKind") AND (amount_uzs > 0) AND (order_id IS NULL) AND (payment_id IS NULL) AND (reason IS NOT NULL) AND (length(btrim((reason)::text)) > 0)) OR ((kind = 'CHARGE'::public."LedgerKind") AND (amount_uzs > 0) AND (order_id IS NOT NULL) AND (payment_id IS NULL)) OR ((kind = 'PAYMENT'::public."LedgerKind") AND (amount_uzs < 0) AND (payment_id IS NOT NULL)) OR ((kind = 'ADJUSTMENT'::public."LedgerKind") AND (amount_uzs <> 0) AND (payment_id IS NULL) AND (reason IS NOT NULL) AND (length(btrim((reason)::text)) > 0)))))
);

CREATE SEQUENCE public.customer_ledger_sequence_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.customer_ledger_sequence_seq OWNED BY public.customer_ledger.sequence;

CREATE TABLE public.customer_price_overrides (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    customer_id uuid NOT NULL,
    product_id uuid NOT NULL,
    pack_type public."PackType" NOT NULL,
    unit public."SaleUnit" NOT NULL,
    special_price_uzs bigint NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    CONSTRAINT customer_overrides_value_unit_check CHECK (((special_price_uzs > 0) AND ((unit = 'BOX'::public."SaleUnit") OR ((pack_type = 'A'::public."PackType") AND (unit = 'BLOCK'::public."SaleUnit")) OR ((pack_type = 'B'::public."PackType") AND (unit = 'PIECE'::public."SaleUnit"))))),
    CONSTRAINT customer_overrides_version_check CHECK ((version > 0))
);

CREATE TABLE public.customers (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    user_id uuid NOT NULL,
    role public."UserRole" DEFAULT 'CUSTOMER'::public."UserRole" NOT NULL,
    display_name character varying(160) NOT NULL,
    note character varying(2000),
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    finance_version integer DEFAULT 1 NOT NULL,
    profile_version integer DEFAULT 1 NOT NULL,
    wholesale_approved boolean DEFAULT false NOT NULL,
    CONSTRAINT customers_finance_version_check CHECK ((finance_version > 0)),
    CONSTRAINT customers_name_check CHECK ((length(btrim((display_name)::text)) > 0)),
    CONSTRAINT customers_profile_version_check CHECK ((profile_version > 0)),
    CONSTRAINT customers_role_check CHECK ((role = 'CUSTOMER'::public."UserRole"))
);

CREATE TABLE public.employee_role_assignments (
    employee_id uuid NOT NULL,
    role_id uuid NOT NULL,
    assigned_by uuid NOT NULL,
    assigned_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);

CREATE TABLE public.employee_role_permissions (
    role_id uuid NOT NULL,
    permission character varying(64) NOT NULL,
    CONSTRAINT employee_role_permissions_permission_check CHECK (((permission)::text = ANY ((ARRAY['catalog.read'::character varying, 'catalog.write'::character varying, 'orders.read.own'::character varying, 'orders.read.all'::character varying, 'orders.create'::character varying, 'orders.update'::character varying, 'orders.pick'::character varying, 'orders.issue'::character varying, 'inventory.read'::character varying, 'inventory.receive'::character varying, 'inventory.writeoff'::character varying, 'inventory.adjust'::character varying, 'inventory.transfer'::character varying, 'locations.manage'::character varying, 'customers.lookup'::character varying, 'prices.read'::character varying])::text[])))
);

CREATE TABLE public.employee_roles (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    name character varying(120) NOT NULL,
    active boolean DEFAULT true NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT employee_roles_name_check CHECK (((length(btrim((name)::text)) > 0) AND ((name)::text !~ '[[:cntrl:]]'::text))),
    CONSTRAINT employee_roles_version_check CHECK ((version > 0))
);

CREATE TABLE public.employees (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    user_id uuid NOT NULL,
    role public."UserRole" DEFAULT 'EMPLOYEE'::public."UserRole" NOT NULL,
    display_name character varying(160) NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    profile_version integer DEFAULT 1 NOT NULL,
    CONSTRAINT employees_name_check CHECK ((length(btrim((display_name)::text)) > 0)),
    CONSTRAINT employees_profile_version_check CHECK ((profile_version > 0)),
    CONSTRAINT employees_role_check CHECK ((role = 'EMPLOYEE'::public."UserRole"))
);

CREATE TABLE public.idempotency_records (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    scope character varying(80) NOT NULL,
    key character varying(128) NOT NULL,
    request_hash character(64) NOT NULL,
    actor_id uuid,
    status public."IdempotencyStatus" DEFAULT 'PROCESSING'::public."IdempotencyStatus" NOT NULL,
    lease_token uuid,
    lease_until timestamp(3) with time zone,
    response_code integer,
    response jsonb,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    CONSTRAINT idempotency_state_check CHECK (((length(btrim((scope)::text)) > 0) AND (length(btrim((key)::text)) > 0) AND (request_hash ~ '^[0-9a-f]{64}$'::text) AND (expires_at > created_at) AND (((status = 'PROCESSING'::public."IdempotencyStatus") AND (lease_token IS NOT NULL) AND (lease_until IS NOT NULL) AND (lease_until > created_at) AND (lease_until <= expires_at) AND (response_code IS NULL) AND (response IS NULL)) OR ((status = 'COMPLETED'::public."IdempotencyStatus") AND (lease_token IS NULL) AND (lease_until IS NULL) AND (response_code IS NOT NULL) AND ((response_code >= 200) AND (response_code <= 599)) AND (response IS NOT NULL)))))
);

CREATE TABLE public.inventory_balances (
    location_id uuid NOT NULL,
    stock_item_id uuid NOT NULL,
    quantity_pieces bigint DEFAULT 0 NOT NULL,
    reconciled_at timestamp(3) with time zone,
    version integer DEFAULT 1 NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT inventory_balances_quantity_pieces_check CHECK ((quantity_pieces >= 0)),
    CONSTRAINT inventory_balances_version_check CHECK ((version > 0))
);

CREATE TABLE public.inventory_locations (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    name character varying(160) NOT NULL,
    kind character varying(12) NOT NULL,
    active boolean DEFAULT true NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    created_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT inventory_locations_kind_check CHECK (((kind)::text = ANY ((ARRAY['SHOP'::character varying, 'WAREHOUSE'::character varying])::text[]))),
    CONSTRAINT inventory_locations_name_check CHECK ((length(btrim((name)::text)) > 0)),
    CONSTRAINT inventory_locations_version_check CHECK ((version > 0))
);

CREATE TABLE public.inventory_movement_legs (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    movement_id uuid NOT NULL,
    location_id uuid NOT NULL,
    stock_item_id uuid NOT NULL,
    product_id uuid NOT NULL,
    quantity_delta bigint NOT NULL,
    quantity_after bigint NOT NULL,
    purchase_cost_uzs bigint,
    unit character varying(8) DEFAULT 'PIECE'::character varying NOT NULL,
    CONSTRAINT inventory_movement_legs_purchase_cost_uzs_check CHECK ((purchase_cost_uzs > 0)),
    CONSTRAINT inventory_movement_legs_quantity_after_check CHECK ((quantity_after >= 0)),
    CONSTRAINT inventory_movement_legs_unit_check CHECK (((unit)::text = 'PIECE'::text))
);

CREATE TABLE public.inventory_movements (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    request_hash character(64) NOT NULL,
    kind character varying(24) NOT NULL,
    actor_id uuid NOT NULL,
    reason character varying(2000) NOT NULL,
    reference character varying(200),
    order_id uuid,
    reversal_of uuid,
    created_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT inventory_movements_check CHECK ((((kind)::text = 'ORDER_REVERSE'::text) = (reversal_of IS NOT NULL))),
    CONSTRAINT inventory_movements_kind_check CHECK (((kind)::text = ANY ((ARRAY['RECEIPT'::character varying, 'WRITE_OFF'::character varying, 'ADJUSTMENT'::character varying, 'TRANSFER'::character varying, 'ORDER_CONFIRM'::character varying, 'ORDER_REVERSE'::character varying, 'ORDER_RETURN'::character varying])::text[]))),
    CONSTRAINT inventory_movements_order_binding_check CHECK ((((kind)::text = ANY ((ARRAY['ORDER_CONFIRM'::character varying, 'ORDER_REVERSE'::character varying, 'ORDER_RETURN'::character varying])::text[])) = (order_id IS NOT NULL))),
    CONSTRAINT inventory_movements_reason_check CHECK ((length(btrim((reason)::text)) > 0)),
    CONSTRAINT inventory_movements_request_hash_check CHECK ((request_hash ~ '^[0-9a-f]{64}$'::text))
);

CREATE TABLE public.inventory_stock_items (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    product_id uuid NOT NULL,
    code character varying(80) NOT NULL,
    kind character varying(24) NOT NULL,
    name_ru character varying(240),
    name_uz character varying(240),
    name_uzc character varying(240),
    name_en character varying(240),
    active boolean DEFAULT true NOT NULL,
    purchase_cost_uzs bigint,
    version integer DEFAULT 1 NOT NULL,
    created_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT inventory_stock_items_check CHECK (((((COALESCE(length(btrim((name_ru)::text)), 0) + COALESCE(length(btrim((name_uz)::text)), 0)) + COALESCE(length(btrim((name_uzc)::text)), 0)) + COALESCE(length(btrim((name_en)::text)), 0)) > 0)),
    CONSTRAINT inventory_stock_items_check1 CHECK ((((kind)::text <> 'COMPOSITE'::text) OR (purchase_cost_uzs IS NULL))),
    CONSTRAINT inventory_stock_items_code_check CHECK ((length(btrim((code)::text)) > 0)),
    CONSTRAINT inventory_stock_items_kind_check CHECK (((kind)::text = ANY ((ARRAY['BASE'::character varying, 'VARIANT'::character varying, 'READY_ASSORTMENT'::character varying, 'COMPOSITE'::character varying])::text[]))),
    CONSTRAINT inventory_stock_items_purchase_cost_uzs_check CHECK ((purchase_cost_uzs > 0)),
    CONSTRAINT inventory_stock_items_version_check CHECK ((version > 0))
);

CREATE TABLE public.notification_outbox (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    event_id uuid NOT NULL,
    event_key character varying(160) NOT NULL,
    channel character varying(20) DEFAULT 'TELEGRAM'::character varying NOT NULL,
    payload jsonb NOT NULL,
    status public."OutboxStatus" DEFAULT 'PENDING'::public."OutboxStatus" NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    lease_token uuid,
    lease_until timestamp(3) with time zone,
    last_error_code character varying(80),
    sent_at timestamp(3) with time zone,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    attempt_limit integer DEFAULT 8 NOT NULL,
    CONSTRAINT notification_outbox_attempt_limit_check CHECK ((attempt_limit > 0)),
    CONSTRAINT outbox_delivery_check CHECK ((((channel)::text = 'TELEGRAM'::text) AND (attempts >= 0) AND (length(btrim((event_key)::text)) > 0) AND ((last_error_code IS NULL) OR ((last_error_code)::text ~ '^[A-Z][A-Z0-9_]{0,79}$'::text)) AND (((status = 'PROCESSING'::public."OutboxStatus") AND (lease_token IS NOT NULL) AND (lease_until IS NOT NULL) AND (lease_until > created_at)) OR ((status <> 'PROCESSING'::public."OutboxStatus") AND (lease_token IS NULL) AND (lease_until IS NULL))) AND (((status = 'SENT'::public."OutboxStatus") AND (sent_at IS NOT NULL)) OR ((status <> 'SENT'::public."OutboxStatus") AND (sent_at IS NULL)))))
);

CREATE TABLE public.order_events (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    order_id uuid NOT NULL,
    actor_id uuid,
    action character varying(80) NOT NULL,
    from_status public."OrderStatus",
    to_status public."OrderStatus",
    revision integer,
    reason character varying(2000),
    details jsonb DEFAULT '{}'::jsonb NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT events_action_check CHECK (((length(btrim((action)::text)) > 0) AND ((revision IS NULL) OR (revision > 0))))
);

CREATE TABLE public.order_inventory_allocations (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    order_id uuid NOT NULL,
    "position" integer NOT NULL,
    stock_item_id uuid NOT NULL,
    location_id uuid NOT NULL,
    product_id uuid NOT NULL,
    quantity_pieces bigint NOT NULL,
    item_code_snapshot character varying(80) NOT NULL,
    item_kind_snapshot character varying(24) NOT NULL,
    item_names_snapshot jsonb NOT NULL,
    location_name_snapshot character varying(160) NOT NULL,
    CONSTRAINT order_inventory_allocations_position_check CHECK (("position" > 0)),
    CONSTRAINT order_inventory_allocations_quantity_pieces_check CHECK ((quantity_pieces > 0))
);

CREATE TABLE public.order_inventory_commits (
    order_id uuid NOT NULL,
    revision integer NOT NULL,
    movement_id uuid NOT NULL,
    actor_id uuid NOT NULL,
    created_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT order_inventory_commits_revision_check CHECK ((revision > 0))
);

CREATE TABLE public.order_items (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    order_id uuid NOT NULL,
    revision integer NOT NULL,
    "position" integer NOT NULL,
    product_id uuid NOT NULL,
    sku_snapshot character varying(80) NOT NULL,
    name_ru_snapshot character varying(240) NOT NULL,
    name_uz_snapshot character varying(240) NOT NULL,
    pack_type_snapshot public."PackType" NOT NULL,
    pieces_per_box_snapshot integer NOT NULL,
    blocks_per_box_snapshot integer,
    pieces_per_block_snapshot integer,
    unit public."SaleUnit" NOT NULL,
    quantity integer NOT NULL,
    unit_price_uzs bigint NOT NULL,
    line_total_uzs bigint NOT NULL,
    fulfilled_quantity integer DEFAULT 0 NOT NULL,
    fulfillment_source public."FulfillmentSource",
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    variant_id uuid,
    variant_kind_snapshot character varying(24),
    variant_name_ru_snapshot character varying(240),
    variant_name_uz_snapshot character varying(240),
    variant_name_uzc_snapshot character varying(240),
    variant_name_en_snapshot character varying(240),
    name_en_snapshot character varying(240),
    name_uzc_snapshot character varying(240),
    CONSTRAINT items_exact_money_check CHECK (((quantity > 0) AND (unit_price_uzs > 0) AND (line_total_uzs > 0) AND ((line_total_uzs)::numeric = ((unit_price_uzs)::numeric * (quantity)::numeric)) AND (fulfilled_quantity >= 0) AND (fulfilled_quantity <= quantity) AND ((fulfilled_quantity = 0) OR (fulfillment_source IS NOT NULL)))),
    CONSTRAINT items_identity_check CHECK ((("position" > 0) AND (length(btrim((sku_snapshot)::text)) > 0) AND (length(btrim((name_ru_snapshot)::text)) > 0) AND (length(btrim((name_uz_snapshot)::text)) > 0))),
    CONSTRAINT items_snapshot_packaging_check CHECK (((pieces_per_box_snapshot > 0) AND (((pack_type_snapshot = 'A'::public."PackType") AND (blocks_per_box_snapshot IS NOT NULL) AND (pieces_per_block_snapshot IS NOT NULL) AND (blocks_per_box_snapshot > 0) AND (pieces_per_block_snapshot > 0) AND ((pieces_per_box_snapshot)::bigint = ((blocks_per_box_snapshot)::bigint * (pieces_per_block_snapshot)::bigint)) AND (unit = ANY (ARRAY['BOX'::public."SaleUnit", 'BLOCK'::public."SaleUnit"]))) OR ((pack_type_snapshot = 'B'::public."PackType") AND (blocks_per_box_snapshot IS NULL) AND (pieces_per_block_snapshot IS NULL) AND (unit = ANY (ARRAY['BOX'::public."SaleUnit", 'PIECE'::public."SaleUnit"]))))))
);

CREATE TABLE public.order_payments (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    order_id uuid,
    customer_id uuid,
    amount_uzs bigint NOT NULL,
    method public."PaymentMethod" NOT NULL,
    actor_id uuid NOT NULL,
    actor_role public."UserRole" DEFAULT 'ADMIN'::public."UserRole" NOT NULL,
    note character varying(2000),
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    received_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT payments_value_actor_check CHECK (((amount_uzs > 0) AND (actor_role = 'ADMIN'::public."UserRole") AND ((order_id IS NOT NULL) OR (customer_id IS NOT NULL))))
);

CREATE TABLE public.order_return_items (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    return_id uuid NOT NULL,
    allocation_id uuid NOT NULL,
    destination_location_id uuid NOT NULL,
    destination_name_snapshot character varying(160) NOT NULL,
    quantity_pieces bigint NOT NULL,
    CONSTRAINT order_return_items_quantity_pieces_check CHECK ((quantity_pieces > 0))
);

CREATE TABLE public.order_returns (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    order_id uuid NOT NULL,
    issued_revision integer NOT NULL,
    request_hash character(64) NOT NULL,
    movement_id uuid NOT NULL,
    order_version integer NOT NULL,
    actor_id uuid NOT NULL,
    actor_role public."UserRole" DEFAULT 'ADMIN'::public."UserRole" NOT NULL,
    reason character varying(2000) NOT NULL,
    credit_due_uzs bigint NOT NULL,
    credit_cap_uzs bigint NOT NULL,
    financial_status character varying(24) DEFAULT 'PENDING_REVIEW'::character varying NOT NULL,
    financial_note character varying(2000) NOT NULL,
    created_at timestamp(3) with time zone DEFAULT now() NOT NULL,
    CONSTRAINT order_returns_actor_role_check CHECK ((actor_role = 'ADMIN'::public."UserRole")),
    CONSTRAINT order_returns_check CHECK ((credit_cap_uzs >= credit_due_uzs)),
    CONSTRAINT order_returns_credit_due_uzs_check CHECK ((credit_due_uzs >= 0)),
    CONSTRAINT order_returns_financial_note_check CHECK ((length(btrim((financial_note)::text)) > 0)),
    CONSTRAINT order_returns_financial_status_check CHECK (((financial_status)::text = 'PENDING_REVIEW'::text)),
    CONSTRAINT order_returns_issued_revision_check CHECK ((issued_revision > 0)),
    CONSTRAINT order_returns_order_version_check CHECK ((order_version > 0)),
    CONSTRAINT order_returns_reason_check CHECK ((length(btrim((reason)::text)) > 0)),
    CONSTRAINT order_returns_request_hash_check CHECK ((request_hash ~ '^[0-9a-f]{64}$'::text))
);

CREATE TABLE public.order_revisions (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    order_id uuid NOT NULL,
    revision integer NOT NULL,
    total_uzs bigint NOT NULL,
    actor_id uuid,
    reason character varying(2000),
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT revisions_positive_check CHECK (((revision > 0) AND (total_uzs > 0) AND ((revision = 1) OR ((actor_id IS NOT NULL) AND (reason IS NOT NULL) AND (length(btrim((reason)::text)) > 0)))))
);

CREATE TABLE public.order_settlements (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    order_id uuid NOT NULL,
    revision integer NOT NULL,
    mode character varying(12) NOT NULL,
    total_uzs bigint NOT NULL,
    initial_paid_uzs bigint NOT NULL,
    payment_id uuid,
    charge_id uuid,
    actor_id uuid NOT NULL,
    actor_role public."UserRole" DEFAULT 'ADMIN'::public."UserRole" NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT order_settlements_actor_role_check CHECK ((actor_role = 'ADMIN'::public."UserRole")),
    CONSTRAINT order_settlements_check CHECK (((((mode)::text = 'FULL'::text) AND (initial_paid_uzs = total_uzs)) OR (((mode)::text = 'PARTIAL'::text) AND (initial_paid_uzs > 0) AND (initial_paid_uzs < total_uzs)) OR (((mode)::text = 'CREDIT'::text) AND (initial_paid_uzs = 0)))),
    CONSTRAINT order_settlements_check1 CHECK ((((initial_paid_uzs = 0) AND (payment_id IS NULL)) OR ((initial_paid_uzs > 0) AND (payment_id IS NOT NULL)))),
    CONSTRAINT order_settlements_check2 CHECK ((((initial_paid_uzs = total_uzs) AND (charge_id IS NULL)) OR ((initial_paid_uzs < total_uzs) AND (charge_id IS NOT NULL)))),
    CONSTRAINT order_settlements_initial_paid_uzs_check CHECK ((initial_paid_uzs >= 0)),
    CONSTRAINT order_settlements_revision_check CHECK ((revision > 0)),
    CONSTRAINT order_settlements_total_uzs_check CHECK ((total_uzs > 0))
);

CREATE TABLE public.orders (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    number character varying(40) NOT NULL,
    public_token_hash character(64) NOT NULL,
    origin public."OrderOrigin" NOT NULL,
    customer_id uuid,
    created_by_employee_id uuid,
    created_by_id uuid,
    contact_name character varying(160) NOT NULL,
    contact_phone character varying(13),
    delivery_method public."DeliveryMethod" NOT NULL,
    car_number character varying(40),
    delivery_address character varying(1000),
    delivery_details character varying(2000),
    note character varying(2000),
    status public."OrderStatus" DEFAULT 'NEW'::public."OrderStatus" NOT NULL,
    current_revision integer DEFAULT 1 NOT NULL,
    total_uzs bigint NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    checkout_quote_hash character(64),
    version integer DEFAULT 1 NOT NULL,
    inventory_workflow character varying(12) DEFAULT 'LEGACY'::character varying NOT NULL,
    requested_at timestamp(3) with time zone,
    CONSTRAINT orders_delivery_check CHECK ((((delivery_method <> 'PARKING'::public."DeliveryMethod") OR ((contact_phone IS NOT NULL) AND (car_number IS NOT NULL) AND (length(btrim((car_number)::text)) > 0))) AND ((delivery_method <> 'DRIVER'::public."DeliveryMethod") OR ((contact_phone IS NOT NULL) AND (delivery_address IS NOT NULL) AND (length(btrim((delivery_address)::text)) > 0))))),
    CONSTRAINT orders_identity_check CHECK (((length(btrim((number)::text)) > 0) AND (public_token_hash ~ '^[0-9a-f]{64}$'::text) AND (length(btrim((contact_name)::text)) > 0) AND ((contact_phone IS NULL) OR ((contact_phone)::text ~ '^\+998[0-9]{9}$'::text)))),
    CONSTRAINT orders_inventory_workflow_check CHECK (((inventory_workflow)::text = ANY ((ARRAY['LEGACY'::character varying, 'V5'::character varying])::text[]))),
    CONSTRAINT orders_money_revision_check CHECK (((total_uzs > 0) AND (current_revision > 0))),
    CONSTRAINT orders_origin_check CHECK ((((origin = 'GUEST'::public."OrderOrigin") AND (customer_id IS NULL) AND (created_by_employee_id IS NULL) AND (created_by_id IS NULL)) OR ((origin = 'CUSTOMER'::public."OrderOrigin") AND (customer_id IS NOT NULL) AND (created_by_employee_id IS NULL) AND (created_by_id IS NOT NULL)) OR ((origin = 'EMPLOYEE'::public."OrderOrigin") AND (created_by_employee_id IS NOT NULL) AND (created_by_id IS NOT NULL) AND ((customer_id IS NULL) OR ((inventory_workflow)::text = 'V5'::text))) OR ((origin = 'ADMIN'::public."OrderOrigin") AND (created_by_employee_id IS NULL) AND (created_by_id IS NOT NULL)))),
    CONSTRAINT orders_trolley_contact_check CHECK (((delivery_method <> 'TROLLEY'::public."DeliveryMethod") OR (contact_phone IS NOT NULL) OR ((delivery_details IS NOT NULL) AND (length(btrim((delivery_details)::text)) > 0)))),
    CONSTRAINT orders_version_positive CHECK ((version > 0))
);

CREATE TABLE public.payment_checkouts (
    id uuid NOT NULL,
    number character varying(40) NOT NULL,
    customer_id uuid NOT NULL,
    quote_hash character(64) NOT NULL,
    asset_id uuid NOT NULL,
    quote_snapshot jsonb NOT NULL,
    inventory_workflow character varying(12) NOT NULL,
    created_at timestamp(3) with time zone NOT NULL,
    expires_at timestamp(3) with time zone NOT NULL,
    finalized_order_id uuid,
    finalized_at timestamp(3) with time zone,
    CONSTRAINT payment_checkouts_check CHECK ((expires_at > created_at)),
    CONSTRAINT payment_checkouts_check1 CHECK ((((finalized_order_id IS NULL) AND (finalized_at IS NULL)) OR ((finalized_order_id IS NOT NULL) AND (finalized_at IS NOT NULL) AND (finalized_order_id = id) AND (finalized_at >= created_at)))),
    CONSTRAINT payment_checkouts_inventory_workflow_check CHECK (((inventory_workflow)::text = ANY ((ARRAY['LEGACY'::character varying, 'V5'::character varying])::text[])))
);

CREATE TABLE public.payment_corrections (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    operation_id uuid NOT NULL,
    payment_id uuid NOT NULL,
    revision integer NOT NULL,
    amount_uzs bigint NOT NULL,
    method public."PaymentMethod" NOT NULL,
    received_at timestamp(3) with time zone NOT NULL,
    adjustment_id uuid,
    actor_id uuid NOT NULL,
    actor_role public."UserRole" DEFAULT 'ADMIN'::public."UserRole" NOT NULL,
    reason character varying(2000) NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT payment_corrections_actor_role_check CHECK ((actor_role = 'ADMIN'::public."UserRole")),
    CONSTRAINT payment_corrections_amount_uzs_check CHECK ((amount_uzs >= 0)),
    CONSTRAINT payment_corrections_reason_check CHECK ((length(btrim((reason)::text)) > 0)),
    CONSTRAINT payment_corrections_revision_check CHECK ((revision > 0))
);

CREATE TABLE public.payment_qr_assets (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    storage_key character varying(80) NOT NULL,
    sha256 character(64) NOT NULL,
    size_bytes integer NOT NULL,
    width integer NOT NULL,
    height integer NOT NULL,
    created_by_id uuid NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT payment_qr_assets_check CHECK ((((width)::bigint * (height)::bigint) <= 40000000)),
    CONSTRAINT payment_qr_assets_height_check CHECK (((height >= 1) AND (height <= 10000))),
    CONSTRAINT payment_qr_assets_sha256_check CHECK ((sha256 ~ '^[a-f0-9]{64}$'::text)),
    CONSTRAINT payment_qr_assets_size_bytes_check CHECK (((size_bytes >= 1) AND (size_bytes <= 5242880))),
    CONSTRAINT payment_qr_assets_storage_key_check CHECK (((storage_key)::text ~ '^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\.png$'::text)),
    CONSTRAINT payment_qr_assets_width_check CHECK (((width >= 1) AND (width <= 10000)))
);

CREATE TABLE public.payment_qr_configuration (
    id character varying(3) NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    asset_id uuid,
    enabled boolean DEFAULT false NOT NULL,
    verified_at timestamp(3) with time zone,
    verified_by_id uuid,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT payment_qr_configuration_check CHECK (((NOT enabled) OR ((asset_id IS NOT NULL) AND (verified_at IS NOT NULL) AND (verified_by_id IS NOT NULL)))),
    CONSTRAINT payment_qr_configuration_check1 CHECK (((verified_at IS NULL) = (verified_by_id IS NULL))),
    CONSTRAINT payment_qr_configuration_id_check CHECK (((id)::text = 'obo'::text)),
    CONSTRAINT payment_qr_configuration_version_check CHECK ((version > 0))
);

CREATE TABLE public.product_images (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    product_id uuid NOT NULL,
    url character varying(2000) NOT NULL,
    mime_type character varying(40) NOT NULL,
    size_bytes integer NOT NULL,
    alt_ru character varying(300),
    alt_uz character varying(300),
    sort_order integer DEFAULT 0 NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT product_images_metadata_check CHECK (((((url)::text ~ '^https?://[^[:space:]]+$'::text) OR ((url)::text ~ '^/api/media/[0-9a-f-]{36}\.webp$'::text)) AND ((mime_type)::text = ANY ((ARRAY['image/jpeg'::character varying, 'image/png'::character varying, 'image/webp'::character varying])::text[])) AND (size_bytes > 0) AND (size_bytes <= 20971520) AND (sort_order >= 0)))
);

CREATE TABLE public.product_prices (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    product_id uuid NOT NULL,
    pack_type public."PackType" NOT NULL,
    tier public."PriceTier" NOT NULL,
    unit public."SaleUnit" NOT NULL,
    price_uzs bigint NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT product_prices_value_unit_check CHECK (((price_uzs > 0) AND ((unit = 'BOX'::public."SaleUnit") OR ((pack_type = 'A'::public."PackType") AND (unit = 'BLOCK'::public."SaleUnit")) OR ((pack_type = 'B'::public."PackType") AND (unit = 'PIECE'::public."SaleUnit")))))
);

CREATE TABLE public.products (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    sku character varying(80) NOT NULL,
    barcode character varying(80),
    category_id uuid NOT NULL,
    name_ru character varying(240) DEFAULT ''::character varying NOT NULL,
    name_uz character varying(240) DEFAULT ''::character varying NOT NULL,
    description_ru character varying(4000),
    description_uz character varying(4000),
    pack_type public."PackType" NOT NULL,
    pieces_per_box integer NOT NULL,
    blocks_per_box integer,
    pieces_per_block integer,
    image_url character varying(2000),
    active boolean DEFAULT true NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    name_en character varying(240),
    name_uzc character varying(240),
    allowed_units public."SaleUnit"[],
    CONSTRAINT products_allowed_units_check CHECK (((allowed_units IS NULL) OR ((array_ndims(allowed_units) = 1) AND (array_lower(allowed_units, 1) = 1) AND (array_position(allowed_units, NULL::public."SaleUnit") IS NULL) AND ((cardinality(allowed_units) >= 1) AND (cardinality(allowed_units) <= 2)) AND
CASE
    WHEN (pack_type = 'A'::public."PackType") THEN (allowed_units <@ ARRAY['BOX'::public."SaleUnit", 'BLOCK'::public."SaleUnit"])
    ELSE (allowed_units <@ ARRAY['BOX'::public."SaleUnit", 'PIECE'::public."SaleUnit"])
END AND ((cardinality(allowed_units) = 1) OR (allowed_units[1] <> allowed_units[2]))))),
    CONSTRAINT products_identity_check CHECK ((((sku)::text = btrim((sku)::text)) AND (length((sku)::text) > 0) AND ((length(btrim((name_ru)::text)) > 0) OR (length(btrim((name_uz)::text)) > 0) OR (length(btrim((COALESCE(name_en, ''::character varying))::text)) > 0) OR (length(btrim((COALESCE(name_uzc, ''::character varying))::text)) > 0)) AND ((barcode IS NULL) OR (length(btrim((barcode)::text)) > 0)) AND ((image_url IS NULL) OR ((image_url)::text ~ '^https?://[^[:space:]]+$'::text) OR ((image_url)::text ~ '^/api/media/[0-9a-f-]{36}\.webp$'::text)))),
    CONSTRAINT products_packaging_check CHECK (((pieces_per_box > 0) AND (((pack_type = 'A'::public."PackType") AND (blocks_per_box IS NOT NULL) AND (pieces_per_block IS NOT NULL) AND (blocks_per_box > 0) AND (pieces_per_block > 0) AND ((pieces_per_box)::bigint = ((blocks_per_box)::bigint * (pieces_per_block)::bigint))) OR ((pack_type = 'B'::public."PackType") AND (blocks_per_box IS NULL) AND (pieces_per_block IS NULL))))),
    CONSTRAINT products_version_check CHECK ((version > 0))
);

CREATE TABLE public.shop_settings (
    id character varying(20) DEFAULT 'obo'::character varying NOT NULL,
    name character varying(200) DEFAULT 'Obo'::character varying NOT NULL,
    public_website_url character varying(2000) DEFAULT 'https://obo.markets'::character varying NOT NULL,
    logo_url character varying(2000),
    contact_phone character varying(13),
    address_ru character varying(1000),
    address_uz character varying(1000),
    telegram_chat_config_ref character varying(80),
    notification_secret_ref character varying(80),
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    version integer DEFAULT 1 NOT NULL,
    logo_variant character varying(12) DEFAULT 'ORANGE'::character varying NOT NULL,
    default_language character varying(8) DEFAULT 'uz'::character varying NOT NULL,
    description_ru character varying(4000),
    description_uz character varying(4000),
    telegram_enabled boolean DEFAULT false NOT NULL,
    CONSTRAINT shop_settings_default_language_check CHECK (((default_language)::text = ANY ((ARRAY['ru'::character varying, 'uz'::character varying, 'uzc'::character varying, 'en'::character varying])::text[]))),
    CONSTRAINT shop_settings_logo_variant_check CHECK (((logo_variant)::text = ANY ((ARRAY['ORANGE'::character varying, 'WHITE'::character varying])::text[]))),
    CONSTRAINT shop_settings_singleton_check CHECK ((((id)::text = 'obo'::text) AND (length(btrim((name)::text)) > 0) AND ((public_website_url)::text = 'https://obo.markets'::text) AND ((logo_url IS NULL) OR ((logo_url)::text ~ '^https?://[^[:space:]]+$'::text)) AND ((contact_phone IS NULL) OR ((contact_phone)::text ~ '^\+998[0-9]{9}$'::text)) AND ((telegram_chat_config_ref IS NULL) OR ((telegram_chat_config_ref)::text ~ '^[A-Z][A-Z0-9_]{0,79}$'::text)) AND ((notification_secret_ref IS NULL) OR ((notification_secret_ref)::text ~ '^[A-Z][A-Z0-9_]{0,79}$'::text)))),
    CONSTRAINT shop_settings_version_check CHECK ((version > 0))
);

CREATE TABLE public.users (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    role public."UserRole" NOT NULL,
    login character varying(80),
    phone character varying(13),
    password_hash character varying(512),
    enabled boolean DEFAULT false NOT NULL,
    must_change_password boolean DEFAULT true NOT NULL,
    created_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp(3) with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    credential_version integer DEFAULT 1 NOT NULL,
    CONSTRAINT users_credential_version_check CHECK ((credential_version > 0)),
    CONSTRAINT users_identity_check CHECK ((((phone IS NULL) OR ((phone)::text ~ '^\+998[0-9]{9}$'::text)) AND ((login IS NULL) OR (((login)::text = lower(btrim((login)::text))) AND ((login)::text ~ '^[a-z0-9][a-z0-9._-]{2,79}$'::text))) AND (((role = 'CUSTOMER'::public."UserRole") AND (phone IS NOT NULL) AND (login IS NULL)) OR ((role = ANY (ARRAY['ADMIN'::public."UserRole", 'EMPLOYEE'::public."UserRole"])) AND (login IS NOT NULL))) AND ((NOT enabled) OR ((password_hash IS NOT NULL) AND (length((password_hash)::text) >= 20)))))
);

ALTER TABLE ONLY public.customer_ledger ALTER COLUMN sequence SET DEFAULT nextval('public.customer_ledger_sequence_seq'::regclass);

ALTER TABLE ONLY public.audit_log
    ADD CONSTRAINT audit_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.auth_rate_limit_buckets
    ADD CONSTRAINT auth_rate_limit_buckets_pkey PRIMARY KEY (key);

ALTER TABLE ONLY public.auth_sessions
    ADD CONSTRAINT auth_sessions_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.catalog_import_previews
    ADD CONSTRAINT catalog_import_previews_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.categories
    ADD CONSTRAINT categories_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.checkout_contexts
    ADD CONSTRAINT checkout_contexts_pkey PRIMARY KEY (token_hash);

ALTER TABLE ONLY public.checkout_quotes
    ADD CONSTRAINT checkout_quotes_pkey PRIMARY KEY (token_hash);

ALTER TABLE ONLY public.checkout_rate_limits
    ADD CONSTRAINT checkout_rate_limits_pkey PRIMARY KEY (key);

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.customer_price_overrides
    ADD CONSTRAINT customer_price_overrides_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.customers
    ADD CONSTRAINT customers_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.employee_role_assignments
    ADD CONSTRAINT employee_role_assignments_pkey PRIMARY KEY (employee_id, role_id);

ALTER TABLE ONLY public.employee_role_permissions
    ADD CONSTRAINT employee_role_permissions_pkey PRIMARY KEY (role_id, permission);

ALTER TABLE ONLY public.employee_roles
    ADD CONSTRAINT employee_roles_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.idempotency_records
    ADD CONSTRAINT idempotency_records_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.inventory_balances
    ADD CONSTRAINT inventory_balances_pkey PRIMARY KEY (location_id, stock_item_id);

ALTER TABLE ONLY public.inventory_locations
    ADD CONSTRAINT inventory_locations_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_movement_id_location_id_stock_item__key UNIQUE (movement_id, location_id, stock_item_id);

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_operation_id_key UNIQUE (operation_id);

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_reversal_of_key UNIQUE (reversal_of);

ALTER TABLE ONLY public.inventory_stock_items
    ADD CONSTRAINT inventory_stock_items_id_product_id_key UNIQUE (id, product_id);

ALTER TABLE ONLY public.inventory_stock_items
    ADD CONSTRAINT inventory_stock_items_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.inventory_stock_items
    ADD CONSTRAINT inventory_stock_items_product_id_code_key UNIQUE (product_id, code);

ALTER TABLE ONLY public.notification_outbox
    ADD CONSTRAINT notification_outbox_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_events
    ADD CONSTRAINT order_events_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_order_id_position_stock_item_id_key UNIQUE (order_id, "position", stock_item_id, location_id);

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_movement_id_key UNIQUE (movement_id);

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_pkey PRIMARY KEY (order_id);

ALTER TABLE ONLY public.order_items
    ADD CONSTRAINT order_items_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_payments
    ADD CONSTRAINT order_payments_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_return_items
    ADD CONSTRAINT order_return_items_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_return_items
    ADD CONSTRAINT order_return_items_return_id_allocation_id_destination_loca_key UNIQUE (return_id, allocation_id, destination_location_id);

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_movement_id_key UNIQUE (movement_id);

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_operation_id_key UNIQUE (operation_id);

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_revisions
    ADD CONSTRAINT order_revisions_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_charge_id_key UNIQUE (charge_id);

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_operation_id_key UNIQUE (operation_id);

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_order_id_key UNIQUE (order_id);

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_payment_id_key UNIQUE (payment_id);

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_finalized_order_id_key UNIQUE (finalized_order_id);

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_number_key UNIQUE (number);

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_quote_hash_key UNIQUE (quote_hash);

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_adjustment_id_key UNIQUE (adjustment_id);

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_operation_id_key UNIQUE (operation_id);

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_payment_id_revision_key UNIQUE (payment_id, revision);

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.payment_qr_assets
    ADD CONSTRAINT payment_qr_assets_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.payment_qr_assets
    ADD CONSTRAINT payment_qr_assets_storage_key_key UNIQUE (storage_key);

ALTER TABLE ONLY public.payment_qr_configuration
    ADD CONSTRAINT payment_qr_configuration_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.product_images
    ADD CONSTRAINT product_images_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.product_prices
    ADD CONSTRAINT product_prices_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.products
    ADD CONSTRAINT products_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.shop_settings
    ADD CONSTRAINT shop_settings_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);

CREATE INDEX audit_log_actor_id_created_at_idx ON public.audit_log USING btree (actor_id, created_at);

CREATE INDEX audit_log_entity_type_entity_id_created_at_id_idx ON public.audit_log USING btree (entity_type, entity_id, created_at, id);

CREATE INDEX auth_rate_limit_buckets_expires_at_idx ON public.auth_rate_limit_buckets USING btree (expires_at);

CREATE INDEX auth_sessions_expires_at_idx ON public.auth_sessions USING btree (expires_at);

CREATE UNIQUE INDEX auth_sessions_token_hash_key ON public.auth_sessions USING btree (token_hash);

CREATE INDEX auth_sessions_user_id_revoked_at_expires_at_idx ON public.auth_sessions USING btree (user_id, revoked_at, expires_at);

CREATE INDEX catalog_import_previews_actor_user_id_created_at_idx ON public.catalog_import_previews USING btree (actor_user_id, created_at);

CREATE INDEX catalog_import_previews_expires_at_idx ON public.catalog_import_previews USING btree (expires_at);

CREATE UNIQUE INDEX catalog_import_previews_token_hash_key ON public.catalog_import_previews USING btree (token_hash);

CREATE INDEX categories_active_sort_order_id_idx ON public.categories USING btree (active, sort_order, id);

CREATE INDEX checkout_contexts_expires_at_idx ON public.checkout_contexts USING btree (expires_at);

CREATE INDEX checkout_quotes_actor_user_id_created_at_idx ON public.checkout_quotes USING btree (actor_user_id, created_at);

CREATE INDEX checkout_quotes_expires_at_idx ON public.checkout_quotes USING btree (expires_at);

CREATE INDEX checkout_rate_limits_expires_at_idx ON public.checkout_rate_limits USING btree (expires_at);

CREATE INDEX customer_ledger_customer_id_created_at_id_idx ON public.customer_ledger USING btree (customer_id, created_at, id);

CREATE UNIQUE INDEX customer_ledger_operation_id_key ON public.customer_ledger USING btree (operation_id);

CREATE INDEX customer_ledger_order_id_idx ON public.customer_ledger USING btree (order_id);

CREATE UNIQUE INDEX customer_ledger_payment_id_key ON public.customer_ledger USING btree (payment_id);

CREATE UNIQUE INDEX customer_ledger_sequence_key ON public.customer_ledger USING btree (sequence);

CREATE UNIQUE INDEX customer_price_overrides_customer_id_product_id_unit_key ON public.customer_price_overrides USING btree (customer_id, product_id, unit);

CREATE UNIQUE INDEX customers_user_id_key ON public.customers USING btree (user_id);

CREATE UNIQUE INDEX customers_user_id_role_key ON public.customers USING btree (user_id, role);

CREATE INDEX employee_role_assignments_role ON public.employee_role_assignments USING btree (role_id, employee_id);

CREATE UNIQUE INDEX employee_roles_name_unique ON public.employee_roles USING btree (lower(btrim((name)::text)));

CREATE UNIQUE INDEX employees_user_id_key ON public.employees USING btree (user_id);

CREATE UNIQUE INDEX employees_user_id_role_key ON public.employees USING btree (user_id, role);

CREATE INDEX idempotency_records_expires_at_idx ON public.idempotency_records USING btree (expires_at);

CREATE UNIQUE INDEX idempotency_records_scope_key_key ON public.idempotency_records USING btree (scope, key);

CREATE INDEX inventory_items_product ON public.inventory_stock_items USING btree (product_id, active, id);

CREATE INDEX inventory_legs_item ON public.inventory_movement_legs USING btree (stock_item_id, location_id, movement_id);

CREATE INDEX inventory_movements_history ON public.inventory_movements USING btree (created_at DESC, id);

CREATE UNIQUE INDEX inventory_one_base ON public.inventory_stock_items USING btree (product_id) WHERE ((kind)::text = 'BASE'::text);

CREATE UNIQUE INDEX inventory_one_shop ON public.inventory_locations USING btree (kind) WHERE ((kind)::text = 'SHOP'::text);

CREATE UNIQUE INDEX ledger_one_opening_per_customer_idx ON public.customer_ledger USING btree (customer_id) WHERE (kind = 'OPENING'::public."LedgerKind");

CREATE UNIQUE INDEX ledger_one_sale_charge_per_order_idx ON public.customer_ledger USING btree (order_id) WHERE (kind = 'CHARGE'::public."LedgerKind");

CREATE UNIQUE INDEX notification_outbox_event_key_key ON public.notification_outbox USING btree (event_key);

CREATE INDEX notification_outbox_status_next_attempt_at_id_idx ON public.notification_outbox USING btree (status, next_attempt_at, id);

CREATE INDEX order_events_order_id_created_at_id_idx ON public.order_events USING btree (order_id, created_at, id);

CREATE UNIQUE INDEX order_items_order_id_revision_position_key ON public.order_items USING btree (order_id, revision, "position");

CREATE INDEX order_items_product_id_idx ON public.order_items USING btree (product_id);

CREATE INDEX order_payments_customer_id_created_at_id_idx ON public.order_payments USING btree (customer_id, created_at, id);

CREATE UNIQUE INDEX order_payments_operation_id_key ON public.order_payments USING btree (operation_id);

CREATE INDEX order_payments_order_id_created_at_id_idx ON public.order_payments USING btree (order_id, created_at, id);

CREATE INDEX order_return_items_allocation ON public.order_return_items USING btree (allocation_id);

CREATE INDEX order_returns_order_history ON public.order_returns USING btree (order_id, created_at, id);

CREATE UNIQUE INDEX order_revisions_order_id_revision_key ON public.order_revisions USING btree (order_id, revision);

CREATE UNIQUE INDEX orders_checkout_quote_hash_key ON public.orders USING btree (checkout_quote_hash);

CREATE INDEX orders_contact_phone_idx ON public.orders USING btree (contact_phone);

CREATE INDEX orders_created_by_employee_id_created_at_id_idx ON public.orders USING btree (created_by_employee_id, created_at, id);

CREATE INDEX orders_customer_id_created_at_id_idx ON public.orders USING btree (customer_id, created_at, id);

CREATE INDEX orders_inventory_workflow_idx ON public.orders USING btree (inventory_workflow, status, created_at, id);

CREATE UNIQUE INDEX orders_number_key ON public.orders USING btree (number);

CREATE UNIQUE INDEX orders_public_token_hash_key ON public.orders USING btree (public_token_hash);

CREATE INDEX orders_status_created_at_id_idx ON public.orders USING btree (status, created_at, id);

CREATE INDEX payment_checkouts_customer_time_idx ON public.payment_checkouts USING btree (customer_id, created_at DESC);

CREATE UNIQUE INDEX product_images_product_id_sort_order_key ON public.product_images USING btree (product_id, sort_order);

CREATE UNIQUE INDEX product_prices_product_id_tier_unit_key ON public.product_prices USING btree (product_id, tier, unit);

CREATE INDEX product_prices_tier_product_id_idx ON public.product_prices USING btree (tier, product_id);

CREATE INDEX products_active_category_id_name_ru_id_idx ON public.products USING btree (active, category_id, name_ru, id);

CREATE INDEX products_active_name_ru_id_idx ON public.products USING btree (active, name_ru, id);

CREATE INDEX products_barcode_idx ON public.products USING btree (barcode);

CREATE UNIQUE INDEX products_id_pack_type_key ON public.products USING btree (id, pack_type);

CREATE UNIQUE INDEX products_sku_key ON public.products USING btree (sku);

CREATE UNIQUE INDEX users_id_role_key ON public.users USING btree (id, role);

CREATE UNIQUE INDEX users_login_key ON public.users USING btree (login);

CREATE UNIQUE INDEX users_phone_key ON public.users USING btree (phone);

CREATE UNIQUE INDEX users_single_admin_idx ON public.users USING btree (role) WHERE (role = 'ADMIN'::public."UserRole");

CREATE TRIGGER audit_actor_integrity BEFORE INSERT ON public.audit_log FOR EACH ROW EXECUTE FUNCTION public.obo_audit_actor_trigger();

CREATE TRIGGER audit_log_append_only BEFORE DELETE OR UPDATE ON public.audit_log FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER audit_log_no_truncate BEFORE TRUNCATE ON public.audit_log FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER auth_sessions_identity BEFORE UPDATE ON public.auth_sessions FOR EACH ROW EXECUTE FUNCTION public.obo_auth_session_identity_trigger();

CREATE TRIGGER catalog_import_previews_identity BEFORE UPDATE ON public.catalog_import_previews FOR EACH ROW EXECUTE FUNCTION public.obo_catalog_import_identity_trigger();

CREATE TRIGGER checkout_quotes_append_only BEFORE DELETE OR UPDATE ON public.checkout_quotes FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER customer_ledger_append_only BEFORE DELETE OR UPDATE ON public.customer_ledger FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER customer_ledger_no_truncate BEFORE TRUNCATE ON public.customer_ledger FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER customers_identity_immutable BEFORE UPDATE ON public.customers FOR EACH ROW EXECUTE FUNCTION public.obo_profile_identity_trigger();

CREATE CONSTRAINT TRIGGER customers_profile_integrity AFTER INSERT OR DELETE OR UPDATE ON public.customers DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_user_profile_trigger();

CREATE TRIGGER customers_profile_version BEFORE UPDATE ON public.customers FOR EACH ROW EXECUTE FUNCTION public.obo_customer_profile_version_trigger();

CREATE CONSTRAINT TRIGGER employee_picking_items_integrity AFTER INSERT ON public.order_items DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_employee_picking_revision_trigger();

CREATE CONSTRAINT TRIGGER employee_picking_revision_integrity AFTER INSERT ON public.order_revisions DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_employee_picking_revision_trigger();

CREATE TRIGGER employees_identity_immutable BEFORE UPDATE ON public.employees FOR EACH ROW EXECUTE FUNCTION public.obo_profile_identity_trigger();

CREATE CONSTRAINT TRIGGER employees_profile_integrity AFTER INSERT OR DELETE OR UPDATE ON public.employees DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_user_profile_trigger();

CREATE TRIGGER employees_profile_version BEFORE UPDATE ON public.employees FOR EACH ROW EXECUTE FUNCTION public.obo_employee_profile_version_trigger();

CREATE TRIGGER idempotency_identity_immutable BEFORE UPDATE ON public.idempotency_records FOR EACH ROW EXECUTE FUNCTION public.obo_idempotency_identity_trigger();

CREATE TRIGGER inventory_item_identity BEFORE UPDATE ON public.inventory_stock_items FOR EACH ROW EXECUTE FUNCTION public.obo_inventory_item_identity();

CREATE TRIGGER inventory_movement_legs_append_only BEFORE DELETE OR UPDATE ON public.inventory_movement_legs FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER inventory_movement_legs_no_truncate BEFORE TRUNCATE ON public.inventory_movement_legs FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER inventory_movements_append_only BEFORE DELETE OR UPDATE ON public.inventory_movements FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER inventory_movements_no_truncate BEFORE TRUNCATE ON public.inventory_movements FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER inventory_no_composite_balance BEFORE INSERT OR UPDATE ON public.inventory_balances FOR EACH ROW EXECUTE FUNCTION public.obo_inventory_balance_item();

CREATE CONSTRAINT TRIGGER items_total_integrity AFTER INSERT ON public.order_items DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_order_revision_trigger();

CREATE TRIGGER ledger_payment_integrity BEFORE INSERT ON public.customer_ledger FOR EACH ROW EXECUTE FUNCTION public.obo_ledger_relations_trigger();

CREATE TRIGGER order_events_append_only BEFORE DELETE OR UPDATE ON public.order_events FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_events_no_truncate BEFORE TRUNCATE ON public.order_events FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_inventory_allocations_append_only BEFORE DELETE OR UPDATE ON public.order_inventory_allocations FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_inventory_allocations_no_truncate BEFORE TRUNCATE ON public.order_inventory_allocations FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_inventory_commits_append_only BEFORE DELETE OR UPDATE ON public.order_inventory_commits FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_inventory_commits_no_truncate BEFORE TRUNCATE ON public.order_inventory_commits FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_items_append_only BEFORE DELETE OR UPDATE ON public.order_items FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_items_no_truncate BEFORE TRUNCATE ON public.order_items FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_payments_append_only BEFORE DELETE OR UPDATE ON public.order_payments FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_payments_no_truncate BEFORE TRUNCATE ON public.order_payments FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE CONSTRAINT TRIGGER order_return_integrity AFTER INSERT ON public.order_returns DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_order_return_integrity();

CREATE TRIGGER order_return_items_append_only BEFORE DELETE OR UPDATE ON public.order_return_items FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE CONSTRAINT TRIGGER order_return_items_integrity AFTER INSERT ON public.order_return_items DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_order_return_integrity();

CREATE TRIGGER order_return_items_no_truncate BEFORE TRUNCATE ON public.order_return_items FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_returns_append_only BEFORE DELETE OR UPDATE ON public.order_returns FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_returns_no_truncate BEFORE TRUNCATE ON public.order_returns FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_revisions_append_only BEFORE DELETE OR UPDATE ON public.order_revisions FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_revisions_no_truncate BEFORE TRUNCATE ON public.order_revisions FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_settlement_integrity BEFORE INSERT ON public.order_settlements FOR EACH ROW EXECUTE FUNCTION public.obo_settlement_integrity();

CREATE TRIGGER order_settlements_append_only BEFORE DELETE OR UPDATE ON public.order_settlements FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER order_settlements_no_truncate BEFORE TRUNCATE ON public.order_settlements FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER orders_checkout_identity_immutable BEFORE UPDATE ON public.orders FOR EACH ROW EXECUTE FUNCTION public.obo_checkout_order_identity_trigger();

CREATE TRIGGER orders_creator_integrity BEFORE INSERT OR UPDATE ON public.orders FOR EACH ROW EXECUTE FUNCTION public.obo_order_creator_trigger();

CREATE TRIGGER orders_inventory_workflow_immutable BEFORE UPDATE ON public.orders FOR EACH ROW EXECUTE FUNCTION public.obo_v5_order_workflow_immutable();

CREATE CONSTRAINT TRIGGER orders_revision_integrity AFTER INSERT OR UPDATE ON public.orders DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_order_revision_trigger();

CREATE TRIGGER outbox_identity_immutable BEFORE DELETE OR UPDATE ON public.notification_outbox FOR EACH ROW EXECUTE FUNCTION public.obo_outbox_identity_trigger();

CREATE TRIGGER outbox_no_truncate BEFORE TRUNCATE ON public.notification_outbox FOR EACH STATEMENT EXECUTE FUNCTION public.obo_outbox_identity_trigger();

CREATE CONSTRAINT TRIGGER overrides_catalog_integrity AFTER INSERT OR DELETE OR UPDATE ON public.customer_price_overrides DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_catalog_prices_trigger();

CREATE TRIGGER payment_correction_integrity BEFORE INSERT ON public.payment_corrections FOR EACH ROW EXECUTE FUNCTION public.obo_payment_correction_integrity();

CREATE TRIGGER payment_corrections_append_only BEFORE DELETE OR UPDATE ON public.payment_corrections FOR EACH ROW EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER payment_corrections_no_truncate BEFORE TRUNCATE ON public.payment_corrections FOR EACH STATEMENT EXECUTE FUNCTION public.obo_reject_history_mutation();

CREATE TRIGGER payment_qr_asset_immutable BEFORE DELETE OR UPDATE ON public.payment_qr_assets FOR EACH ROW EXECUTE FUNCTION public.payment_qr_asset_immutable();

CREATE TRIGGER payments_customer_integrity BEFORE INSERT ON public.order_payments FOR EACH ROW EXECUTE FUNCTION public.obo_payment_relations_trigger();

CREATE CONSTRAINT TRIGGER prices_catalog_integrity AFTER INSERT OR DELETE OR UPDATE ON public.product_prices DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_catalog_prices_trigger();

CREATE CONSTRAINT TRIGGER products_prices_integrity AFTER INSERT OR DELETE OR UPDATE ON public.products DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_catalog_prices_trigger();

CREATE TRIGGER revisions_actor_integrity BEFORE INSERT ON public.order_revisions FOR EACH ROW EXECUTE FUNCTION public.obo_revision_actor_trigger();

CREATE CONSTRAINT TRIGGER revisions_total_integrity AFTER INSERT ON public.order_revisions DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_order_revision_trigger();

CREATE TRIGGER users_credentials_revoke AFTER UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.obo_auth_revoke_credentials_trigger();

CREATE TRIGGER users_credentials_version BEFORE UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.obo_auth_credentials_trigger();

CREATE TRIGGER users_identity_immutable BEFORE UPDATE ON public.users FOR EACH ROW EXECUTE FUNCTION public.obo_user_identity_trigger();

CREATE CONSTRAINT TRIGGER users_profile_integrity AFTER INSERT OR DELETE OR UPDATE ON public.users DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.obo_user_profile_trigger();

ALTER TABLE ONLY public.audit_log
    ADD CONSTRAINT audit_log_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.auth_sessions
    ADD CONSTRAINT auth_sessions_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.catalog_import_previews
    ADD CONSTRAINT catalog_import_previews_actor_user_id_fkey FOREIGN KEY (actor_user_id) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.checkout_quotes
    ADD CONSTRAINT checkout_quote_actor_fkey FOREIGN KEY (actor_user_id) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_actor_id_actor_role_fkey FOREIGN KEY (actor_id, actor_role) REFERENCES public.users(id, role) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customers(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_ledger
    ADD CONSTRAINT customer_ledger_payment_id_fkey FOREIGN KEY (payment_id) REFERENCES public.order_payments(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_price_overrides
    ADD CONSTRAINT customer_price_overrides_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customers(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customer_price_overrides
    ADD CONSTRAINT customer_price_overrides_product_id_pack_type_fkey FOREIGN KEY (product_id, pack_type) REFERENCES public.products(id, pack_type) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.customers
    ADD CONSTRAINT customers_user_id_role_fkey FOREIGN KEY (user_id, role) REFERENCES public.users(id, role) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.employee_role_assignments
    ADD CONSTRAINT employee_role_assignments_assigned_by_fkey FOREIGN KEY (assigned_by) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.employee_role_assignments
    ADD CONSTRAINT employee_role_assignments_employee_id_fkey FOREIGN KEY (employee_id) REFERENCES public.employees(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.employee_role_assignments
    ADD CONSTRAINT employee_role_assignments_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.employee_roles(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.employee_role_permissions
    ADD CONSTRAINT employee_role_permissions_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.employee_roles(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.employees
    ADD CONSTRAINT employees_user_id_role_fkey FOREIGN KEY (user_id, role) REFERENCES public.users(id, role) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.idempotency_records
    ADD CONSTRAINT idempotency_records_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_balances
    ADD CONSTRAINT inventory_balances_location_id_fkey FOREIGN KEY (location_id) REFERENCES public.inventory_locations(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_balances
    ADD CONSTRAINT inventory_balances_stock_item_id_fkey FOREIGN KEY (stock_item_id) REFERENCES public.inventory_stock_items(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_location_id_fkey FOREIGN KEY (location_id) REFERENCES public.inventory_locations(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_movement_id_fkey FOREIGN KEY (movement_id) REFERENCES public.inventory_movements(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_product_id_fkey FOREIGN KEY (product_id) REFERENCES public.products(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_stock_item_id_fkey FOREIGN KEY (stock_item_id) REFERENCES public.inventory_stock_items(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movement_legs
    ADD CONSTRAINT inventory_movement_legs_stock_item_id_product_id_fkey FOREIGN KEY (stock_item_id, product_id) REFERENCES public.inventory_stock_items(id, product_id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_movements
    ADD CONSTRAINT inventory_movements_reversal_of_fkey FOREIGN KEY (reversal_of) REFERENCES public.inventory_movements(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.inventory_stock_items
    ADD CONSTRAINT inventory_stock_items_product_id_fkey FOREIGN KEY (product_id) REFERENCES public.products(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.notification_outbox
    ADD CONSTRAINT notification_outbox_event_id_fkey FOREIGN KEY (event_id) REFERENCES public.order_events(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_events
    ADD CONSTRAINT order_events_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_events
    ADD CONSTRAINT order_events_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_events
    ADD CONSTRAINT order_events_order_id_revision_fkey FOREIGN KEY (order_id, revision) REFERENCES public.order_revisions(order_id, revision) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_location_id_fkey FOREIGN KEY (location_id) REFERENCES public.inventory_locations(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.order_inventory_commits(order_id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_product_id_fkey FOREIGN KEY (product_id) REFERENCES public.products(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_allocations
    ADD CONSTRAINT order_inventory_allocations_stock_item_id_fkey FOREIGN KEY (stock_item_id) REFERENCES public.inventory_stock_items(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_movement_id_fkey FOREIGN KEY (movement_id) REFERENCES public.inventory_movements(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_inventory_commits
    ADD CONSTRAINT order_inventory_commits_order_id_revision_fkey FOREIGN KEY (order_id, revision) REFERENCES public.order_revisions(order_id, revision) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_items
    ADD CONSTRAINT order_items_order_id_revision_fkey FOREIGN KEY (order_id, revision) REFERENCES public.order_revisions(order_id, revision) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_items
    ADD CONSTRAINT order_items_product_id_fkey FOREIGN KEY (product_id) REFERENCES public.products(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_items
    ADD CONSTRAINT order_items_variant_inventory_fk FOREIGN KEY (variant_id) REFERENCES public.inventory_stock_items(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_payments
    ADD CONSTRAINT order_payments_actor_id_actor_role_fkey FOREIGN KEY (actor_id, actor_role) REFERENCES public.users(id, role) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_payments
    ADD CONSTRAINT order_payments_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customers(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_payments
    ADD CONSTRAINT order_payments_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_return_items
    ADD CONSTRAINT order_return_items_allocation_id_fkey FOREIGN KEY (allocation_id) REFERENCES public.order_inventory_allocations(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_return_items
    ADD CONSTRAINT order_return_items_destination_location_id_fkey FOREIGN KEY (destination_location_id) REFERENCES public.inventory_locations(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_return_items
    ADD CONSTRAINT order_return_items_return_id_fkey FOREIGN KEY (return_id) REFERENCES public.order_returns(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_actor_id_actor_role_fkey FOREIGN KEY (actor_id, actor_role) REFERENCES public.users(id, role) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_movement_id_fkey FOREIGN KEY (movement_id) REFERENCES public.inventory_movements(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_returns
    ADD CONSTRAINT order_returns_order_id_issued_revision_fkey FOREIGN KEY (order_id, issued_revision) REFERENCES public.order_revisions(order_id, revision) ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_revisions
    ADD CONSTRAINT order_revisions_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_revisions
    ADD CONSTRAINT order_revisions_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_actor_id_actor_role_fkey FOREIGN KEY (actor_id, actor_role) REFERENCES public.users(id, role) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_charge_id_fkey FOREIGN KEY (charge_id) REFERENCES public.customer_ledger(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_order_id_fkey FOREIGN KEY (order_id) REFERENCES public.orders(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.order_settlements
    ADD CONSTRAINT order_settlements_payment_id_fkey FOREIGN KEY (payment_id) REFERENCES public.order_payments(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_checkout_quote_hash_fkey FOREIGN KEY (checkout_quote_hash) REFERENCES public.checkout_quotes(token_hash) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_created_by_employee_id_fkey FOREIGN KEY (created_by_employee_id) REFERENCES public.employees(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_created_by_id_fkey FOREIGN KEY (created_by_id) REFERENCES public.users(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customers(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_asset_id_fkey FOREIGN KEY (asset_id) REFERENCES public.payment_qr_assets(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES public.customers(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_finalized_order_id_fkey FOREIGN KEY (finalized_order_id) REFERENCES public.orders(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_checkouts
    ADD CONSTRAINT payment_checkouts_quote_hash_fkey FOREIGN KEY (quote_hash) REFERENCES public.checkout_quotes(token_hash) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_actor_id_actor_role_fkey FOREIGN KEY (actor_id, actor_role) REFERENCES public.users(id, role) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_adjustment_id_fkey FOREIGN KEY (adjustment_id) REFERENCES public.customer_ledger(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_corrections
    ADD CONSTRAINT payment_corrections_payment_id_fkey FOREIGN KEY (payment_id) REFERENCES public.order_payments(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_qr_assets
    ADD CONSTRAINT payment_qr_assets_created_by_id_fkey FOREIGN KEY (created_by_id) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_qr_configuration
    ADD CONSTRAINT payment_qr_configuration_asset_id_fkey FOREIGN KEY (asset_id) REFERENCES public.payment_qr_assets(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.payment_qr_configuration
    ADD CONSTRAINT payment_qr_configuration_verified_by_id_fkey FOREIGN KEY (verified_by_id) REFERENCES public.users(id) ON UPDATE RESTRICT ON DELETE RESTRICT;

ALTER TABLE ONLY public.product_images
    ADD CONSTRAINT product_images_product_id_fkey FOREIGN KEY (product_id) REFERENCES public.products(id) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.product_prices
    ADD CONSTRAINT product_prices_product_id_pack_type_fkey FOREIGN KEY (product_id, pack_type) REFERENCES public.products(id, pack_type) ON UPDATE CASCADE ON DELETE RESTRICT;

ALTER TABLE ONLY public.products
    ADD CONSTRAINT products_category_id_fkey FOREIGN KEY (category_id) REFERENCES public.categories(id) ON UPDATE CASCADE ON DELETE RESTRICT;

\unrestrict R1ynrw6O0r6CkUb5e6Gu6tWh5mRALxa4N9JLhb9utvDbRgmSZ1aXXlAoefoHt6A

