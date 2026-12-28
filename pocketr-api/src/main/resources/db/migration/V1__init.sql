CREATE TABLE public.account (
    currency character varying(3) NOT NULL,
    archived_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    owner_user_id bigint NOT NULL,
    id uuid NOT NULL,
    name character varying(255) NOT NULL,
    status character varying(255) DEFAULT 'ACTIVE' NOT NULL,
    type character varying(255) NOT NULL,
    CONSTRAINT account_status_archived_at_check CHECK ((((status)::text = 'ACTIVE'::text) AND (archived_at IS NULL)) OR (((status)::text = 'ARCHIVED'::text) AND (archived_at IS NOT NULL))),
    CONSTRAINT account_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'ARCHIVED'::character varying])::text[]))),
    CONSTRAINT account_type_check CHECK (((type)::text = ANY ((ARRAY['ASSET'::character varying, 'LIABILITY'::character varying, 'INCOME'::character varying, 'EXPENSE'::character varying, 'EQUITY'::character varying])::text[])))
);

CREATE TABLE public.account_current_balance (
    raw_balance_minor bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    account_id uuid NOT NULL
);

CREATE TABLE public.app_settings (
    id smallint DEFAULT 1 NOT NULL,
    base_currency character varying(3) NOT NULL,
    CONSTRAINT ck_app_settings_singleton CHECK (id = 1)
);

CREATE TABLE public.bank_account (
    account_id uuid NOT NULL,
    connection_id uuid NOT NULL,
    id uuid NOT NULL,
    provider_account_uid character varying(255) NOT NULL,
    provider_account_key text NOT NULL
);

CREATE TABLE public.bank_connection (
    valid_until timestamp(6) with time zone NOT NULL,
    owner_user_id bigint NOT NULL,
    id uuid NOT NULL,
    bank_country character varying(2) NOT NULL,
    bank_name character varying(255) NOT NULL,
    provider character varying(64) NOT NULL,
    session_id character varying(255) NOT NULL
);

CREATE TABLE public.bank_imported_txn (
    amount_minor bigint NOT NULL,
    booking_date date NOT NULL,
    account_id uuid NOT NULL,
    id uuid NOT NULL,
    description text NOT NULL,
    external_ref character varying(255) NOT NULL
);

CREATE TABLE public.bank_provider_credentials (
    owner_user_id bigint NOT NULL,
    provider character varying(64) NOT NULL,
    settings text NOT NULL
);

CREATE TABLE public.bank_txn_sync_log (
    created_at timestamp(6) with time zone NOT NULL,
    owner_user_id bigint NOT NULL,
    id uuid NOT NULL,
    bank_name character varying(255) NOT NULL,
    -- Only what differs between the types; what every entry has is a column.
    data jsonb NOT NULL,
    reason character varying(64) NOT NULL,
    type character varying(64) NOT NULL
);

CREATE TABLE public.category_tag (
    color character varying(7),
    created_at timestamp(6) with time zone NOT NULL,
    owner_user_id bigint NOT NULL,
    id uuid NOT NULL,
    name character varying(255) NOT NULL
);

CREATE TABLE public.currencies (
    code character varying(3) NOT NULL,
    minor_unit smallint NOT NULL,
    name character varying(255) NOT NULL,
    symbol character varying(255) NOT NULL
);

CREATE TABLE public.currencies_exchange_rates (
    rate numeric(38,18) NOT NULL,
    provider_date date NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    base_currency character varying(3) NOT NULL,
    quote_currency character varying(3) NOT NULL,
    CONSTRAINT currencies_exchange_rates_rate_check CHECK (rate > 0)
);

CREATE TABLE public.household (
    created_at timestamp(6) with time zone NOT NULL,
    created_by bigint NOT NULL,
    rollover_day integer DEFAULT 1 NOT NULL,
    id uuid NOT NULL,
    name character varying(255) NOT NULL
);

CREATE TABLE public.household_account_share (
    shared_at timestamp(6) with time zone NOT NULL,
    shared_by bigint NOT NULL,
    account_id uuid NOT NULL,
    household_id uuid NOT NULL
);

CREATE TABLE public.household_member (
    invited_at timestamp(6) with time zone,
    invited_by bigint,
    joined_at timestamp(6) with time zone,
    user_id bigint NOT NULL,
    household_id uuid NOT NULL,
    role character varying(255) NOT NULL,
    status character varying(255) NOT NULL,
    CONSTRAINT household_member_role_check CHECK (((role)::text = ANY ((ARRAY['OWNER'::character varying, 'ADMIN'::character varying, 'MEMBER'::character varying])::text[]))),
    CONSTRAINT household_member_status_check CHECK (((status)::text = ANY ((ARRAY['INVITED'::character varying, 'ACTIVE'::character varying])::text[])))
);

CREATE TABLE public.ledger_split (
    amount_minor bigint NOT NULL,
    exchange_rate numeric(38,18) DEFAULT 1 NOT NULL,
    account_id uuid NOT NULL,
    category_tag_id uuid,
    id uuid NOT NULL,
    txn_id uuid NOT NULL,
    side character varying(255) NOT NULL,
    -- The bank's reference on the split of the bank's account, once its draft is approved or linked. Set by the
    -- Inbox only, never by the user. Per split, so a transfer between two connected accounts carries both references.
    external_ref character varying(255),
    CONSTRAINT ledger_split_side_check CHECK (((side)::text = ANY ((ARRAY['DEBIT'::character varying, 'CREDIT'::character varying])::text[])))
);

CREATE TABLE public.ledger_txn (
    currency character varying(3) NOT NULL,
    txn_date date NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by_user_id bigint NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    household_id uuid,
    id uuid NOT NULL,
    description text NOT NULL
);

CREATE TABLE public.user_roles (
    id bigint NOT NULL,
    user_id bigint,
    role character varying(255)
);

ALTER TABLE public.user_roles ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.user_roles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.users (
    user_id bigint NOT NULL,
    avatar_path character varying(255),
    email character varying(255) NOT NULL,
    first_name character varying(255),
    language character varying(10) DEFAULT 'en' NOT NULL,
    last_name character varying(255),
    password character varying(255) NOT NULL,
    rollover_day integer DEFAULT 1 NOT NULL
);

ALTER TABLE public.users ALTER COLUMN user_id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.users_user_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

ALTER TABLE ONLY public.account_current_balance
    ADD CONSTRAINT account_current_balance_pkey PRIMARY KEY (account_id);

ALTER TABLE ONLY public.account
    ADD CONSTRAINT account_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.app_settings
    ADD CONSTRAINT app_settings_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.bank_account
    ADD CONSTRAINT bank_account_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.bank_account
    ADD CONSTRAINT uk_bank_account_account UNIQUE (account_id);

ALTER TABLE ONLY public.bank_connection
    ADD CONSTRAINT bank_connection_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.bank_imported_txn
    ADD CONSTRAINT bank_imported_txn_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.bank_imported_txn
    ADD CONSTRAINT uk_bank_imported_txn_account_ref UNIQUE (account_id, external_ref);

ALTER TABLE ONLY public.bank_provider_credentials
    ADD CONSTRAINT bank_provider_credentials_pkey PRIMARY KEY (owner_user_id, provider);

ALTER TABLE ONLY public.bank_txn_sync_log
    ADD CONSTRAINT bank_txn_sync_log_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.category_tag
    ADD CONSTRAINT category_tag_owner_user_id_name_key UNIQUE (owner_user_id, name);

ALTER TABLE ONLY public.category_tag
    ADD CONSTRAINT category_tag_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.currencies_exchange_rates
    ADD CONSTRAINT currencies_exchange_rates_pkey PRIMARY KEY (base_currency, quote_currency);

ALTER TABLE ONLY public.currencies
    ADD CONSTRAINT currencies_pkey PRIMARY KEY (code);

ALTER TABLE ONLY public.household_account_share
    ADD CONSTRAINT household_account_share_pkey PRIMARY KEY (account_id, household_id);

ALTER TABLE ONLY public.household_member
    ADD CONSTRAINT household_member_pkey PRIMARY KEY (user_id, household_id);

ALTER TABLE ONLY public.household
    ADD CONSTRAINT household_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ledger_split
    ADD CONSTRAINT ledger_split_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.ledger_txn
    ADD CONSTRAINT ledger_txn_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT user_roles_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_email_key UNIQUE (email);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (user_id);

CREATE INDEX idx_account_current_balance_updated_at ON public.account_current_balance USING btree (updated_at);

CREATE INDEX idx_account_owner ON public.account USING btree (owner_user_id);

CREATE UNIQUE INDEX uk_account_active_owner_type_currency_name
    ON public.account USING btree (owner_user_id, type, currency, name)
    WHERE ((status)::text = 'ACTIVE'::text);

CREATE INDEX idx_bank_account_connection ON public.bank_account USING btree (connection_id);

CREATE INDEX idx_bank_connection_owner ON public.bank_connection USING btree (owner_user_id);

CREATE INDEX idx_bank_txn_sync_log_owner_created ON public.bank_txn_sync_log USING btree (owner_user_id, created_at);

CREATE INDEX idx_ledger_txn_creator ON public.ledger_txn USING btree (created_by_user_id);

CREATE INDEX idx_ledger_txn_date ON public.ledger_txn USING btree (txn_date);

CREATE INDEX idx_ledger_txn_household ON public.ledger_txn USING btree (household_id);

CREATE INDEX idx_ledger_txn_household_date ON public.ledger_txn USING btree (household_id, txn_date);

CREATE INDEX idx_member_household ON public.household_member USING btree (household_id);

CREATE INDEX idx_member_household_status ON public.household_member USING btree (household_id, status);

CREATE INDEX idx_member_user_status ON public.household_member USING btree (user_id, status);

CREATE INDEX idx_split_account ON public.ledger_split USING btree (account_id);

CREATE INDEX idx_split_txn ON public.ledger_split USING btree (txn_id);

-- Unique, so a bank transaction can never be linked to two ledger splits.
CREATE UNIQUE INDEX idx_ledger_split_account_external_ref ON public.ledger_split USING btree (account_id, external_ref) WHERE external_ref IS NOT NULL;

ALTER TABLE ONLY public.ledger_split
    ADD CONSTRAINT fk_ledger_split_txn FOREIGN KEY (txn_id) REFERENCES public.ledger_txn(id);

ALTER TABLE ONLY public.ledger_split
    ADD CONSTRAINT fk_ledger_split_account FOREIGN KEY (account_id) REFERENCES public.account(id);

ALTER TABLE ONLY public.household_member
    ADD CONSTRAINT fk_household_member_user FOREIGN KEY (user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.category_tag
    ADD CONSTRAINT fk_category_tag_owner FOREIGN KEY (owner_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.ledger_split
    ADD CONSTRAINT fk_ledger_split_category_tag FOREIGN KEY (category_tag_id) REFERENCES public.category_tag(id);

ALTER TABLE ONLY public.account_current_balance
    ADD CONSTRAINT fk_account_current_balance_account FOREIGN KEY (account_id) REFERENCES public.account(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.ledger_txn
    ADD CONSTRAINT fk_ledger_txn_household FOREIGN KEY (household_id) REFERENCES public.household(id);

ALTER TABLE ONLY public.ledger_txn
    ADD CONSTRAINT fk_ledger_txn_currency FOREIGN KEY (currency) REFERENCES public.currencies(code);

ALTER TABLE ONLY public.household_member
    ADD CONSTRAINT fk_household_member_household FOREIGN KEY (household_id) REFERENCES public.household(id);

ALTER TABLE ONLY public.account
    ADD CONSTRAINT fk_account_currency FOREIGN KEY (currency) REFERENCES public.currencies(code);

ALTER TABLE ONLY public.app_settings
    ADD CONSTRAINT fk_app_settings_base_currency FOREIGN KEY (base_currency) REFERENCES public.currencies(code);

ALTER TABLE ONLY public.currencies_exchange_rates
    ADD CONSTRAINT fk_currency_rate_base FOREIGN KEY (base_currency) REFERENCES public.currencies(code);

ALTER TABLE ONLY public.currencies_exchange_rates
    ADD CONSTRAINT fk_currency_rate_quote FOREIGN KEY (quote_currency) REFERENCES public.currencies(code);

ALTER TABLE ONLY public.user_roles
    ADD CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.household_account_share
    ADD CONSTRAINT fk_household_account_share_account FOREIGN KEY (account_id) REFERENCES public.account(id);

ALTER TABLE ONLY public.household_account_share
    ADD CONSTRAINT fk_household_account_share_household FOREIGN KEY (household_id) REFERENCES public.household(id);

ALTER TABLE ONLY public.ledger_txn
    ADD CONSTRAINT fk_ledger_txn_created_by FOREIGN KEY (created_by_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.household_member
    ADD CONSTRAINT fk_household_member_invited_by FOREIGN KEY (invited_by) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.account
    ADD CONSTRAINT fk_account_owner FOREIGN KEY (owner_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.household
    ADD CONSTRAINT fk_household_created_by FOREIGN KEY (created_by) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.household_account_share
    ADD CONSTRAINT fk_household_account_share_shared_by FOREIGN KEY (shared_by) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.bank_connection
    ADD CONSTRAINT fk_bank_connection_owner FOREIGN KEY (owner_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.bank_provider_credentials
    ADD CONSTRAINT fk_bank_provider_credentials_owner FOREIGN KEY (owner_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.bank_txn_sync_log
    ADD CONSTRAINT fk_bank_txn_sync_log_owner FOREIGN KEY (owner_user_id) REFERENCES public.users(user_id);

ALTER TABLE ONLY public.bank_account
    ADD CONSTRAINT fk_bank_account_connection FOREIGN KEY (connection_id) REFERENCES public.bank_connection(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.bank_account
    ADD CONSTRAINT fk_bank_account_account FOREIGN KEY (account_id) REFERENCES public.account(id);

ALTER TABLE ONLY public.bank_imported_txn
    ADD CONSTRAINT fk_bank_imported_txn_account FOREIGN KEY (account_id) REFERENCES public.account(id);
