package com.aitravelplanner.formalities;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TravelFormalitiesControllerTest {

    @Test
    void missingRuleIsUnknownAndNeverAssumedVisaFree() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        Map<String, Object> response = new TravelFormalitiesController(jdbc)
                .getRequirements("CF", "MA");

        assertEquals("NOT_VERIFIED", response.get("dataStatus"));
        assertEquals("UNKNOWN", response.get("visaRequirement"));
        assertEquals("CF", response.get("nationalityCode"));
        assertEquals("MA", response.get("destinationCode"));
        verify(jdbc).queryForList(anyString(), any(Object[].class));
    }

    @Test
    void rejectsNonIsoCountryCodes() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TravelFormalitiesController controller = new TravelFormalitiesController(jdbc);

        assertThrows(ResponseStatusException.class,
                () -> controller.getRequirements("Centrafricaine", "MA"));
    }

    @Test
    void exposesVerifiedSourceAndVisaRequirement() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.ofEntries(
                Map.entry("nationalityCode", "CF"),
                Map.entry("destinationCode", "MA"),
                Map.entry("visaRequirement", "UNKNOWN"),
                Map.entry("dataStatus", "REVIEW_REQUIRED"),
                Map.entry("sourceName", "Official authority"),
                Map.entry("sourceUrl", "https://example.gov"),
                Map.entry("verifiedAt", java.time.OffsetDateTime.parse("2026-01-01T00:00:00Z"))
        )));

        Map<String, Object> response = new TravelFormalitiesController(jdbc)
                .getRequirements("cf", "ma");

        assertEquals("REVIEW_REQUIRED", response.get("dataStatus"));
        assertEquals("Official authority", response.get("sourceName"));
        assertEquals("UNKNOWN", response.get("visaRequirement"));
    }
}
