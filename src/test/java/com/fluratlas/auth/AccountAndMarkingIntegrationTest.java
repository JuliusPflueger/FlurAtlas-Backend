package com.fluratlas.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fluratlas.geodata.GeoDataUseCase;
import com.fluratlas.geodata.LandFeature;
import com.fluratlas.geodata.LandFeature.FeatureType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.event.EventListener;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.jwt.secret=isolated-integration-test-signing-key-only")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FLURATLAS_POSTGRES_TEST", matches = "true")
class AccountAndMarkingIntegrationTest {
    @Autowired MockMvc api;
    @Autowired ObjectMapper json;
    @Autowired TestEmailTokens tokens;
    @MockitoBean GeoDataUseCase geodata;

    @Test
    void accountsCanMarkSameFeatureIndependentlyAndCannotUseOthersResources() throws Exception {
        var owner = registerAndLogin();
        var other = registerAndLogin();
        String key = "08113000006967000000";
        var type = FeatureType.CADASTRAL_PARCEL;
        when(geodata.feature(type, key, null)).thenReturn(new LandFeature(
                json.readTree("""
                        {"type":"Polygon","coordinates":[[[9.18,48.86],[9.181,48.86],[9.181,48.861],[9.18,48.86]]]}
                        """),
                new LandFeature.Properties(type, "lgl-bw-alkis", key, null, "6967", "6967", "0",
                        "Kornwestheim", "Kornwestheim", new BigDecimal("137"), false, null, null, null, Instant.now())));
        var create = json.writeValueAsString(Map.of("featureType", type, "sourceFeatureId", key, "status", "OWNED", "note", "Private"));
        api.perform(get("/api/markings")).andExpect(status().isUnauthorized());
        var first = api.perform(post("/api/markings").header("Authorization", owner.access())
                        .contentType("application/json").content(create))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.feature.properties.areaSquareMeters").value(137))
                .andReturn();
        long id = json.readTree(first.getResponse().getContentAsString()).path("id").asLong();
        api.perform(post("/api/markings").header("Authorization", owner.access()).contentType("application/json").content(create))
                .andExpect(status().isConflict());
        api.perform(get("/api/markings").header("Authorization", other.access()))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        api.perform(post("/api/markings").header("Authorization", other.access()).contentType("application/json")
                        .content(create.replace("Private", "Other")))
                .andExpect(status().isCreated());
        var update = """
                {"status":"LEASED","note":"Updated","version":0}
                """;
        api.perform(patch("/api/markings/" + id).header("Authorization", other.access()).contentType("application/json").content(update))
                .andExpect(status().isNotFound());
        api.perform(delete("/api/markings/" + id).header("Authorization", other.access()).param("version", "0"))
                .andExpect(status().isNotFound());
        api.perform(patch("/api/markings/" + id).header("Authorization", owner.access()).contentType("application/json").content(update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        api.perform(get("/api/statistics").header("Authorization", owner.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].managedAreaSquareMeters").value(137))
                .andExpect(jsonPath("$[0].totals[1].count").value(1));
        api.perform(delete("/api/markings/" + id).header("Authorization", owner.access()).param("version", "0"))
                .andExpect(status().isConflict());
        api.perform(delete("/api/markings/" + id).header("Authorization", owner.access()).param("version", "1"))
                .andExpect(status().isNoContent());
        api.perform(post("/api/auth/logout").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("refreshToken", owner.refresh()))))
                .andExpect(status().isNoContent());
        api.perform(get("/api/markings").header("Authorization", owner.access())).andExpect(status().isUnauthorized());
        api.perform(get("/api/markings").header("Authorization", other.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].note").value("Other"));
    }

    private Session registerAndLogin() throws Exception {
        String username = "atlas" + UUID.randomUUID().toString().substring(0, 9);
        String email = username + "@example.test";
        String password = "Some test phrase 2026";
        api.perform(post("/api/auth/register").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("username", username, "email", email, "password", password))))
                .andExpect(status().isCreated());
        String credentials = json.writeValueAsString(Map.of("username", username, "password", password));
        api.perform(post("/api/auth/verify-email").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("token", tokens.byEmail.get(email)))))
                .andExpect(status().isOk());
        var response = api.perform(post("/api/auth/login").contentType("application/json").content(credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var body = json.readTree(response);
        return new Session("Bearer " + body.path("accessToken").asText(), body.path("refreshToken").asText());
    }

    @TestConfiguration
    static class TestMailConfiguration {
        @Bean TestEmailTokens testEmailTokens() { return new TestEmailTokens(); }
    }

    static class TestEmailTokens {
        final Map<String, String> byEmail = new ConcurrentHashMap<>();
        @EventListener void capture(VerificationEmailRequested event) { byEmail.put(event.email(), event.token()); }
    }

    private record Session(String access, String refresh) {}
}
