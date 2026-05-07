ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS password_hash VARCHAR(255),
    ADD COLUMN IF NOT EXISTS role VARCHAR(32) NOT NULL DEFAULT 'CUSTOMER';

-- Make password required once auth registration is in place.
ALTER TABLE customers
    ALTER COLUMN password_hash SET NOT NULL;

