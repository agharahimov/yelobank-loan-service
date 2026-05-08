-- V9: Add created_at and updated_at timestamps to loan_offers
-- Adds nullable timestamp columns to support audit fields used by the application
ALTER TABLE loan_offers
  ADD COLUMN IF NOT EXISTS created_at TIMESTAMP,
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP;

-- Optionally backfill created_at/updated_at with current timestamp for existing rows
-- Uncomment the following line if you want existing rows to have a non-null timestamp
-- UPDATE loan_offers SET created_at = now() WHERE created_at IS NULL;

