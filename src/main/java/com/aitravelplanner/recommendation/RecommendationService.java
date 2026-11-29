package com.aitravelplanner.recommendation;

import com.aitravelplanner.common.TripNotFoundException;
import com.aitravelplanner.destination.City;
import com.aitravelplanner.destination.CityRepository;
import com.aitravelplanner.trip.TripRequest;
import com.aitravelplanner.trip.TripRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class RecommendationService {
    private static final int NEUTRAL_SCORE = 70;
    private static final int INTEREST_WEIGHT = 45;
    private static final int BUDGET_WEIGHT = 40;
    private static final int STYLE_WEIGHT = 10;
    private static final int PREFERENCE_WEIGHT = 5;

    private final TripRequestRepository trips;
    private final CityRepository cities;
    private final RecommendationRepository recommendations;
    private final JdbcTemplate jdbc;

    public RecommendationService(TripRequestRepository trips, CityRepository cities,
                                 RecommendationRepository recommendations, JdbcTemplate jdbc) {
        this.trips = trips;
        this.cities = cities;
        this.recommendations = recommendations;
        this.jdbc = jdbc;
    }

    @Transactional
    public List<Map<String, Object>> generate(UUID tripId) {
        TripRequest trip = trips.findById(tripId)
                .orElseThrow(() -> new TripNotFoundException(tripId.toString()));

        List<String> interests = split(trip.getInterests());
        int travellers = trip.getAdults() + trip.getChildren();

        recommendations.deleteByTripId(tripId);
        recommendations.flush();

        Map<String, Map<String, Object>> formalitiesByDestination = loadFormalities(trip.getNationality());
        List<Map<String, Object>> results = new ArrayList<>();
        for (City city : cities.findAllByOrderByNameAsc()) {
            if (!matchesDestinationScope(trip, city)) {
                continue;
            }

            List<String> tags = split(city.getTags());
            List<String> matchedInterests = interests.stream()
                    .filter(interest -> containsIgnoreCase(tags, interest))
                    .toList();

            int interestScore = interests.isEmpty()
                    ? NEUTRAL_SCORE
                    : percentage(matchedInterests.size(), interests.size());

            boolean hasEstimate = city.getEstimatedDailyBudget() != null
                    && city.getEstimatedDailyBudgetCurrency() != null;
            BigDecimal estimatedTripBudget = hasEstimate
                    ? city.getEstimatedDailyBudget()
                        .multiply(BigDecimal.valueOf(trip.getDurationDays()))
                        .multiply(BigDecimal.valueOf(travellers))
                        .setScale(0, RoundingMode.HALF_UP)
                    : null;

            boolean verifiedEstimate = "VERIFIED".equals(city.getEstimatedDailyBudgetStatus());
            boolean comparableCurrency = verifiedEstimate && hasEstimate
                    && city.getEstimatedDailyBudgetCurrency().equalsIgnoreCase(trip.getCurrency());

            int budgetScore = comparableCurrency
                    ? calculateBudgetScore(trip.getBudget(), estimatedTripBudget)
                    : NEUTRAL_SCORE;

            int styleScore = calculateStyleScore(trip.getTravelStyle(), tags);
            int preferenceScore = calculatePreferenceScore(trip.getPreferredDestination(), city);
            int totalScore = weightedScore(interestScore, budgetScore, styleScore, preferenceScore);

            String budgetStatus;
            if (!hasEstimate) {
                budgetStatus = "ESTIMATE_NOT_AVAILABLE";
            } else if (!verifiedEstimate) {
                budgetStatus = "INDICATIVE_NOT_USED_IN_SCORE";
            } else if (!comparableCurrency) {
                budgetStatus = "CURRENCY_NOT_COMPARABLE";
            } else {
                budgetStatus = estimatedTripBudget.compareTo(trip.getBudget()) <= 0
                        ? "WITHIN_BUDGET" : "OVER_BUDGET_ESTIMATE";
            }

            String explanation = buildExplanation(matchedInterests, interests, budgetStatus,
                    trip.getTravelStyle(), trip.getPreferredDestination());

            Recommendation saved = recommendations.save(new Recommendation(
                    trip, city, totalScore, estimatedTripBudget, budgetStatus,
                    city.getEstimatedDailyBudgetStatus(),
                    city.getEstimatedDailyBudgetCurrency(),
                    city.getEstimatedDailyBudgetSourceName(),
                    city.getEstimatedDailyBudgetSourceUrl(),
                    city.getEstimatedDailyBudgetVerifiedAt(),
                    city.getEstimatedDailyBudgetNotes(),
                    explanation));

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", saved.getId());
            item.put("destinationId", city.getId());
            item.put("city", city.getName());
            item.put("country", city.getCountry().getName());
            item.put("countryCode", city.getCountry().getIsoCode());
            item.put("continent", city.getCountry().getContinent());
            item.put("score", totalScore);
            item.put("scoreBreakdown", Map.of(
                    "interests", interestScore,
                    "budget", budgetScore,
                    "travelStyle", styleScore,
                    "preferredDestination", preferenceScore));
            item.put("estimatedTripBudget", estimatedTripBudget);
            item.put("currency", saved.getBudgetCurrency());
            item.put("budgetEstimateStatus", saved.getBudgetEstimateStatus());
            item.put("budgetSourceName", saved.getBudgetSourceName());
            item.put("budgetSourceUrl", saved.getBudgetSourceUrl());
            item.put("budgetVerifiedAt", saved.getBudgetVerifiedAt());
            item.put("budgetEstimateNotes", saved.getBudgetEstimateNotes());
            item.put("requestedBudget", trip.getBudget());
            item.put("requestedBudgetCurrency", trip.getCurrency());
            item.put("budgetStatus", budgetStatus);
            item.put("matchedInterests", matchedInterests);
            item.put("explanation", explanation);
            item.put("travelFormalities", formalitiesByDestination.getOrDefault(city.getCountry().getIsoCode(), unavailableFormalities(trip.getNationality(), city.getCountry().getIsoCode())));
            item.put("estimateBasis", hasEstimate
                    ? "Budget journalier catalogue × durée × nombre de voyageurs"
                    : null);
            item.put("estimateLimitations", saved.getBudgetEstimateNotes() != null
                    ? saved.getBudgetEstimateNotes()
                    : "Le périmètre des dépenses incluses n'est pas documenté; vols, hébergement, repas, activités et formalités doivent être vérifiés séparément.");
            List<String> notEvaluated = new ArrayList<>(List.of(
                    "nationality_and_entry_formalities",
                    "travel_period_and_seasonality",
                    "departure_transport_cost"));
            if (isSpecificDestinationScope(trip.getDestinationScope())
                    && (trip.getPreferredDestination() == null || trip.getPreferredDestination().isBlank())) {
                notEvaluated.add("destination_scope");
            }
            item.put("notEvaluatedCriteria", notEvaluated);
            item.put("latitude", city.getLatitude());
            item.put("longitude", city.getLongitude());
            item.put("generatedAt", saved.getGeneratedAt());
            results.add(item);
        }

        results.sort(Comparator.comparingInt((Map<String, Object> item) -> (Integer) item.get("score")).reversed());
        return results.stream().limit(10).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(UUID tripId) {
        TripRequest trip = trips.findById(tripId)
                .orElseThrow(() -> new TripNotFoundException(tripId.toString()));
        Map<String, Map<String, Object>> formalitiesByDestination = loadFormalities(trip.getNationality());
        return recommendations.findByTripIdOrderByScoreDesc(tripId).stream().map(r -> {
            City city = r.getCity();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("destinationId", city.getId());
            item.put("city", city.getName());
            item.put("country", city.getCountry().getName());
            item.put("countryCode", city.getCountry().getIsoCode());
            item.put("continent", city.getCountry().getContinent());
            item.put("score", r.getScore());
            item.put("estimatedTripBudget", r.getEstimatedTripBudget());
            item.put("currency", r.getBudgetCurrency());
            item.put("budgetEstimateStatus", r.getBudgetEstimateStatus());
            item.put("budgetSourceName", r.getBudgetSourceName());
            item.put("budgetSourceUrl", r.getBudgetSourceUrl());
            item.put("budgetVerifiedAt", r.getBudgetVerifiedAt());
            item.put("budgetEstimateNotes", r.getBudgetEstimateNotes());
            item.put("budgetStatus", r.getBudgetStatus());
            item.put("explanation", r.getExplanation());
            item.put("generatedAt", r.getGeneratedAt());
            item.put("travelFormalities", formalitiesByDestination.getOrDefault(city.getCountry().getIsoCode(), unavailableFormalities(trip.getNationality(), city.getCountry().getIsoCode())));
            return item;
        }).toList();
    }


    /**
     * Loads all entry rules for the passport nationality in one query, avoiding
     * one database round-trip per destination. Only current VERIFIED records
     * are presented as verified; expired and unreviewed records remain warnings.
     */
    private Map<String, Map<String, Object>> loadFormalities(String nationality) {
        String nationalityCode = resolveNationalityCode(nationality);
        if (nationalityCode == null) return Map.of();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT destination_iso_code AS "destinationCode",
                       visa_requirement AS "visaRequirement",
                       maximum_stay_days AS "maximumStayDays",
                       passport_validity_months AS "passportValidityMonths",
                       passport_blank_pages AS "passportBlankPages",
                       vaccination_requirements AS "vaccinationRequirements",
                       health_requirements AS "healthRequirements",
                       additional_requirements AS "additionalRequirements",
                       source_name AS "sourceName", source_url AS "sourceUrl",
                       verified_at AS "verifiedAt", valid_until AS "validUntil",
                       data_status AS "dataStatus"
                FROM travel_entry_requirements
                WHERE nationality_iso_code = ?
                """, nationalityCode);
        Map<String, Map<String, Object>> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            String destination = String.valueOf(row.get("destinationCode"));
            result.put(destination, normalizeFormalities(nationalityCode, destination, row));
        }
        return result;
    }

    private Map<String, Object> formalitiesFor(String nationality, String destinationCode) {
        String nationalityCode = resolveNationalityCode(nationality);
        if (nationalityCode == null) return unavailableFormalities(nationality, destinationCode);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT destination_iso_code AS "destinationCode",
                       visa_requirement AS "visaRequirement",
                       maximum_stay_days AS "maximumStayDays",
                       passport_validity_months AS "passportValidityMonths",
                       passport_blank_pages AS "passportBlankPages",
                       vaccination_requirements AS "vaccinationRequirements",
                       health_requirements AS "healthRequirements",
                       additional_requirements AS "additionalRequirements",
                       source_name AS "sourceName", source_url AS "sourceUrl",
                       verified_at AS "verifiedAt", valid_until AS "validUntil",
                       data_status AS "dataStatus"
                FROM travel_entry_requirements
                WHERE nationality_iso_code = ? AND destination_iso_code = ?
                """, nationalityCode, destinationCode);
        return rows.isEmpty()
                ? unavailableFormalities(nationalityCode, destinationCode)
                : normalizeFormalities(nationalityCode, destinationCode, rows.getFirst());
    }

    private String resolveNationalityCode(String nationality) {
        if (nationality == null || nationality.isBlank()) return null;
        String value = nationality.trim().toUpperCase(Locale.ROOT);
        if (value.matches("[A-Z]{2}")) return value;
        List<String> codes = jdbc.query("""
                SELECT iso_code FROM countries
                WHERE LOWER(name) = LOWER(?) LIMIT 1
                """, (rs, rowNum) -> rs.getString(1), nationality.trim());
        return codes.isEmpty() ? null : codes.getFirst();
    }

    private Map<String, Object> normalizeFormalities(String nationalityCode, String destinationCode,
                                                      Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        result.put("nationalityCode", nationalityCode);
        result.put("destinationCode", destinationCode);
        Object validUntil = result.get("validUntil");
        boolean expired = validUntil instanceof java.sql.Date date
                && date.toLocalDate().isBefore(java.time.LocalDate.now());
        String status = String.valueOf(result.get("dataStatus"));
        if (expired) status = "EXPIRED";
        result.put("dataStatus", status);
        boolean verified = "VERIFIED".equals(status);
        result.put("informationStatus", verified ? "VERIFIED" : expired ? "EXPIRED" : "NOT_VERIFIED");
        result.put("advisory", verified
                ? "Règle vérifiée dans le référentiel. Confirmez toujours les exigences auprès des autorités avant le départ."
                : "Formalités non confirmées ou expirées. Vérifiez auprès des autorités officielles avant toute réservation.");
        return result;
    }

    private Map<String, Object> unavailableFormalities(String nationality, String destinationCode) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nationalityCode", nationality);
        result.put("destinationCode", destinationCode);
        result.put("visaRequirement", "UNKNOWN");
        result.put("dataStatus", "NOT_VERIFIED");
        result.put("informationStatus", "NOT_VERIFIED");
        result.put("advisory", "Aucune règle vérifiée disponible. L'absence de données ne signifie jamais une exemption de visa.");
        result.put("sourceName", null);
        result.put("sourceUrl", null);
        result.put("verifiedAt", null);
        result.put("validUntil", null);
        return result;
    }

    private boolean matchesDestinationScope(TripRequest trip, City city) {
        String scope = normalize(trip.getDestinationScope());
        if (scope.contains("afrique uniquement")) {
            return "AFRICA".equalsIgnoreCase(city.getCountry().getContinent());
        }
        // "Afrique et monde" intentionally keeps every catalogued destination.
        // A specific destination is a preference, not a geographic continent filter.
        return true;
    }

    private boolean isSpecificDestinationScope(String scope) {
        return normalize(scope).contains("idee precise");
    }

    private int calculateBudgetScore(BigDecimal requested, BigDecimal estimate) {
        if (estimate.signum() <= 0) return 0;
        if (estimate.compareTo(requested) <= 0) return 100;
        return requested.multiply(BigDecimal.valueOf(100))
                .divide(estimate, 0, RoundingMode.HALF_UP)
                .intValue();
    }

    private int calculateStyleScore(String style, List<String> tags) {
        if (style == null || style.isBlank()) return NEUTRAL_SCORE;
        List<String> expectedTags = styleTags(style);
        if (expectedTags.isEmpty()) return NEUTRAL_SCORE;
        long matches = expectedTags.stream().filter(tag -> containsIgnoreCase(tags, tag)).count();
        return percentage((int) matches, expectedTags.size());
    }

    private List<String> styleTags(String style) {
        String normalized = normalize(style);
        if (normalized.contains("famille")) return List.of("famille", "plage", "nature", "culture", "detente");
        if (normalized.contains("aventure")) return List.of("aventure", "nature", "randonnee", "sport");
        if (normalized.contains("culture") || normalized.contains("decouverte"))
            return List.of("culture", "histoire", "gastronomie");
        if (normalized.contains("romantique") || normalized.contains("couple"))
            return List.of("plage", "detente", "gastronomie");
        if (normalized.contains("detente") || normalized.contains("repos"))
            return List.of("plage", "detente", "bien-etre");
        if (normalized.contains("gastronomie")) return List.of("gastronomie", "culture");
        return List.of();
    }

    private int calculatePreferenceScore(String preferred, City city) {
        if (preferred == null || preferred.isBlank()) return NEUTRAL_SCORE;
        String query = normalize(preferred);
        return normalize(city.getName()).contains(query)
                || normalize(city.getCountry().getName()).contains(query) ? 100 : 0;
    }

    private int weightedScore(int interests, int budget, int style, int preference) {
        return (int) Math.round((interests * INTEREST_WEIGHT
                + budget * BUDGET_WEIGHT
                + style * STYLE_WEIGHT
                + preference * PREFERENCE_WEIGHT) / 100.0);
    }

    private String buildExplanation(List<String> matched, List<String> requested, String budgetStatus,
                                    String style, String preferred) {
        List<String> reasons = new ArrayList<>();
        if (requested.isEmpty()) reasons.add("aucun intérêt particulier n'a été renseigné");
        else if (matched.isEmpty()) reasons.add("aucun intérêt renseigné ne correspond aux tags de cette destination");
        else reasons.add("intérêts correspondants : " + String.join(", ", matched));

        switch (budgetStatus) {
            case "ESTIMATE_NOT_AVAILABLE" ->
                    reasons.add("aucune estimation de budget journalier disponible; critère neutre dans le score");
            case "INDICATIVE_NOT_USED_IN_SCORE" ->
                    reasons.add("budget indicatif affiché à titre informatif et exclu du score faute de vérification");
            case "CURRENCY_NOT_COMPARABLE" ->
                    reasons.add("budget vérifié mais non comparé : les devises sont différentes");
            case "WITHIN_BUDGET" -> reasons.add("estimation vérifiée dans le budget demandé");
            case "OVER_BUDGET_ESTIMATE" -> reasons.add("estimation vérifiée supérieure au budget demandé");
            default -> reasons.add("budget non évalué");
        }

        if (style != null && !style.isBlank())
            reasons.add("style de voyage pris en compte à partir des tags du catalogue");
        if (preferred != null && !preferred.isBlank()) reasons.add("destination préférée prise en compte");
        reasons.add("nationalité, saison et transport au départ non évalués faute de données vérifiées");
        return String.join(". ", reasons) + ".";
    }

    private int percentage(int numerator, int denominator) {
        if (denominator <= 0) return NEUTRAL_SCORE;
        return (int) Math.round(numerator * 100.0 / denominator);
    }

    private boolean containsIgnoreCase(List<String> values, String expected) {
        String normalized = normalize(expected);
        return values.stream().map(this::normalize).anyMatch(normalized::equals);
    }

    private String normalize(String value) {
        return java.text.Normalizer.normalize(value == null ? "" : value, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private List<String> split(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .collect(Collectors.toList());
    }
}
