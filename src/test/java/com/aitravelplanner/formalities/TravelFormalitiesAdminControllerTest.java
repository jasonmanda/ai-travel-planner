package com.aitravelplanner.formalities;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TravelFormalitiesAdminControllerTest {

    @Test
    void verificationRejectsNonHttpsSource() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class)))
                .thenReturn("{}");
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("source_url", "http://untrusted.example", "data_status", "REVIEW_REQUIRED")));

        TravelFormalitiesAdminController controller = new TravelFormalitiesAdminController(jdbc);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> controller.verify(9L,
                        new TravelFormalitiesAdminController.DecisionRequest("Checked source"),
                        new UsernamePasswordAuthenticationToken("admin", "n/a")));

        assertEquals(409, exception.getStatusCode().value());
        verify(jdbc).queryForList(anyString(), any(Object[].class));
    }
    @Test
    void verificationRejectsNonGovernmentAuthorityEvenWhenHttpsIsUsed() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class))).thenReturn("{}");
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of("source_url", "https://iata.org/travel-centre", "data_status", "REVIEW_REQUIRED",
                        "source_authority_level", "IATA_REFERENCE")
        ));
        TravelFormalitiesAdminController controller = new TravelFormalitiesAdminController(jdbc);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> controller.verify(12L,
                        new TravelFormalitiesAdminController.DecisionRequest("Cross-checked"),
                        new UsernamePasswordAuthenticationToken("admin", "n/a")));

        assertEquals(409, exception.getStatusCode().value());
    }

}
