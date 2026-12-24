CREATE TABLE events (
    event_id text PRIMARY KEY,
    name text NOT NULL
);

CREATE TABLE seats (
    event_id text NOT NULL REFERENCES events (event_id),
    seat_label text NOT NULL,
    held_by text,
    hold_expires_at timestamptz,
    booked_by text,
    PRIMARY KEY (event_id, seat_label),
    CONSTRAINT hold_requires_holder_and_expiry CHECK (
        (held_by IS NULL) = (hold_expires_at IS NULL)
    ),
    CONSTRAINT booked_seat_has_no_hold CHECK (
        booked_by IS NULL OR held_by IS NULL
    )
);
