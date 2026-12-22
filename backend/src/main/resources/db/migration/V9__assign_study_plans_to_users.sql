ALTER TABLE study_plans
    ADD COLUMN owner_user_id UUID;

ALTER TABLE study_plans
    ADD CONSTRAINT fk_study_plans_owner_user
        FOREIGN KEY (owner_user_id) REFERENCES app_users (id) ON DELETE RESTRICT;

DO $$
DECLARE
    v_legacy_count BIGINT;
    v_raw_owner TEXT := NULLIF(TRIM('${legacy-owner-user-id}'), '');
    v_owner_id UUID;
BEGIN
    SELECT COUNT(*) INTO v_legacy_count FROM study_plans WHERE owner_user_id IS NULL;

    IF v_legacy_count > 0 THEN
        IF v_raw_owner IS NULL THEN
            RAISE EXCEPTION 'Existem % planos legados sem proprietário. Configure LEGACY_PLAN_OWNER_USER_ID com o UUID de um usuário existente em app_users.', v_legacy_count;
        END IF;

        v_owner_id := v_raw_owner::UUID;

        IF NOT EXISTS (SELECT 1 FROM app_users WHERE id = v_owner_id) THEN
            RAISE EXCEPTION 'LEGACY_PLAN_OWNER_USER_ID (%) não corresponde a um usuário existente em app_users.', v_owner_id;
        END IF;

        UPDATE study_plans
        SET owner_user_id = v_owner_id
        WHERE owner_user_id IS NULL;
    END IF;
END $$;

ALTER TABLE study_plans
    ALTER COLUMN owner_user_id SET NOT NULL;

CREATE INDEX idx_study_plans_owner_created
    ON study_plans (owner_user_id, created_at DESC);

CREATE INDEX idx_study_plans_owner_status_created
    ON study_plans (owner_user_id, status, created_at DESC);
