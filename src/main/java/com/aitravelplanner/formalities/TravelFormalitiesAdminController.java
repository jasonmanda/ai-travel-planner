package com.aitravelplanner.formalities;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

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
            String verificationNotes
    ) {}

    public record DecisionRequest(@NotBlank String reason) {}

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
        String nationality = request.nationalityCode().toUpperCase();
        String destination = request.destinationCode().toUpperCase();
        Long id = jdbc.queryForObject("""
                INSERT INTO travel_entry_requirements (
                    nationality_iso_code, destination_iso_code, visa_requirement,
                    maximum_stay_days, passport_validity_months, passport_blank_pages,
                    vaccination_requirements, health_requirements, additional_requirements,
                    source_name, source_url, verified_at, valid_until, data_status,
                    verification_notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL,
                          CASE WHEN CAST(? AS INTEGER) IS NULL THEN NULL ELSE CURRENT_DATE + CAST(? AS INTEGER) END,
                          'REVIEW_REQUIRED', ?)
                RETURNING id
                """, Long.class,
                nationality, destination, request.visaRequirement(),
                request.maximumStayDays(), request.passportValidityMonths(), request.passportBlankPages(),
                request.vaccinationRequirements(), request.healthRequirements(), request.additionalRequirements(),
                request.sourceName(), request.sourceUrl(), request.validityDays(), request.validityDays(),
                request.verificationNotes());
        audit(id, "CREATED", authentication.getName(), "Created for review", null, snapshot(id));
        return find(id);
    }

    @PutMapping("/{id}")
    @Transactional
    public Map<String, Object> update(@PathVariable long id,
                                      @Valid @RequestBody RequirementRequest request,
                                      Authentication authentication) {
        String before = snapshot(id);
        jdbc.update("""
                UPDATE travel_entry_requirements SET
                    nationality_iso_code=?, destination_iso_code=?, visa_requirement=?,
                    maximum_stay_days=?, passport_validity_months=?, passport_blank_pages=?,
                    vaccination_requirements=?, health_requirements=?, additional_requirements=?,
                    source_name=?, source_url=?, verified_at=NULL,
                    valid_until=CASE WHEN CAST(? AS INTEGER) IS NULL THEN NULL ELSE CURRENT_DATE + CAST(? AS INTEGER) END,
                    verification_notes=?, data_status='REVIEW_REQUIRED',
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=?
                """,
                request.nationalityCode().toUpperCase(), request.destinationCode().toUpperCase(),
                request.visaRequirement(), request.maximumStayDays(), request.passportValidityMonths(),
                request.passportBlankPages(), request.vaccinationRequirements(), request.healthRequirements(),
                request.additionalRequirements(), request.sourceName(), request.sourceUrl(),
                request.validityDays(), request.validityDays(), request.verificationNotes(), id);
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
