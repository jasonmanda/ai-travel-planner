package com.aitravelplanner.catalog;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/catalog/cities")
public class CityCostComponentController {

    private static final List<String> CATEGORIES = List.of(
            "ACCOMMODATION", "MEALS", "LOCAL_TRANSPORT", "ACTIVITIES", "OTHER");
    private static final List<String> PRICING_BASES = List.of(
            "PER_PERSON_PER_DAY", "PER_PERSON_PER_TRIP", "PER_TRIP");
    private static final List<String> STATUSES = List.of("VERIFIED", "INDICATIVE", "UNKNOWN");

    private final JdbcTemplate jdbc;

    public CityCostComponentController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{cityId}/cost-components")
    public List<Map<String, Object>> list(@PathVariable long cityId) {
        requireCity(cityId);
        return jdbc.queryForList("""
                SELECT category, amount, currency, pricing_basis AS "pricingBasis",
                       data_status AS "dataStatus", source_name AS "sourceName",
                       source_url AS "sourceUrl", verified_at AS "verifiedAt",
                       notes, updated_by AS "updatedBy", updated_at AS "updatedAt"
                  FROM city_cost_components
                 WHERE city_id = ?
                 ORDER BY category
                """, cityId);
    }

    @PutMapping("/{cityId}/cost-components/{category}")
    @Transactional
    public Map<String, Object> upsert(
            @PathVariable long cityId,
            @PathVariable String category,
            @Valid @RequestBody CityCostComponentRequest request,
            Authentication authentication) {

        requireCity(cityId);
        String normalizedCategory = category == null ? "" : category.trim().toUpperCase(Locale.ROOT);
        String basis = request.pricingBasis() == null ? "" : request.pricingBasis().trim().toUpperCase(Locale.ROOT);
        String status = request.dataStatus() == null ? "" : request.dataStatus().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(normalizedCategory)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Catégorie de coût inconnue");
        }
        if (!PRICING_BASES.contains(basis)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Base tarifaire inconnue");
        }
        if (!STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Statut de fiabilité inconnu");
        }

        String sourceName = trimToNull(request.sourceName());
        String sourceUrl = trimToNull(request.sourceUrl());
        String notes = trimToNull(request.notes());
        String currency = request.currency() == null ? null : request.currency().trim().toUpperCase(Locale.ROOT);
        if ("UNKNOWN".equals(status)) {
            if (request.amount() != null || currency != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Un composant UNKNOWN ne doit contenir ni montant ni devise");
            }
        } else {
            if (request.amount() == null || currency == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Un montant et une devise sont obligatoires pour un composant chiffré");
            }
        }
        if ("VERIFIED".equals(status)) {
            if (sourceName == null || sourceUrl == null || notes == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Une source, une URL et des notes sont obligatoires pour une vérification");
            }
            validateSourceUrl(sourceUrl);
        } else if (sourceUrl != null) {
            validateSourceUrl(sourceUrl);
        }

        String actor = authentication == null ? "UNKNOWN" : authentication.getName();
        Map<String, Object> saved = jdbc.queryForMap("""
                INSERT INTO city_cost_components
                    (city_id, category, amount, currency, pricing_basis, data_status,
                     source_name, source_url, verified_at, notes, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CASE WHEN ? = 'VERIFIED' THEN CURRENT_TIMESTAMP ELSE NULL END,
                        ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (city_id, category) DO UPDATE SET
                    amount = EXCLUDED.amount,
                    currency = EXCLUDED.currency,
                    pricing_basis = EXCLUDED.pricing_basis,
                    data_status = EXCLUDED.data_status,
                    source_name = EXCLUDED.source_name,
                    source_url = EXCLUDED.source_url,
                    verified_at = EXCLUDED.verified_at,
                    notes = EXCLUDED.notes,
                    updated_by = EXCLUDED.updated_by,
                    updated_at = CURRENT_TIMESTAMP
                RETURNING id, city_id AS "cityId", category, amount, currency,
                          pricing_basis AS "pricingBasis", data_status AS "dataStatus",
                          source_name AS "sourceName", source_url AS "sourceUrl",
                          verified_at AS "verifiedAt", notes, updated_by AS "updatedBy",
                          updated_at AS "updatedAt"
                """, cityId, normalizedCategory, request.amount(), currency, basis, status,
                sourceName, sourceUrl, status, notes, actor);

        jdbc.update("""
                INSERT INTO city_cost_component_history
                    (city_id, category, amount, currency, pricing_basis, data_status,
                     source_name, source_url, verified_at, notes, changed_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, cityId, normalizedCategory, request.amount(), currency, basis, status,
                sourceName, sourceUrl, saved.get("verifiedAt"), notes, actor);

        return new LinkedHashMap<>(saved);
    }

    private void requireCity(long cityId) {
        if (cityId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identifiant de ville invalide");
        }
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM cities WHERE id = ?)", Boolean.class, cityId);
        if (!Boolean.TRUE.equals(exists)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ville introuvable");
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void validateSourceUrl(String sourceUrl) {
        try {
            URI uri = URI.create(sourceUrl);
            String scheme = uri.getScheme();
            if (!uri.isAbsolute() || uri.getHost() == null || uri.getUserInfo() != null
                    || scheme == null || !("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme))) {
                throw new IllegalArgumentException("URL invalide");
            }
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sourceUrl doit être une URL HTTP ou HTTPS valide");
        }
    }
}
