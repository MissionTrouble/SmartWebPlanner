# Smart Web Planner — Milestone 1: Backend, Database, and Agent

Daniel Marmolejo, Nicholas McGrane · CSCI 3021 · https://github.com/MissionTrouble/SmartWebPlanner

A weekly planner for college students. The calendar frontend (HTML/CSS/JS) talks to Java servlets on
Tomcat 10, which store data in MySQL and run a Gemini agent that can read and schedule the user's tasks.

## Database

**Choice:** MySQL, using **MariaDB 11** (the MySQL-compatible server Arch Linux ships) on `localhost`.
The scripts were tested unchanged on both MariaDB 11 and MySQL 8.4. Driver: **MySQL Connector/J 8.4.0**
(`com.mysql:mysql-connector-j`, bundled in the WAR through Maven).

| Table | Purpose | Keys and relationships |
|---|---|---|
| `users` | Accounts; password stored as SHA-256(salt + password) | PK `user_id`, unique `username` |
| `categories` | A user's event types (Task, Class, ...) and colours | PK `category_id`, FK `user_id` → users, unique (`user_id`, `name`) |
| `tasks` | To-dos with deadline, time estimate, priority, status | PK `task_id`, FK `user_id` → users, index (`user_id`, `deadline`) |
| `events` | Calendar time blocks | PK `event_id`, FKs `user_id` → users, `category_id` → categories, `task_id` → tasks (nullable); index (`user_id`, `start_time`) |
| `agent_log` | One row per tool call | PK `log_id`, FK `user_id` → users, columns `tool_name`, `input`, `output`, `success`, `timestamp`; index (`user_id`, `timestamp`) |

Deleting a user cascades to all of their rows. CHECK constraints reject bad priorities, colours, and
events whose end is before their start.

Scripts: `sql/schema.sql` (drops and recreates all tables) and `sql/seed.sql` (sample data).
Demo logins: **nicholas / password123** and **daniel / password123**.

## How to run

Requirements: JDK 17, Maven, Tomcat 10.1, MySQL 8 or MariaDB 10.5+.

1. Create the database and user, then load the scripts:
   ```sh
   sudo mariadb -e "CREATE DATABASE smartwebplanner CHARACTER SET utf8mb4;
     CREATE USER 'swp'@'localhost' IDENTIFIED BY '<password>';
     GRANT ALL PRIVILEGES ON smartwebplanner.* TO 'swp'@'localhost';"
   mariadb -u swp -p smartwebplanner < sql/schema.sql
   mariadb -u swp -p smartwebplanner < sql/seed.sql
   ```
2. Give Tomcat its configuration through **environment variables** (nothing secret is stored in the repo).
   With the systemd service: `sudo systemctl edit tomcat10`, then add:
   ```ini
   [Service]
   Environment=SWP_DB_PASSWORD=<database password>
   Environment=GEMINI_API_KEY=<Google AI Studio key>
   ```
   | Variable | Default | Meaning |
   |---|---|---|
   | `SWP_DB_URL` | `jdbc:mysql://localhost:3306/smartwebplanner` | JDBC URL (host, port, database name) |
   | `SWP_DB_USER` | `swp` | Database user |
   | `SWP_DB_PASSWORD` | *(required)* | Database password, read in `com.smartwebplanner.db.Db` |
   | `GEMINI_API_KEY` | *(required for the agent)* | Gemini key, read in `com.smartwebplanner.agent.GeminiClient` |
   | `GEMINI_MODEL` | `gemini-3.5-flash-lite` | Gemini model name |
3. Build and deploy, then restart Tomcat so it picks up the variables:
   ```sh
   cd SmartWebPlanner        # the Maven/NetBeans project folder
   mvn clean package
   sudo cp target/SmartWebPlanner.war /var/lib/tomcat10/webapps/
   sudo systemctl restart tomcat10
   ```
4. Open http://localhost:8080/SmartWebPlanner/ and log in.

## Servlets

All endpoints return JSON with a `success` field (and `error` on failure). Every endpoint except
login and session returns 401 unless the user is logged in.

| Servlet | URL | Method | Agent tool / purpose |
|---|---|---|---|
| `TasksServlet` | `/api/tasks` | GET | **`get_tasks`**: the user's tasks, by deadline |
| `TasksServlet` | `/api/tasks` | POST | **`create_tasks`**: add a task (title, deadline, estimate, priority) — *changes state* |
| `AvailabilityServlet` | `/api/availability` | GET | **`get_availability`**: busy blocks and free slots in a time range |
| `EventsServlet` | `/api/events` | POST | **`create_event`**: add a time block, rejected if it overlaps another event — *changes state* |
| `EventsServlet` | `/api/events` | GET, PUT, DELETE | Load, edit, drag or delete calendar entries (UI only, not agent tools) |
| `AgentServlet` | `/api/agent` | POST | Runs the agent for a `goal` (see below) |
| `AgentLogServlet` | `/api/agent-log` | GET | The user's 50 most recent `agent_log` rows |
| `CategoriesServlet` | `/api/categories` | GET, PUT | List or replace the user's categories |
| `AuthServlet` | `/api/login`, `/api/logout`, `/api/session` | POST, POST, GET | Log in, log out, check session |

Every tool call, whether it comes from a form or from the agent, goes through
`com.smartwebplanner.agent.ToolExecutor.execute`, which checks the tool is supported (`isSupportedTool`),
validates the input, runs it against the database, and writes the call to `agent_log`.

**Agent loop:** `AgentServlet` → `PlannerAgent` sends the goal, the current date, and the four tool
definitions from `ToolExecutor` to Gemini through `GeminiClient`, using Gemini's native function calling. It runs each function call the model returns, sends the results back,
and repeats until the model replies in text (at most 6 rounds). A failed call, such as a time conflict,
goes back to the model so it can pick different arguments. The page shows the reply and every tool call
("ask ai" button on the calendar).

## Changes from the proposal

- **MariaDB** instead of Oracle MySQL: same SQL and driver, but it's what I already had locally installed.
- **Deployment:** GitHub Pages only hosts static files and can't run Tomcat or the database, so the app
  runs on Tomcat (locally for this milestone).

## Team contributions

**Nicholas McGrane:** Made UI, and set up MySQL database.

**Daniel Marmolejo:** Made AI agent client

## AI tool use


