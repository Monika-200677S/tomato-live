-- Fresh databases get these tables; databases from the first version keep theirs.
CREATE TABLE IF NOT EXISTS app_users (
    id uuid PRIMARY KEY,
    email varchar(255) NOT NULL UNIQUE,
    password varchar(255) NOT NULL,
    role varchar(20) NOT NULL,
    lat double precision,
    lng double precision
);
CREATE TABLE IF NOT EXISTS riders (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    capacity integer NOT NULL,
    active_orders integer NOT NULL
);
CREATE TABLE IF NOT EXISTS customer_orders (
    id uuid PRIMARY KEY,
    customer_id uuid NOT NULL,
    restaurant_id uuid NOT NULL,
    rider_id uuid,
    idempotency_key varchar(255) NOT NULL,
    status varchar(20) NOT NULL,
    delivery_address varchar(255),
    customer_lat double precision,
    customer_lng double precision,
    restaurant_lat double precision,
    restaurant_lng double precision,
    created_at timestamp(6) with time zone NOT NULL
);
CREATE TABLE IF NOT EXISTS rider_offers (
    id uuid PRIMARY KEY,
    order_id uuid NOT NULL,
    rider_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    status varchar(20) NOT NULL
);
CREATE TABLE IF NOT EXISTS payment_events (
    event_id varchar(255) PRIMARY KEY,
    processed_at timestamp(6) with time zone NOT NULL
);
CREATE TABLE IF NOT EXISTS dispatch_jobs (
    order_id uuid PRIMARY KEY,
    run_at timestamp(6) with time zone NOT NULL
);
