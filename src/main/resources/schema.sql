CREATE TABLE IF NOT EXISTS products (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku varchar(40) UNIQUE NOT NULL,
    name varchar(120) NOT NULL,
    minimum bigint NOT NULL CHECK (minimum >= 0),
    quantity bigint NOT NULL DEFAULT 0 CHECK (quantity >= 0)
);

CREATE TABLE IF NOT EXISTS movements (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id bigint NOT NULL REFERENCES products(id),
    request_id uuid NOT NULL,
    delta bigint NOT NULL CHECK (delta <> 0),
    balance bigint NOT NULL CHECK (balance >= 0),
    note varchar(200) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (product_id, request_id)
);
CREATE INDEX IF NOT EXISTS movement_history ON movements(product_id, id DESC);
