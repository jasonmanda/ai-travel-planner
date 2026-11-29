package com.aitravelplanner.formalities;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/travel-formalities")
public class TravelFormalitiesController {

    private static final Pattern ISO_ALPHA_2 = Pattern.compile("^[A-Z]{2}$");
    private final JdbcTemplate jdbc;

    public TravelFormalitiesController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public Map<String, Object> getRequirements(
            @RequestParam String nationality,
            @RequestParam String destination) {
        String nationalityCode = normalizeCode(nationality, "nationality");
        String destinationCode = normalizeCode(destination, "destination");

        var rows = jdbc.queryForList("""
                SELECT nationality_iso_code AS "nationalityCode",
                       destination_iso_code AS "destinationCode",
                       visa_requirement AS "visaRequirement",
                       maximum_stay_days AS "maximumStayDays",
                       passport_validity_months AS "passportValidityMonths",
                       passport_blank_pages AS "passportBlankPages",
                       vaccination_requirements AS "vaccinationRequirements",
                       health_requirements AS "healthRequirements",
                       additional_requirements AS "additionalRequirements",
                       source_name AS "sourceName",
                       source_url AS "sourceUrl",
                       verified_at AS "verifiedAt",
                       valid_until AS "validUntil",
                       data_status AS "dataStatus",
                       verification_notes AS "verificationNotes"
                FROM travel_entry_requirements
                WHERE nationality_iso_code = ? AND destination_iso_code = ?
                """, nationalityCode, destinationCode);

        if (rows.isEmpty()) {
            return unavailable(nationalityCode, destinationCode,
                    "Aucune règle officielle vérifiée n'est actuellement disponible pour cette combinaison.");
        }

        Map<String, Object> result = new LinkedHashMap<>(rows.getFirst());
        Object validUntil = result.get("validUntil");
        boolean expired = validUntil instanceof Date date
                && date.toLocalDate().isBefore(LocalDate.now());
        String status = String.valueOf(result.get("dataStatus"));
        if (expired || !"VERIFIED".equals(status)) {
            result.put("dataStatus", expired ? "EXPIRED" : status);
            result.put("advisory", "Ces informations ne doivent pas être considérées comme des formalités à jour. Vérifiez auprès des autorités officielles.");
        } else {
            result.put("advisory", "Informations documentées avec source et date de vérification. Les règles peuvent changer : confirmez-les auprès des autorités avant le départ.");
        }
        return result;
    }

    private String normalizeCode(String value, String field) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!ISO_ALPHA_2.matcher(code).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    field + " doit être un code pays ISO 3166-1 alpha-2 (2 lettres).");
        }
        return code;
    }

    private Map<String, Object> unavailable(String nationality, String destination, String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nationalityCode", nationality);
        result.put("destinationCode", destination);
        result.put("dataStatus", "NOT_VERIFIED");
        result.put("visaRequirement", "UNKNOWN");
        result.put("advisory", message + " Ne déduisez jamais une exemption de visa de l'absence de données.");
        result.put("sourceName", null);
        result.put("sourceUrl", null);
        result.put("verifiedAt", null);
        return result;
    }
}
