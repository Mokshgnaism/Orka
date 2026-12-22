-- One account per email address, whatever its capitals. Safe to run repeatedly.
CREATE UNIQUE INDEX IF NOT EXISTS users_email_lower ON users (lower(email));
