package com.aitravelplanner.formalities;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Locale;

@RestController
@RequestMapping("/api/v1/admin/travel-formalities")
public class TravelFormalitiesAdminController {

    private final JdbcTemplate jdbc;

    public TravelFormalitiesAdminController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record RequirementRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") String nationalityCode,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") String destinationCode,
            @NotBlank @Pattern(regexp = "^(VISA_REQUIRED|VISA_ON_ARRIVAL|E_VISA|VISA_FREE|TRANSIT_ONLY|UNKNOWN)$") String visaRequirement,
            @Min(1) @Max(3650) Integer maximumStayDays,
            @Min(0) @Max(24) Integer passportValidityMonths,
            @Min(0) @Max(20) Integer passportBlankPages,
            String vaccinationRequirements,
            String healthRequirements,
            String additionalRequirements,
            @NotBlank String sourceName,
            @NotBlank @Pattern(regexp = "^https://.+") String sourceUrl,
            @Min(1) @Max(3650) Integer validityDays,
            String verificationNotes,
            @Pattern(regexp = "^(OFFICIAL_GOVERNMENT|GOVERNMENT_TRAVEL_ADVICE|IATA_REFERENCE|OTHER)$") String sourceAuthorityLevel
    ) {}

    public record DecisionRequest(@NotBlank String reason) {}

    public record BulkImportRequest(
            @NotBlank @Size(max = 180) String sourceLabel,
            @NotEmpty @Size(max = 500) List<@Valid ImportRule> rules
    ) {}

    public record ImportRule(
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") String nationalityCode,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{2}$") String destinationCode,
            @NotBlank @Pattern(regexp = "^(VISA_REQUIRED|VISA_ON_ARRIVAL|E_VISA|VISA_FREE|TRANSIT_ONLY|UNKNOWN)$") String visaRequirement,
            @Min(1) @Max(3650) Integer maximumStayDays,
            @Min(0) @Max(24) Integer passportValidityMonths,
            @Min(0) @Max(20) Integer passportBlankPages,
            String vaccinationRequirements,
            String healthRequirements,
            String additionalRequirements,
            @NotBlank String sourceName,
            @NotBlank @Pattern(regexp = "^https://.+") String sourceUrl,
            @Min(1) @Max(3650) Integer validityDays,
            String verificationNotes,
            @NotBlank @Pattern(regexp = "^(OFFICIAL_GOVERNMENT|GOVERNMENT_TRAVEL_ADVICE|IATA_REFERENCE|OTHER)$") String sourceAuthorityLevel
    ) {}


    @GetMapping("/coverage")
    public Map<String, Object> coverage() {
        return jdbc.queryForMap("""
                WITH country_count AS (
                    SELECT COUNT(*)::BIGINT AS total FROM countries
                ), pair_count AS (
                    SELECT (total * GREATEST(total - 1, 0))::BIGINT AS total_pairs FROM country_count
                ), rule_counts AS (
                    SELECT
                      COUNT(*) FILTER (WHERE data_status='VERIFIED' AND (valid_until IS NULL OR valid_until >= CURRENT_DATE)) AS verified_current,
                      COUNT(*) FILTER (WHERE data_status='VERIFIED' AND valid_until < CURRENT_DATE) AS expired,
                      COUNT(*) FILTER (WHERE data_status='REVIEW_REQUIRED') AS review_required,
                      COUNT(*) FILTER (WHERE data_status='REJECTED') AS rejected,
                      COUNT(r.id) AS recorded
                    FROM countries n CROSS JOIN countries d
                    LEFT JOIN travel_entry_requirements r
                      ON r.nationality_iso_code=n.iso_code AND r.destination_iso_code=d.iso_code
                    WHERE n.iso_code <> d.iso_code
                )
                SELECT country_count.total AS country_count,
                       pair_count.total_pairs AS total_pairs,
                       rule_counts.verified_current,
                       rule_counts.expired,
                       rule_counts.review_required,
                       rule_counts.rejected,
                       GREATEST(pair_count.total_pairs - rule_counts.recorded, 0) AS missing,
                       CASE WHEN pair_count.total_pairs=0 THEN 0
                            ELSE ROUND(100.0 * rule_counts.verified_current / pair_count.total_pairs, 2)
                       END AS verified_coverage_percent
                FROM country_count CROSS JOIN pair_count CROSS JOIN rule_counts
                """);
    }

    @GetMapping("/coverage/matrix")
    public List<Map<String, Object>> coverageMatrix(
            @RequestParam(required = false) String nationality,
            @RequestParam(required = false) String destination,
            @RequestParam(defaultValue = "200") int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbc.queryForList("""
                SELECT n.iso_code AS nationality_code, n.name AS nationality_name,
                       d.iso_code AS destination_code, d.name AS destination_name,
                       r.id AS requirement_id, r.visa_requirement,
                       r.data_status AS stored_status, r.source_authority_level,
                       r.source_name, r.source_url, r.verified_at, r.valid_until,
                       CASE
                         WHEN r.id IS NULL THEN 'MISSING'
                         WHEN r.data_status='VERIFIED' AND r.valid_until < CURRENT_DATE THEN 'EXPIRED'
                         ELSE r.data_status
                       END AS coverage_status
                FROM countries n CROSS JOIN countries d
                LEFT JOIN travel_entry_requirements r
                  ON r.nationality_iso_code=n.iso_code AND r.destination_iso_code=d.iso_code
                WHERE n.iso_code <> d.iso_code
                  AND (CAST(? AS VARCHAR) IS NULL OR n.iso_code=UPPER(?))
                  AND (CAST(? AS VARCHAR) IS NULL OR d.iso_code=UPPER(?))
                ORDER BY
                  CASE WHEN r.id IS NULL THEN 0
                       WHEN r.data_status='REVIEW_REQUIRED' THEN 1
                       WHEN r.data_status='VERIFIED' AND r.valid_until < CURRENT_DATE THEN 2
                       WHEN r.data_status='REJECTED' THEN 3 ELSE 4 END,
                  n.name, d.name
                LIMIT ?
                """, nationality, nationality, destination, destination, safeLimit);
    }

    @PostMapping("/bulk-import")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> bulkImport(@Valid @RequestBody BulkImportRequest request,
                                          Authentication authentication) {
        Long batchId = jdbc.queryForObject("""
                INSERT INTO travel_formalities_import_batches
                    (source_label, imported_by, total_rows, inserted_rows, duplicate_rows)
                VALUES (?, ?, ?, 0, 0)
                RETURNING id
                """, Long.class, request.sourceLabel(), authentication.getName(), request.rules().size());
        int inserted = 0;
        List<Map<String, Object>> duplicates = new ArrayList<>();
        for (ImportRule rule : request.rules()) {
            String authority = rule.sourceAuthorityLevel().toUpperCase(Locale.ROOT);
            validateCountryPair(rule.nationalityCode(), rule.destinationCode());
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    INSERT INTO travel_entry_requirements (
                        nationality_iso_code, destination_iso_code, visa_requirement,
                        maximum_stay_days, passport_validity_months, passport_blank_pages,
                        vaccination_requirements, health_requirements, additional_requirements,
                        source_name, source_url, verified_at, valid_until, data_status,
                        verification_notes, source_authority_level, import_batch_id
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL,
                        CASE WHEN CAST(? AS INTEGER) IS NULL THEN NULL ELSE CURRENT_DATE + CAST(? AS INTEGER) END,
                        'REVIEW_REQUIRED', ?, ?, ?)
                    ON CONFLICT (nationality_iso_code, destination_iso_code) DO NOTHING
                    RETURNING id
                    """, rule.nationalityCode().toUpperCase(Locale.ROOT),
                    rule.destinationCode().toUpperCase(Locale.ROOT), rule.visaRequirement(),
                    rule.maximumStayDays(), rule.passportValidityMonths(), rule.passportBlankPages(),
                    rule.vaccinationRequirements(), rule.healthRequirements(), rule.additionalRequirements(),
                    rule.sourceName(), rule.sourceUrl(), rule.validityDays(), rule.validityDays(),
                    rule.verificationNotes(), authority, batchId);
            if (rows.isEmpty()) {
                duplicates.add(Map.of("nationalityCode", rule.nationalityCode().toUpperCase(Locale.ROOT),
                        "destinationCode", rule.destinationCode().toUpperCase(Locale.ROOT)));
                continue;
            }
            inserted++;
            Long id = ((Number) rows.getFirst().get("id")).longValue();
            audit(id, "IMPORTED", authentication.getName(), "Bulk import batch #" + batchId, null, snapshot(id));
        }
        jdbc.update("""
                UPDATE travel_formalities_import_batches
                SET inserted_rows=?, duplicate_rows=? WHERE id=?
                """, inserted, duplicates.size(), batchId);
        return Map.of("batchId", batchId, "totalRows", request.rules().size(),
                "insertedRows", inserted, "duplicateRows", duplicates.size(),
                "duplicates", duplicates, "status", "IMPORTED_AS_REVIEW_REQUIRED");
    }

    @GetMapping("/imports")
    public List<Map<String, Object>> importHistory() {
        return jdbc.queryForList("""
                SELECT id, source_label, imported_by, total_rows, inserted_rows,
                       duplicate_rows, created_at
                FROM travel_formalities_import_batches
                ORDER BY created_at DESC, id DESC
                LIMIT 50
                """);
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestParam(required = false) String nationality,
            @RequestParam(required = false) String destination,
            @RequestParam(required = false) String status) {
        return jdbc.queryForList("""
                SELECT * FROM travel_entry_requirements
                WHERE (CAST(? AS VARCHAR) IS NULL OR nationality_iso_code = UPPER(?))
                  AND (CAST(? AS VARCHAR) IS NULL OR destination_iso_code = UPPER(?))
                  AND (CAST(? AS VARCHAR) IS NULL OR data_status = UPPER(?))
                ORDER BY updated_at DESC
                """, nationality, nationality, destination, destination, status, status);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> create(@Valid @RequestBody RequirementRequest request,
                                      Authentication authentication) {
        validateCountryPair(request.nationalityCode(), request.destinationCode());
        String nationality = request.nationalityCode().toUpperCase();
        String destination = request.destinationCode().toUpperCase();
        Long id = jdbc.queryForObject("""
                INSERT INTO travel_entry_requirements (
                    nationality_iso_code, destination_iso_code, visa_requirement,
                    maximum_stay_days, passport_validity_months, passport_blank_pages,
                    vaccination_requirements, health_requirements, additional_requirements,
                    source_name, source_url, verified_at, valid_until, data_status,
                    verification_notes, source_authority_level
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL,
                          CASE WHEN CAST(? AS INTEGER) IS NULL THEN NULL ELSE CURRENT_DATE + CAST(? AS INTEGER) END,
                          'REVIEW_REQUIRED', ?, ?)
                RETURNING id
                """, Long.class,
                nationality, destination, request.visaRequirement(),
                request.maximumStayDays(), request.passportValidityMonths(), request.passportBlankPages(),
                request.vaccinationRequirements(), request.healthRequirements(), request.additionalRequirements(),
                request.sourceName(), request.sourceUrl(), request.validityDays(), request.validityDays(),
                request.verificationNotes(), request.sourceAuthorityLevel() == null ? "OTHER" : request.sourceAuthorityLevel());
        audit(id, "CREATED", authentication.getName(), "Created for review", null, snapshot(id));
        return find(id);
    }

    @PutMapping("/{id}")
    @Transactional
    public Map<String, Object> update(@PathVariable long id,
                                      @Valid @RequestBody RequirementRequest request,
                                      Authentication authentication) {
        validateCountryPair(request.nationalityCode(), request.destinationCode());
        String before = snapshot(id);
        jdbc.update("""
                UPDATE travel_entry_requirements SET
                    nationality_iso_code=?, destination_iso_code=?, visa_requirement=?,
                    maximum_stay_days=?, passport_validity_months=?, passport_blank_pages=?,
                    vaccination_requirements=?, health_requirements=?, additional_requirements=?,
                    source_name=?, source_url=?, verified_at=NULL,
                    valid_until=CASE WHEN CAST(? AS INTEGER) IS NULL THEN NULL ELSE CURRENT_DATE + CAST(? AS INTEGER) END,
                    verification_notes=?, source_authority_level=?, data_status='REVIEW_REQUIRED',
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """,
                request.nationalityCode().toUpperCase(), request.destinationCode().toUpperCase(),
                request.visaRequirement(), request.maximumStayDays(), request.passportValidityMonths(),
                request.passportBlankPages(), request.vaccinationRequirements(), request.healthRequirements(),
                request.additionalRequirements(), request.sourceName(), request.sourceUrl(),
                request.validityDays(), request.validityDays(), request.verificationNotes(), request.sourceAuthorityLevel() == null ? "OTHER" : request.sourceAuthorityLevel(), id);
        String after = snapshot(id);
        audit(id, "UPDATED", authentication.getName(), "Updated; returned to review", before, after);
        return find(id);
    }

    @PostMapping("/{id}/verify")
    @Transactional
    public Map<String, Object> verify(@PathVariable long id,
                                      @Valid @RequestBody DecisionRequest request,
                                      Authentication authentication) {
        String before = snapshot(id);
        Map<String, Object> current = find(id);
        Object sourceUrl = current.get("source_url");
        if (!"REVIEW_REQUIRED".equals(current.get("data_status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only rules awaiting review can be verified.");
        }
        if (sourceUrl == null || !sourceUrl.toString().startsWith("https://")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A secure HTTPS source URL is required before verification.");
        }
        if (!"OFFICIAL_GOVERNMENT".equals(current.get("source_authority_level"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only an official destination-government source can be promoted to VERIFIED.");
        }
        jdbc.update("""
                UPDATE travel_entry_requirements
                SET data_status='VERIFIED', verified_at=CURRENT_TIMESTAMP,
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """, id);
        audit(id, "VERIFIED", authentication.getName(), request.reason(), before, snapshot(id));
        return find(id);
    }

    @PostMapping("/{id}/reject")
    @Transactional
    public Map<String, Object> reject(@PathVariable long id,
                                      @Valid @RequestBody DecisionRequest request,
                                      Authentication authentication) {
        String before = snapshot(id);
        jdbc.update("""
                UPDATE travel_entry_requirements
                SET data_status='REJECTED', updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """, id);
        audit(id, "REJECTED", authentication.getName(), request.reason(), before, snapshot(id));
        return find(id);
    }

    @GetMapping("/{id}/history")
    public List<Map<String, Object>> history(@PathVariable long id) {
        find(id);
        return jdbc.queryForList("""
                SELECT id, requirement_id, action, actor, reason,
                       before_snapshot, after_snapshot, created_at
                FROM travel_entry_requirement_audit
                WHERE requirement_id=?
                ORDER BY created_at DESC, id DESC
                """, id);
    }


    private void validateCountryPair(String nationality, String destination) {
        String n = nationality.toUpperCase(Locale.ROOT);
        String d = destination.toUpperCase(Locale.ROOT);
        if (n.equals(d)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Nationality and destination must be different countries.");
        }
        Integer found = jdbc.queryForObject("""
                SELECT COUNT(*) FROM countries WHERE iso_code IN (?, ?)
                """, Integer.class, n, d);
        if (found == null || found != 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Both nationality and destination must exist in the country catalog.");
        }
    }

    private Map<String, Object> find(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM travel_entry_requirements WHERE id=?", id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Travel requirement not found.");
        }
        return rows.getFirst();
    }

    private String snapshot(long id) {
        String value = jdbc.queryForObject(
                "SELECT to_jsonb(t)::text FROM travel_entry_requirements t WHERE id=?",
                String.class, id);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Travel requirement not found.");
        }
        return value;
    }

    private void audit(long id, String action, String actor, String reason,
                       String before, String after) {
        jdbc.update("""
                INSERT INTO travel_entry_requirement_audit
                    (requirement_id, action, actor, reason, before_snapshot, after_snapshot)
                VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb)
                """, id, action, actor, reason, before, after);
    }
}
