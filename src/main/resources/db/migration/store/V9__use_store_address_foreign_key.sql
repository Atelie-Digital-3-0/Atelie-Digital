DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM store.store_addresses a
        LEFT JOIN store.stores s ON s.id = a.store_id
        WHERE a.store_id IS NOT NULL
          AND (s.id IS NULL OR s.address_id <> a.id)
    ) THEN
        RAISE EXCEPTION 'Cannot remove store_addresses.store_id: it contains a non-matching store/address relationship';
    END IF;
END $$;

ALTER TABLE store.store_addresses
    DROP CONSTRAINT fk_store_address_store,
    DROP COLUMN store_id;
