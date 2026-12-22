package com.shelf.api.accounts.web;

import com.shelf.api.TestcontainersConfig;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ActiveProfiles("neon")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "shelf.neon.base-url=https://auth.example.invalid/db/auth",
        "shelf.neon.jwks=https://auth.example.invalid/db/auth/.well-known/jwks.json"})
class NeonProfileHttpTest extends TestcontainersConfig {
    @Test
    void bearerAuthHasNoJdbcSessionCleanup(@org.springframework.beans.factory.annotation.Autowired
            org.springframework.context.ApplicationContext context) {
        assertThat(context.getBeanNamesForType(org.springframework.session.jdbc.JdbcIndexedSessionRepository.class)).isEmpty();
    }

    @LocalServerPort int port;
    @MockitoBean JwtConsumer verifier;

    @Test
    void personalDetailsAreOptionalPrivateAndVersioned() throws Exception {
        for (String token : new String[]{"owner", "other"}) {
            var claims = new JwtClaims();
            claims.setSubject(UUID.randomUUID().toString());
            claims.setClaim("email", claims.getSubject() + "@example.invalid");
            when(verifier.processToClaims(token)).thenReturn(claims);
        }
        var url = URI.create("http://localhost:" + port + "/api/account/profile");
        var owner = HttpRequest.newBuilder(url).header("Authorization", "Bearer owner")
                .header("Content-Type", "application/json");
        var client = HttpClient.newHttpClient();
        var body = HttpResponse.BodyHandlers.ofString();
        assertThat(client.send(HttpRequest.newBuilder(url).GET().build(), body).statusCode()).isEqualTo(401);
        var lookup = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/institutions/catalog?q=DTU"))
                .header("Authorization", "Bearer owner").GET().build();
        assertThat(client.send(lookup, body).body()).contains("Delhi Technological University", "U-0098");
        var json = JsonMapper.builder().build();
        for (String query : new String[]{"svnit", "NIT Surat", "sardar vallabhbhai national institute of technology"}) {
            var encoded = java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8);
            var search = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/institutions/catalog?q=" + encoded))
                    .header("Authorization", "Bearer owner").GET().build();
            assertThat(json.readTree(client.send(search, body).body()).get(0).path("code").asString()).isEqualTo("U-0149");
        }
        var surat = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/institutions/catalog/U-0149/offerings"))
                .header("Authorization", "Bearer owner").GET().build();
        assertThat(client.send(surat, body).body()).contains("B.Tech", "Artificial Intelligence", "MBA", "Business Analytics");
        var offerings = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/institutions/catalog/U-0098/offerings"))
                .header("Authorization", "Bearer owner").GET().build();
        assertThat(client.send(offerings, body).body()).contains("Software Engineering", "B.Tech");
        var filled = """
                {"profileVersion":0,"fullName":"  A Student  ","contactEmail":"test@example.org",
                 "mobileNumber":"+919876543210","collegeName":"Delhi Technological University","collegeCode":"U-0098","course":"B.Tech",
                 "specialisation":"CS","semester":4,"studyYear":2,"graduationYear":2027,"about":"I study computing."}
                """;
        var update = owner.PUT(HttpRequest.BodyPublishers.ofString(filled)).build();
        var saved = client.send(update, body);
        assertThat(saved.statusCode()).isEqualTo(200);
        var mapper = JsonMapper.builder().build();
        var result = mapper.readTree(saved.body());
        var expected = mapper.readTree(filled).deepCopy();
        var expectedProfile = (tools.jackson.databind.node.ObjectNode) expected;
        expectedProfile.put("profileVersion", 1);
        expectedProfile.put("fullName", "A Student");
        expectedProfile.put("shareBio", false);
        expectedProfile.put("shareContactEmail", false);
        expectedProfile.put("shareAcademics", false);
        assertThat(result).isEqualTo(expectedProfile);
        assertThat(client.send(owner.GET().build(), body).body()).isEqualTo(saved.body());
        assertThat(client.send(update, body).statusCode()).isEqualTo(409);
        var other = HttpRequest.newBuilder(url).header("Authorization", "Bearer other").GET().build();
        var otherProfile = mapper.readTree(client.send(other, body).body());
        assertThat(otherProfile.path("fullName").asString("")).isEmpty();
        assertThat(otherProfile.get("profileVersion").asInt()).isZero();
        var invalid = owner.PUT(HttpRequest.BodyPublishers.ofString("""
                {"profileVersion":1,"mobileNumber":"bad","semester":0}
                """)).build();
        assertThat(client.send(invalid, body).statusCode()).isEqualTo(400);
        var clear = owner.PUT(HttpRequest.BodyPublishers.ofString("""
                {"profileVersion":1}
                """)).build();
        var cleared = client.send(clear, body);
        assertThat(cleared.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(cleared.body()).path("fullName").asString("")).isEmpty();
        assertThat(mapper.readTree(cleared.body()).get("profileVersion").asInt()).isEqualTo(2);
    }

    @Test
    void verifiedClaimsProvisionOneProfileAcrossRequests() throws Exception {
        // Signature and audience checks are covered separately with a real Ed25519 key.
        var subject = UUID.randomUUID().toString();
        var claims = new JwtClaims();
        claims.setSubject(subject);
        claims.setClaim("email", subject + "@example.invalid");
        claims.setClaim("emailVerified", true);
        when(verifier.processToClaims("test-token")).thenReturn(claims);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/me"))
                .header("Authorization", "Bearer test-token").GET().build();
        var client = HttpClient.newHttpClient();
        var first = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(first.statusCode()).isEqualTo(200);
        var profile = JsonMapper.builder().build().readTree(first.body());
        assertThat(profile.get("verified").asBoolean()).isTrue();
        assertThat(profile.get("role").asString()).isEqualTo("MEMBER");
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).body()).isEqualTo(first.body());
    }
}
