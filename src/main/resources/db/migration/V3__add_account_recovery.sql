ALTER TABLE app_users
    ADD COLUMN session_version bigint NOT NULL DEFAULT 0;

CREATE TABLE password_reset_tokens (
    id uuid PRIMARY KEY,
    user_id bigint NOT NULL UNIQUE REFERENCES app_users (id),
    token_hash varchar(64) NOT NULL UNIQUE,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL
);
