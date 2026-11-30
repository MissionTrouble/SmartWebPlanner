
CREATE TABLE recurring_events (
    recurrence_id INT NOT NULL AUTO_INCREMENT,
    user_id INT NOT NULL,
    frequency VARCHAR(10) NOT NULL,
    first_start DATETIME NOT NULL,
    repeat_until DATE NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    PRIMARY KEY (recurrence_id),

    CONSTRAINT fk_recurring_events_user
        FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE,

    CONSTRAINT chk_event_recurrence_frequency
        CHECK (frequency IN (
            'daily', 'weekly', 'biweekly', 'monthly'
        )),

    CONSTRAINT chk_event_recurrence_dates
        CHECK (repeat_until >= DATE(first_start))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

ALTER TABLE events
    ADD COLUMN recurrence_id INT NULL,

    ADD CONSTRAINT fk_events_recurrence
        FOREIGN KEY (recurrence_id)
        REFERENCES recurring_events (recurrence_id)
        ON DELETE SET NULL,

    ADD CONSTRAINT uq_event_occurrence
        UNIQUE (recurrence_id, start_time);

