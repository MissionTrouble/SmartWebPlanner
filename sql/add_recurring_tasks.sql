CREATE TABLE recurring_tasks (
	recurrence_id INT NOT NULL AUTO_INCREMENT,
	user_id INT NOT NULL,
	frequency VARCHAR(10) NOT NULL,
	first_deadline DATETIME NOT NULL,
	repeat_until DATE NOT NULL,
	created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

	PRIMARY KEY (recurrence_id),

	CONSTRAINT fk_recurring_tasks_user
		FOREIGN KEY (user_id)
		REFERENCES users(user_id)
		ON DELETE CASCADE,

	CONSTRAINT chk_recurrence_frequency
		CHECK (frequency IN (
			'daily',
			'weekly',
			'biweekly',
			'monthly'
		)),

	CONSTRAINT chk_recurrence_dates
		CHECK (repeat_until >= DATE(first_deadline))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4; 

ALTER TABLE tasks
	ADD COLUMN recurrence_id INT NULL,
	
	ADD CONSTRAINT fk_tasks_recurrence
		FOREIGN KEY (recurrence_id)	
		REFERENCES recurring_tasks(recurrence_id)
		ON DELETE SET NULL,
	
	ADD CONSTRAINT uq_task_occurence
		UNIQUE (recurrence_id, deadline);
