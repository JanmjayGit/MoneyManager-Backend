package com.janmjay.expansetracker;

import com.janmjay.expansetracker.entity.*;
import com.janmjay.expansetracker.repository.*;
import com.janmjay.expansetracker.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "server.address=127.0.0.1",
    "spring.datasource.url=jdbc:h2:mem:accounts;MODE=PostgreSQL","spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa","spring.datasource.password=","spring.jpa.hibernate.ddl-auto=create-drop",
    "SMS_PROFILE_ID=1","SMS_API_KEY=test-key",
    "JWT_SECRET_KEY=local-test-only-local-test-only-local-test-only","FRONTEND_URL=http://localhost",
    "app.activation.url=http://localhost/api/v1.0/","BREVO_EMAIL=test@example.invalid","BREVO_USERNAME=test","BREVO_PASSWORD=test"
})
@AutoConfigureMockMvc
class AccountTest {
    @Autowired MockMvc mvc;
    @Autowired org.springframework.boot.test.web.client.TestRestTemplate http;

    @Test void registrationErrorsSurviveServletErrorHandling() {
        var headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var malformed = new org.springframework.http.HttpEntity<>("{", headers);
        var result = http.postForEntity(ROOT+"/register", malformed, String.class);
        org.junit.jupiter.api.Assertions.assertEquals(400, result.getStatusCode().value());
    }

    @Autowired ProfileRepository profiles;
    @Autowired JwtUtil jwt;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.janmjay.expansetracker.service.EmailService mail;

    private static final String ROOT = "/api/v1.0";
    private static final String EMAIL = "member@example.invalid";
    private static final String BODY = """
        {"fullName":"Member","id":345,"email":"member@example.invalid","password":"first-password"}
        """;

    @Test void registrationAndPassword() throws Exception {
        var registration = post(ROOT+"/register").contentType("application/json").content(BODY)
            .header("Origin","http://localhost:5173");
        mvc.perform(registration).andExpect(status().isCreated()).andExpect(jsonPath("$.password").doesNotExist());
        var firstToken = profiles.findByEmail(EMAIL).orElseThrow().getActivationToken();
        mvc.perform(registration).andExpect(status().isCreated());
        mvc.perform(get(ROOT+"/activate").param("token",firstToken)).andExpect(status().isNotFound());
        var profile = profiles.findByEmail(EMAIL).orElseThrow();
        org.mockito.Mockito.verify(mail).sendEmail(org.mockito.ArgumentMatchers.eq(EMAIL),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.endsWith("http://localhost/api/v1.0/activate?token=" + profile.getActivationToken()));
        org.junit.jupiter.api.Assertions.assertNotEquals(345, profile.getId());
        mvc.perform(get(ROOT+"/activate").param("token",profile.getActivationToken())).andExpect(status().isOk());
        mvc.perform(registration).andExpect(status().isConflict()).andExpect(jsonPath("$.message").exists());
        String auth = "Bearer " + jwt.generateToken(EMAIL);
        String change = """
            {"currentPassword":"first-password","newPassword":"second-password"}
            """;
        var update = put(ROOT+"/profile/password").contentType("application/json");
        mvc.perform(update.content(change)).andExpect(status().is4xxClientError());
        update.header("Authorization",auth);
        mvc.perform(update.content(change.replace("first","wrong"))).andExpect(status().isBadRequest());
        mvc.perform(update.content(change.replace("second-password","short"))).andExpect(status().isBadRequest());
        mvc.perform(update.content(change)).andExpect(status().isNoContent());
        mvc.perform(get(ROOT+"/profile").header("Authorization",auth)).andExpect(status().isUnauthorized());
        var login = post(ROOT+"/login").contentType("application/json");
        mvc.perform(login.content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(login.content(BODY.replace("first","second"))).andExpect(status().isOk()).andExpect(jsonPath("$.token").exists());
    }

    @Test void failedMailAllowsSignupRetry() throws Exception {
        org.mockito.Mockito.doThrow(new RuntimeException("mail failure")).when(mail)
            .sendEmail(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString());
        mvc.perform(post(ROOT+"/register").contentType("application/json").content(BODY.replace("member@", "retry@")))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").exists());
        org.junit.jupiter.api.Assertions.assertTrue(profiles.findByEmail("retry@example.invalid").isEmpty());
    }

    @Test void resetLinkIsPrivateAndSingleUse() throws Exception {
        String email = "recover@example.invalid";
        var user = profiles.save(ProfileEntity.builder().email(email).password("unused").isActive(true).build());
        String old = jwt.generateToken(email);
        var request = post(ROOT+"/forgot-password").contentType("application/json");
        mvc.perform(request.content("{\"email\":\"missing@example.invalid\"}")).andExpect(status().isAccepted());
        String body = "{\"email\":\"" + email + "\"}";
        mvc.perform(request.content(body)).andExpect(status().isAccepted()).andExpect(content().string(""));
        mvc.perform(request.content(body)).andExpect(status().isAccepted());
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(mail, org.mockito.Mockito.timeout(3000)).sendEmail(
                org.mockito.ArgumentMatchers.eq(email), org.mockito.ArgumentMatchers.anyString(), capture.capture());
        String token = capture.getValue().split("#token=")[1].substring(0,64);
        var stored = profiles.findById(user.getId()).orElseThrow();
        String hash = stored.getResetTokenHash();
        org.junit.jupiter.api.Assertions.assertNotEquals(token, hash);
        String reset = "{\"token\":\"" + token + "\",\"newPassword\":\"reset-password-example\"}";
        var submit = post(ROOT+"/reset-password").contentType("application/json");
        mvc.perform(submit.content(reset.replace(token, "invalid"))).andExpect(status().isBadRequest());
        mvc.perform(submit.content(reset)).andExpect(status().isNoContent());
        mvc.perform(submit.content(reset)).andExpect(status().isBadRequest());
        mvc.perform(get(ROOT+"/profile").header("Authorization","Bearer "+old)).andExpect(status().isUnauthorized());
        mvc.perform(post(ROOT+"/login").contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"password\":\"reset-password-example\"}"))
                .andExpect(status().isOk());
        stored = profiles.findById(user.getId()).orElseThrow();
        stored.setResetTokenHash(hash);
        stored.setResetExpiresAt(java.time.Instant.now().minusSeconds(1));
        profiles.save(stored);
        mvc.perform(submit.content(reset.replace("reset-password-example","another-password"))).andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoMoreInteractions(mail);
    }
}
