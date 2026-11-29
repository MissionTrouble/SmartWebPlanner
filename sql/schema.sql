-- Smart Web Planner: database schema (MySQL 8 / MariaDB 10.5+)
--
-- Run against an existing database, e.g.
--   mysql -u swp -p smartwebplanner < sql/schema.sql
--
-- Re-running this script drops and recreates every table, so all data is lost.

SET NAMES utf8mb4;

DROP TABLE IF EXISTS agent_log;
DROP TABLE IF EXISTS events;
DROP TABLE IF EXISTS recurring_events;
DROP TABLE IF EXISTS tasks;
DROP TABLE IF EXISTS recurring_tasks;
DROP TABLE IF EXISTS categories;
DROP TABLE IF EXISTS users;

-- Accounts. Passwords are stored as SHA-256(salt + password), hex encoded.
CREATE TABLE users (
    user_id        INT          NOT NULL AUTO_INCREMENT,
    username       VARCHAR(50)  NOT NULL,
    password_salt  CHAR(32)     NOT NULL,
    password_hash  CHAR(64)     NOT NULL,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id),
    UNIQUE KEY uq_users_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Each user's event types (Task, Class, Work, ...) with the colour shown on
-- the calendar.
CREATE TABLE categories (
    category_id  INT          NOT NULL AUTO_INCREMENT,
    user_id      INT          NOT NULL,
    name         VARCHAR(30)  NOT NULL,
    color        CHAR(7)      NOT NULL,
    PRIMARY KEY (category_id),
    UNIQUE KEY uq_categories_user_name (user_id, name),
    CONSTRAINT fk_categories_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_categories_color CHECK (color REGEXP '^#[0-9A-Fa-f]{6}$')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;


-- Recurrence rules for groups of repeating tasks
CREATE TABLE recurring_tasks (
    recurrence_id	INT		NOT NULL AUTO_INCREMENT,
    user_id		INT		NOT NULL,
    frequency		VARCHAR(10)	NOT NULL,
    first_deadline	DATETIME	NOT NULL,
    repeat_until	DATE		NOT NULL,
    created_at		IMESTAMP	NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (recurrence_id),
    CONSTRAINT fk_recurring_tasks_user
	FOREIGN KEY (user_id)
	REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT chk_recurrence_frequency
	CHECK (frequency IN (
	    'daily', 'weekly', 'biweekly', 'monthly'
	)),
    CONSTRAINT chk_recurrence_dates
	CHECK (repeat_until >= DATE(first_deadline))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4; 


-- Things the user has to get done: a deadline and an estimate of how long the
-- task takes. The agent schedules tasks by creating events for them.
CREATE TABLE tasks (
    task_id           INT           NOT NULL AUTO_INCREMENT,
    user_id           INT           NOT NULL,
    title             VARCHAR(100)  NOT NULL,
    deadline          DATETIME      NULL,
    estimate_minutes  INT           NULL,
    priority          VARCHAR(6)    NOT NULL DEFAULT '',
    status            VARCHAR(11)   NOT NULL DEFAULT 'todo',
    notes             VARCHAR(500)  NOT NULL DEFAULT '',
    created_at        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    recurrence_id     INT	    NULL,
    PRIMARY KEY (task_id),
    KEY idx_tasks_user_deadline (user_id, deadline),
    CONSTRAINT uq_task_occurrence
	UNIQUE (recurrence_id, deadline),
    CONSTRAINT fk_tasks_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE,
    CONSTRAINT fk_tasks_recurrence FOREIGN KEY (recurrence_id)
	REFERENCES recurring_tasks (recurrence_id) ON DELETE SET NULL,
    CONSTRAINT chk_tasks_priority CHECK (priority IN ('', 'low', 'medium', 'high')),
    CONSTRAINT chk_tasks_status   CHECK (status IN ('todo', 'in_progress', 'done')),
    CONSTRAINT chk_tasks_estimate CHECK (estimate_minutes IS NULL OR estimate_minutes > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;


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



-- Time blocks on the weekly calendar. Matches the frontend event shape
-- (title, type, start, end, priority, notes, locked). task_id links a block
-- to the task it was scheduled for, if any.
CREATE TABLE events (
    event_id     INT           NOT NULL AUTO_INCREMENT,
    user_id      INT           NOT NULL,
    category_id  INT           NOT NULL,
    task_id      INT           NULL,
    title        VARCHAR(100)  NOT NULL,
    start_time   DATETIME      NOT NULL,
    end_time     DATETIME      NOT NULL,
    priority     VARCHAR(6)    NOT NULL DEFAULT '',
    notes        VARCHAR(500)  NOT NULL DEFAULT '',
    locked       BOOLEAN       NOT NULL DEFAULT FALSE,
    recurrence_id	INT    NULL,
    PRIMARY KEY (event_id),
    -- The calendar asks for "this user's events in this week".
    KEY idx_events_user_start (user_id, start_time),
    KEY idx_events_category (category_id),
    KEY idx_events_task (task_id),
    CONSTRAINT fk_events_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE,
    -- CASCADE (not RESTRICT) so deleting a user can cascade through
    -- categories; the app moves events out of a category before deleting it.
    CONSTRAINT fk_events_category FOREIGN KEY (category_id)
        REFERENCES categories (category_id) ON DELETE CASCADE,
    CONSTRAINT fk_events_task FOREIGN KEY (task_id)
        REFERENCES tasks (task_id) ON DELETE SET NULL,
    CONSTRAINT fk_events_recurrence
	FOREIGN KEY (recurrence_id)
	REFERENCES recurring_events (recurrence_id)
	ON DELETE SET NULL,
    CONSTRAINT uq_event_occurrence
	UNIQUE (recurrence_id, start_time),
    CONSTRAINT chk_events_times    CHECK (end_time > start_time),
    CONSTRAINT chk_events_priority CHECK (priority IN ('', 'low', 'medium', 'high'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- One row per tool call the agent makes: which tool, the arguments the model
-- sent (input), and what the tool returned (output), both as JSON text.
CREATE TABLE agent_log (
    log_id     BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    INT          NOT NULL,
    tool_name  VARCHAR(50)  NOT NULL,
    input      TEXT         NOT NULL,
    output     TEXT         NULL,
    success    BOOLEAN      NOT NULL DEFAULT TRUE,
    `timestamp` TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (log_id),
    KEY idx_agent_log_user_time (user_id, `timestamp`),
    KEY idx_agent_log_tool (tool_name),
    CONSTRAINT fk_agent_log_user FOREIGN KEY (user_id)
        REFERENCES users (user_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
