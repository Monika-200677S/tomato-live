-- Additive upgrade: no table, column or row is removed.
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS lat double precision;
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS lng double precision;

ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS request_hash varchar(64) NOT NULL DEFAULT '';
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS total numeric(12,2);
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS paid boolean NOT NULL DEFAULT false;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS paid_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS accepted_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS ready_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS assigned_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS picked_up_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS delivered_at timestamp(6) with time zone;
ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS cancelled_at timestamp(6) with time zone;

-- Columns only the first version wrote must not block new inserts.
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT table_name, column_name FROM information_schema.columns
             WHERE table_schema = current_schema() AND is_nullable = 'NO'
               AND (table_name, column_name) IN (('customer_orders','total_amount'),
                   ('customer_orders','updated_at'), ('customer_orders','version'),
                   ('riders','available'), ('riders','version'))
    LOOP
        EXECUTE format('ALTER TABLE %I ALTER COLUMN %I DROP NOT NULL', c.table_name, c.column_name);
    END LOOP;

    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
               AND table_name = 'customer_orders' AND column_name = 'total_amount') THEN
        UPDATE customer_orders SET total = total_amount WHERE total IS NULL;
    END IF;

    -- The first version stored ids as text. Originals are kept in legacy_* columns.
    FOR c IN SELECT column_name FROM information_schema.columns
             WHERE table_schema = current_schema() AND table_name = 'customer_orders'
               AND column_name IN ('customer_id','restaurant_id','rider_id')
               AND data_type = 'character varying'
    LOOP
        EXECUTE format('ALTER TABLE customer_orders ADD COLUMN IF NOT EXISTS %I varchar(255)',
                       'legacy_' || c.column_name);
        EXECUTE format('UPDATE customer_orders SET %I = %I', 'legacy_' || c.column_name, c.column_name);
        EXECUTE format('ALTER TABLE customer_orders ALTER COLUMN %I DROP NOT NULL', c.column_name);
        EXECUTE format($f$ALTER TABLE customer_orders ALTER COLUMN %I TYPE uuid USING
            CASE WHEN %I ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
                 THEN %I::uuid END$f$, c.column_name, c.column_name, c.column_name);
    END LOOP;
END $$;

-- Backfill only missing values, so old rows stay readable.
UPDATE customer_orders SET customer_id = '00000000-0000-0000-0000-000000000000' WHERE customer_id IS NULL;
UPDATE customer_orders SET restaurant_id = '00000000-0000-0000-0000-000000000000' WHERE restaurant_id IS NULL;
UPDATE customer_orders SET total = 0 WHERE total IS NULL;
UPDATE customer_orders SET restaurant_lat = 0 WHERE restaurant_lat IS NULL;
UPDATE customer_orders SET restaurant_lng = 0 WHERE restaurant_lng IS NULL;
UPDATE customer_orders SET idempotency_key = 'legacy-' || id WHERE idempotency_key IS NULL;

ALTER TABLE customer_orders ALTER COLUMN customer_id SET NOT NULL;
ALTER TABLE customer_orders ALTER COLUMN restaurant_id SET NOT NULL;
ALTER TABLE customer_orders ALTER COLUMN idempotency_key SET NOT NULL;
ALTER TABLE customer_orders ALTER COLUMN total SET NOT NULL;
ALTER TABLE customer_orders ALTER COLUMN restaurant_lat SET NOT NULL;
ALTER TABLE customer_orders ALTER COLUMN restaurant_lng SET NOT NULL;

-- Idempotency keys are now unique per customer instead of globally.
DO $$
DECLARE c record;
BEGIN
    FOR c IN SELECT con.conname FROM pg_constraint con
             WHERE con.conrelid = 'customer_orders'::regclass AND con.contype = 'u'
               AND (SELECT array_agg(a.attname::text) FROM pg_attribute a
                    WHERE a.attrelid = con.conrelid AND a.attnum = ANY (con.conkey)) = ARRAY['idempotency_key']
    LOOP
        EXECUTE format('ALTER TABLE customer_orders DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;
CREATE UNIQUE INDEX IF NOT EXISTS ux_orders_customer_key ON customer_orders (customer_id, idempotency_key);
CREATE INDEX IF NOT EXISTS ix_orders_status ON customer_orders (status);
CREATE INDEX IF NOT EXISTS ix_orders_rider ON customer_orders (rider_id);

-- At most one open or accepted offer per order, enforced by the database itself.
UPDATE rider_offers SET status = 'EXPIRED' WHERE status = 'PENDING' AND expires_at < now();
CREATE UNIQUE INDEX IF NOT EXISTS ux_offer_one_active_per_order
    ON rider_offers (order_id) WHERE status IN ('PENDING','ACCEPTED');
CREATE INDEX IF NOT EXISTS ix_offers_rider ON rider_offers (rider_id, status);
CREATE INDEX IF NOT EXISTS ix_jobs_run_at ON dispatch_jobs (run_at);
CREATE UNIQUE INDEX IF NOT EXISTS ux_riders_user ON riders (user_id);
