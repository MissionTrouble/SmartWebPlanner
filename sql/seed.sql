-- Smart Web Planner: sample data. Run after schema.sql:
--   mysql -u swp -p smartwebplanner < sql/seed.sql
--
-- Demo logins (password for both: "password123"):
--   nicholas / password123
--   daniel   / password123
--
-- Events are placed in the current week (relative to the day the script runs),
-- like the frontend's demo data.

SET NAMES utf8mb4;

INSERT INTO users (user_id, username, password_salt, password_hash) VALUES
    (1, 'nicholas', '3f9a1c7e5b2d4a6f8e0c1b3d5f7a9e2c',
        SHA2(CONCAT('3f9a1c7e5b2d4a6f8e0c1b3d5f7a9e2c', 'password123'), 256)),
    (2, 'daniel',   '8b4e2a6c0d1f3e5a7c9b2d4f6a8e0c1b',
        SHA2(CONCAT('8b4e2a6c0d1f3e5a7c9b2d4f6a8e0c1b', 'password123'), 256));

INSERT INTO categories (category_id, user_id, name, color) VALUES
    (1, 1, 'Task',  '#b9bfe6'),
    (2, 1, 'Class', '#a9d8d3'),
    (3, 1, 'Work',  '#f7c9a9'),
    (4, 1, 'Other', '#e6b9d8'),
    (5, 2, 'Task',  '#b9bfe6'),
    (6, 2, 'Class', '#a9d8d3'),
    (7, 2, 'Work',  '#f7c9a9'),
    (8, 2, 'Other', '#e6b9d8');

-- Monday 00:00 of the current week.
SET @mon = CAST(DATE_SUB(CURDATE(), INTERVAL WEEKDAY(CURDATE()) DAY) AS DATETIME);

INSERT INTO tasks (task_id, user_id, title, deadline, estimate_minutes, priority, status, notes) VALUES
    (1, 1, 'Project proposal',         @mon + INTERVAL 1 DAY + INTERVAL 23 HOUR, 120, 'high',   'done',        ''),
    (2, 1, 'Read chapter 5',           @mon + INTERVAL 3 DAY + INTERVAL 9 HOUR,   90, 'medium', 'todo',        'Textbook ch. 5'),
    (3, 1, 'Do CS HW',                 @mon + INTERVAL 4 DAY + INTERVAL 23 HOUR,  90, 'high',   'in_progress', ''),
    (4, 1, 'Milestone 1 README',       @mon + INTERVAL 4 DAY + INTERVAL 23 HOUR,  60, 'high',   'todo',        ''),
    (5, 1, 'Study for quiz',           @mon + INTERVAL 8 DAY + INTERVAL 9 HOUR,  NULL, 'low',   'todo',        ''),
    (6, 2, 'Login servlet',            @mon + INTERVAL 4 DAY + INTERVAL 23 HOUR, 120, 'high',   'todo',        '');

INSERT INTO events (user_id, category_id, task_id, title, start_time, end_time, priority, notes, locked) VALUES
    (1, 2, NULL, 'CSCI 3021 Lecture', @mon + INTERVAL 1 DAY + INTERVAL 570 MINUTE, @mon + INTERVAL 1 DAY + INTERVAL 645 MINUTE, '', '', TRUE),
    (1, 2, NULL, 'CSCI 3021 Lecture', @mon + INTERVAL 3 DAY + INTERVAL 570 MINUTE, @mon + INTERVAL 3 DAY + INTERVAL 645 MINUTE, '', '', TRUE),
    (1, 2, NULL, 'Other Class',       @mon + INTERVAL 1 DAY + INTERVAL 13 HOUR,    @mon + INTERVAL 1 DAY + INTERVAL 870 MINUTE, '', '', TRUE),
    (1, 2, NULL, 'Other Class',       @mon + INTERVAL 3 DAY + INTERVAL 13 HOUR,    @mon + INTERVAL 3 DAY + INTERVAL 870 MINUTE, '', '', TRUE),
    (1, 3, NULL, 'Campus job',        @mon + INTERVAL 1 DAY + INTERVAL 16 HOUR,    @mon + INTERVAL 1 DAY + INTERVAL 20 HOUR,    '', '', TRUE),
    (1, 3, NULL, 'Campus job',        @mon + INTERVAL 4 DAY + INTERVAL 9 HOUR,     @mon + INTERVAL 4 DAY + INTERVAL 13 HOUR,    '', '', TRUE),
    (1, 1, 1,    'Project proposal',  @mon + INTERVAL 14 HOUR,                     @mon + INTERVAL 16 HOUR,                     'high',   '', FALSE),
    (1, 1, 2,    'Read chapter 5',    @mon + INTERVAL 2 DAY + INTERVAL 19 HOUR,    @mon + INTERVAL 2 DAY + INTERVAL 1230 MINUTE, 'medium', '', FALSE),
    (1, 1, 3,    'Do CS HW',          @mon + INTERVAL 3 DAY + INTERVAL 15 HOUR,    @mon + INTERVAL 3 DAY + INTERVAL 990 MINUTE, 'high',   '', FALSE),
    (1, 4, NULL, 'Gym',               @mon + INTERVAL 5 DAY + INTERVAL 11 HOUR,    @mon + INTERVAL 5 DAY + INTERVAL 12 HOUR,    '', '', FALSE),
    (2, 6, NULL, 'CSCI 3021 Lecture', @mon + INTERVAL 1 DAY + INTERVAL 570 MINUTE, @mon + INTERVAL 1 DAY + INTERVAL 645 MINUTE, '', '', TRUE),
    (2, 6, NULL, 'CSCI 3021 Lecture', @mon + INTERVAL 3 DAY + INTERVAL 570 MINUTE, @mon + INTERVAL 3 DAY + INTERVAL 645 MINUTE, '', '', TRUE);

-- A few example agent tool calls so the log table isn't empty.
INSERT INTO agent_log (user_id, tool_name, input, output, success, `timestamp`) VALUES
    (1, 'list_tasks',
        '{"status":"todo"}',
        '{"success":true,"tasks":[{"task_id":2,"title":"Read chapter 5"},{"task_id":4,"title":"Milestone 1 README"}]}',
        TRUE, @mon + INTERVAL 10 HOUR),
    (1, 'create_event',
        '{"title":"Read chapter 5","start":"wed 19:00","end":"wed 20:30","task_id":2}',
        '{"success":true,"event_id":8}',
        TRUE, @mon + INTERVAL 10 HOUR + INTERVAL 1 MINUTE),
    (1, 'create_event',
        '{"title":"Do CS HW","start":"thu 13:30","end":"thu 15:00","task_id":3}',
        '{"success":false,"error":"Conflicts with Other Class (13:00-14:30)"}',
        FALSE, @mon + INTERVAL 10 HOUR + INTERVAL 2 MINUTE);
