-- Initial official-source entry: Senegalese ordinary passport holders travelling to Tanzania.
-- The Tanzanian Immigration Services portal lists Senegal under the referral-visa category.
-- Keep the row in REVIEW_REQUIRED until an administrator checks the source and confirms the current rule.
WITH inserted AS (
    INSERT INTO travel_entry_requirements (
        nationality_iso_code, destination_iso_code, visa_requirement,
        maximum_stay_days, passport_validity_months, passport_blank_pages,
        vaccination_requirements, health_requirements, additional_requirements,
        source_name, source_url, verified_at, valid_until, data_status,
        verification_notes, source_authority_level
    )
    VALUES (
        'SN', 'TZ', 'VISA_REQUIRED',
        90, 6, 1,
        NULL, NULL,
        'Senegalese nationals are listed in the referral-visa category. Apply through the official Tanzania Immigration Services portal and wait for approval before travelling.',
        'Tanzania Immigration Services – Visa Guidelines',
        'https://visa.immigration.go.tz/guidelines',
        NULL, CURRENT_DATE + 30, 'REVIEW_REQUIRED',
        'Initial data entry from the official Tanzania Immigration Services visa guidelines. The page lists Senegal among referral-visa nationalities and advises applying online in advance. Administrator must re-open the source and confirm the current requirements before verification.',
        'OFFICIAL_GOVERNMENT'
    )
    ON CONFLICT (nationality_iso_code, destination_iso_code) DO NOTHING
    RETURNING id
)
INSERT INTO travel_entry_requirement_audit (
    requirement_id, action, actor, reason, before_snapshot, after_snapshot
)
SELECT inserted.id, 'IMPORTED', 'SYSTEM_MIGRATION',
       'Initial official-source entry; deliberately queued for human verification.',
       NULL, to_jsonb(t)
FROM inserted
JOIN travel_entry_requirements t ON t.id = inserted.id;
