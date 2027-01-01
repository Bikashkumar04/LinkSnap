ALTER TABLE app_users ALTER COLUMN password DROP NOT NULL;

CREATE TABLE oauth_accounts (
    id uuid PRIMARY KEY,
    user_id bigint NOT NULL REFERENCES app_users (id),
    provider varchar(32) NOT NULL,
    provider_user_id varchar(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT oauth_accounts_provider_identity_key UNIQUE (provider, provider_user_id),
    CONSTRAINT oauth_accounts_user_provider_key UNIQUE (user_id, provider)
);
