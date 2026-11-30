ALTER TABLE app_user DROP CONSTRAINT app_user_role_check;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_check CHECK (role IN ('STUDENT', 'PROFESSOR', 'ADMIN', 'SUPERVISOR'));
ALTER TABLE app_user ADD COLUMN password_hash VARCHAR(100);
