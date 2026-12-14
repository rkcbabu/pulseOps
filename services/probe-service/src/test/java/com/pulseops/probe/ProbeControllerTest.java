package com.pulseops.probe;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProbeController.class)
@TestPropertySource(properties = {
        "pulseops.default-target=https://example.com/health",
        "pulseops.timeout-ms=2500"
})
class ProbeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProbeExecutionService executionService;

    @MockitoBean
    private ProbeRunRepository repo;

    @Test
    void checkDefaultDelegatesToExecutionService() throws Exception {
        ProbeResult expected = new ProbeResult("https://example.com/health", true, 200, 42L, null, Instant.parse("2026-01-01T00:00:00Z"));
        when(executionService.execute("https://example.com/health", 2500)).thenReturn(expected);

        mockMvc.perform(get("/api/probes/check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://example.com/health"))
                .andExpect(jsonPath("$.healthy").value(true))
                .andExpect(jsonPath("$.statusCode").value(200));

        verify(executionService).execute("https://example.com/health", 2500);
    }

    @Test
    void runCustomRejectsBlankUrl() throws Exception {
        mockMvc.perform(post("/api/probes/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"   \",\"timeoutMs\":1000}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void runCustomTrimsUrlAndAppliesCustomTimeout() throws Exception {
        ProbeResult expected = new ProbeResult("https://status.example.com", true, 200, 15L, null, Instant.parse("2026-01-01T00:00:00Z"));
        when(executionService.execute("https://status.example.com", 1500)).thenReturn(expected);

        mockMvc.perform(post("/api/probes/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"  https://status.example.com  \",\"timeoutMs\":1500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("https://status.example.com"))
                .andExpect(jsonPath("$.healthy").value(true));
    }

    @Test
    void historyReturnsLatestRuns() throws Exception {
        ProbeRunEntity entity = new ProbeRunEntity("https://example.com/health", true, 200, 30L, null, null, Instant.parse("2026-01-01T00:00:00Z"));
        when(repo.findTop20ByOrderByCheckedAtDesc()).thenReturn(List.of(entity));

        mockMvc.perform(get("/api/probes/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].url").value("https://example.com/health"))
                .andExpect(jsonPath("$[0].healthy").value(true));
    }
}
