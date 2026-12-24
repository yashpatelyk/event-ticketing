ALTER TABLE seats ADD COLUMN hold_id uuid;

-- Give existing holds an ID before enforcing the new rule.
UPDATE seats
SET hold_id = gen_random_uuid()
WHERE held_by IS NOT NULL;

ALTER TABLE seats ADD CONSTRAINT hold_requires_id CHECK (
    (held_by IS NULL) = (hold_id IS NULL)
);
